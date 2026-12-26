package com.ds.goroute.service.impl;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.InternalPlaceSearchRequest;
import com.ds.goroute.dto.response.InternalPlaceSearchResponse;
import com.ds.goroute.entity.Place;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.service.InternalPlaceSearchService;
import com.ds.goroute.service.PlaceSearchIndexService;
import com.ds.goroute.service.mapsearch.MapText;
import com.ds.goroute.service.placelookup.GoogleMapsPlace;
import com.ds.goroute.service.placelookup.GoogleMapsPlaceSearch;
import com.ds.goroute.service.placelookup.PlaceHit;
import com.ds.goroute.service.placelookup.PlaceLookupException;
import com.ds.goroute.service.placelookup.PlaceLookupProvider;
import com.ds.goroute.service.placelookup.PlaceLookupProviderType;
import com.ds.goroute.service.placelookup.PlaceLookupProviders;
import com.ds.goroute.service.placelookup.PlaceLookupQuery;
import com.ds.goroute.type.PlaceVisibilityStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Social-video place lookup: our own catalogue first, then Google Maps by name (when the source
 * names a city or region to check the answer against), then Mapbox venues. Nothing is written to
 * {@code places}. A wrong pin is worse than none: each step drops what it cannot tell is the place.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InternalPlaceSearchServiceImpl implements InternalPlaceSearchService {

    /**
     * How many name hits the catalogue is asked for before the name and area checks below; a
     * chain has many branches of one name, and the one in the right city may not be first.
     */
    private static final int CATALOGUE_SEARCH_SIZE = 15;
    /** Google Maps is asked over all of Vietnam: the query carries the city, a video names no point. */
    private static final BigDecimal GOOGLE_VIEW_LATITUDE = new BigDecimal("16.0");
    private static final BigDecimal GOOGLE_VIEW_LONGITUDE = new BigDecimal("106.0");
    private static final int GOOGLE_VIEW_RADIUS_METERS = 1_000_000;
    private static final int GOOGLE_SEARCH_SIZE = 5;
    static final String GOOGLE_MAPS_PROVIDER = "GOOGLE_MAPS";
    /** Mapbox feature types that are an area or a road, not a venue. */
    private static final Set<String> MAPBOX_AREA_TYPES = Set.of(
            "country", "region", "postcode", "district", "place", "locality", "neighborhood", "street", "address", "block");
    /** Of those, what a video does name as a destination ("Phố đi bộ Nguyễn Huệ"), under exactly that name. */
    private static final Set<String> MAPBOX_NAMED_AREA_TYPES = Set.of("locality", "neighborhood", "street");
    private static final Set<String> STREET_FILLERS = Set.of(
            "so", "duong", "d", "pho", "p", "ngo", "ng", "ngach", "hem", "kiet", "street", "st", "road", "rd", "alley", "lane");
    private static final Pattern HOUSE_NUMBER = Pattern.compile("^\\d+");
    private static final Pattern TITLE_SEPARATOR = Pattern.compile("\\s+-\\s+|[|–(]");

    private final PlaceSearchIndexService placeSearchIndexService;
    private final PlaceRepository placeRepository;
    private final PlaceLookupProviders placeLookupProviders;
    private final GoogleMapsPlaceSearch googleMapsPlaceSearch;

    @Override
    public InternalPlaceSearchResponse search(InternalPlaceSearchRequest request) {
        String query = request.getQuery().trim();
        String name = request.getName() == null || request.getName().isBlank() ? query : request.getName().trim();
        List<String> areas = areas(request.getAreaHints());
        List<String> names = Stream.concat(Stream.of(name),
                        request.getAliases() == null ? Stream.empty() : request.getAliases().stream())
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        String[] street = streetAddress(request.getAddress());
        List<InternalPlaceSearchResponse.Candidate> namedAfter = List.of();
        if (!Boolean.TRUE.equals(request.getSkipCatalog())) {
            for (String asked : names) {
                List<InternalPlaceSearchResponse.Candidate> catalogue =
                        catalogue(asked, request.getLimit(), areas, street);
                List<InternalPlaceSearchResponse.Candidate> own = catalogue.stream()
                        .filter(candidate -> !isNamedAfter(asked, candidate.getTitle())
                                || Boolean.TRUE.equals(sameAddress(street, candidate.getAddress())))
                        .toList();
                if (!own.isEmpty()) {
                    return response(query, "CATALOG", own);
                }
                if (namedAfter.isEmpty()) {
                    namedAfter = catalogue;
                }
            }
        }
        List<InternalPlaceSearchResponse.Candidate> google = googleMaps(query, names, request.getLimit(), areas, street);
        if (!google.isEmpty()) {
            return response(query, GOOGLE_MAPS_PROVIDER, google);
        }
        if (!namedAfter.isEmpty()) {
            return response(query, "CATALOG", namedAfter);
        }
        return response(query, PlaceLookupProviderType.MAPBOX.name(), mapbox(query, name, request.getLimit(), areas));
    }

    /** The area hints as normalized phrases padded with spaces, ready for a whole-word check. */
    private static List<String> areas(List<String> hints) {
        if (hints == null) {
            return List.of();
        }
        return hints.stream()
                .map(MapText::normalize)
                .filter(hint -> !hint.isEmpty())
                .map(hint -> " " + hint + " ")
                .distinct()
                .toList();
    }

    /** Whether {@code address} names one of {@code areas}; true when there are no areas to check. */
    private static boolean inArea(String address, List<String> areas) {
        if (areas.isEmpty()) {
            return true;
        }
        String normalized = " " + MapText.normalize(address) + " ";
        // "Hanoi" is "Hà Nội": a hint of five letters or more also counts with its spaces removed.
        String joined = normalized.replace(" ", "");
        return areas.stream().anyMatch(area -> normalized.contains(area)
                || (area.replace(" ", "").length() >= 5 && joined.contains(area.replace(" ", ""))));
    }

    /**
     * {house number, street} of the first comma-separated part of an address that has both:
     * "Số 27/44 Đ. Yersin, Phường 10" gives {"27", "yersin"}. Null when no part has them.
     */
    static String[] streetAddress(String address) {
        if (address == null) {
            return null;
        }
        for (String part : address.split(",")) {
            List<String> tokens = Arrays.stream(MapText.normalize(part).split(" "))
                    .filter(token -> !token.isEmpty() && !STREET_FILLERS.contains(token))
                    .toList();
            for (int index = 0; index < tokens.size(); index++) {
                Matcher number = HOUSE_NUMBER.matcher(tokens.get(index));
                if (!number.find()) {
                    continue;
                }
                String street = tokens.subList(index + 1, tokens.size()).stream()
                        .filter(token -> !Character.isDigit(token.charAt(0)))
                        .collect(Collectors.joining(" "));
                if (!street.isEmpty()) {
                    return new String[]{number.group(), street};
                }
                break;
            }
        }
        return null;
    }

    /**
     * TRUE when the found address is the asked house number on the asked street, FALSE when it
     * is on another street, null when that cannot be told.
     */
    private static Boolean sameAddress(String[] asked, String foundAddress) {
        String[] found = streetAddress(foundAddress);
        if (asked == null || found == null) {
            return null;
        }
        String askedStreet = " " + asked[1] + " ";
        String foundStreet = " " + found[1] + " ";
        if (!askedStreet.contains(foundStreet) && !foundStreet.contains(askedStreet)) {
            return false;
        }
        return asked[0].equals(found[0]) ? true : null;
    }

    /**
     * ACTIVE catalogue places whose name is the asked name, or contains it, accents ignored, and
     * whose address is in one of {@code areas} when the caller named any. A same-named place
     * elsewhere, or on another street than {@code street}, is not returned: the caller then asks
     * the map provider, and the pin it finds is still linked to a catalogue place at that spot
     * afterwards. A place at the asked house number comes first, also under a looser name.
     */
    private List<InternalPlaceSearchResponse.Candidate> catalogue(String name, int limit, List<String> areas,
                                                                  String[] street) {
        List<UUID> ids;
        try {
            ids = placeSearchIndexService.searchPlaceIdsByName(name, null, false, 0, CATALOGUE_SEARCH_SIZE);
        } catch (IOException e) {
            log.warn("Catalogue search failed for the social worker, trying Mapbox: {}", e.getMessage());
            return List.of();
        }
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, Place> byId = placeRepository.findByIds(ids).stream()
                .collect(Collectors.toMap(Place::getId, Function.identity(), (left, right) -> left));
        List<Place> atTheAddress = new ArrayList<>();
        List<Place> byName = new ArrayList<>();
        for (UUID id : ids) {
            Place place = byId.get(id);
            if (place == null || place.getLatitude() == null || place.getLongitude() == null
                    || !inArea(place.getAddress(), areas)) {
                continue;
            }
            Boolean sameAddress = sameAddress(street, place.getAddress());
            if (Boolean.TRUE.equals(sameAddress)) {
                atTheAddress.add(place);
            } else if (sameAddress == null && sameName(name, place.getTitle(), !areas.isEmpty())) {
                byName.add(place);
            }
        }
        return Stream.concat(atTheAddress.stream(), byName.stream())
                .limit(limit)
                .map(InternalPlaceSearchServiceImpl::candidate)
                .toList();
    }

    private static InternalPlaceSearchResponse.Candidate candidate(Place place) {
        return InternalPlaceSearchResponse.Candidate.builder()
                .title(place.getTitle())
                .catalogPlaceId(place.getId().toString())
                .placeId(place.getPlaceId())
                .cid(place.getCid())
                .googleMapsLink(place.getGoogleMapsLink())
                .latitude(place.getLatitude())
                .longitude(place.getLongitude())
                .address(place.getAddress())
                .category(place.getCategory())
                .build();
    }

    /**
     * Google Maps places that carry one of {@code names} and stand in one of {@code areas}, not
     * on another street than {@code street}. Asked only when the source names an area: without
     * one a chain's branch anywhere would pass. A hit that is already an ACTIVE catalogue place
     * is answered as that place; a hidden one is not answered at all. Empty when the lookup is
     * switched off or gave nothing.
     */
    private List<InternalPlaceSearchResponse.Candidate> googleMaps(String query, List<String> names, int limit,
                                                                   List<String> areas, String[] street) {
        if (areas.isEmpty()) {
            return List.of();
        }
        List<InternalPlaceSearchResponse.Candidate> candidates = new ArrayList<>();
        for (GoogleMapsPlace hit : googleMapsPlaceSearch.search(query, GOOGLE_VIEW_LATITUDE, GOOGLE_VIEW_LONGITUDE,
                GOOGLE_VIEW_RADIUS_METERS, GOOGLE_SEARCH_SIZE, "vi")) {
            if (candidates.size() >= limit) {
                break;
            }
            if (!inArea(hit.address(), areas) || Boolean.FALSE.equals(sameAddress(street, hit.address()))
                    || names.stream().noneMatch(name -> sameName(name, hit.name(), true))) {
                continue;
            }
            Place known = placeRepository.findByPlaceId(hit.placeId());
            if (known == null) {
                candidates.add(InternalPlaceSearchResponse.Candidate.builder()
                        .title(hit.name())
                        .placeId(hit.placeId())
                        .googleMapsLink(hit.googleMapsUrl())
                        .latitude(hit.latitude())
                        .longitude(hit.longitude())
                        .address(hit.address())
                        .category(hit.category())
                        .build());
            } else if (known.getVisibilityStatus() == PlaceVisibilityStatus.ACTIVE
                    && known.getLatitude() != null && known.getLongitude() != null) {
                candidates.add(candidate(known));
            }
        }
        return candidates;
    }

    /**
     * Mapbox's venues, the ones whose address is in one of {@code areas} first. A city, ward or
     * road is left out (it pinned "Toto Chan (CS4 Giảng Võ)" to the ward Giảng Võ) unless it is
     * a road or neighbourhood of exactly the asked name.
     */
    private List<InternalPlaceSearchResponse.Candidate> mapbox(String query, String name, int limit,
                                                               List<String> areas) {
        PlaceLookupProvider mapbox = placeLookupProviders.get(PlaceLookupProviderType.MAPBOX);
        if (!mapbox.isAvailable()) {
            throw new BusinessException(ErrorConstant.INTERNAL_SERVER_ERROR,
                    "Mapbox place search is not configured", HttpStatus.SERVICE_UNAVAILABLE);
        }
        List<PlaceHit> hits;
        try {
            hits = mapbox.searchText(PlaceLookupQuery.text(query, limit));
        } catch (PlaceLookupException e) {
            log.warn("Mapbox place search failed for the social worker: {}", e.getMessage());
            throw new BusinessException(ErrorConstant.INTERNAL_SERVER_ERROR,
                    "Mapbox place search failed", HttpStatus.BAD_GATEWAY);
        }
        String askedName = MapText.normalize(name);
        // Stable: within each half Mapbox's own order stays.
        List<PlaceHit> ordered = new ArrayList<>(hits);
        ordered.removeIf(hit -> hit.primaryType() != null && MAPBOX_AREA_TYPES.contains(hit.primaryType())
                && !(MAPBOX_NAMED_AREA_TYPES.contains(hit.primaryType())
                && MapText.normalize(hit.name()).equals(askedName)));
        ordered.sort(Comparator.comparing((PlaceHit hit) -> !inArea(hit.address(), areas)));
        List<InternalPlaceSearchResponse.Candidate> candidates = new ArrayList<>();
        for (PlaceHit hit : ordered) {
            if (candidates.size() >= limit) {
                break;
            }
            candidates.add(InternalPlaceSearchResponse.Candidate.builder()
                    .title(hit.name())
                    .mapboxId(hit.providerPlaceId())
                    .latitude(hit.latitude())
                    .longitude(hit.longitude())
                    .address(hit.address())
                    .category(hit.primaryType())
                    .build());
        }
        return candidates;
    }

    /**
     * Every word of the shorter name appears in the longer one: "Hồ Gươm" is "Hồ Gươm (Hồ Hoàn
     * Kiếm)". Lucene alone also returns places that share only one word. With {@code misreadAllowed}
     * (the area was checked too), one word of the asked name may be a letter off, as read from a
     * sign: "Trại Nắng BBQ" is "Trạm Nắng BBQ & More". That word needs four letters and either two
     * exact words beside it or six letters: "Phở Thìn" is not "Phở Thịnh". The scrape worker's
     * {@code _name_within} is the same rule.
     */
    static boolean sameName(String asked, String title, boolean misreadAllowed) {
        Set<String> askedWords = words(asked);
        Set<String> titleWords = words(title);
        if (askedWords.isEmpty() || titleWords.isEmpty()) {
            return false;
        }
        if (askedWords.size() > titleWords.size()) {
            return askedWords.containsAll(titleWords);
        }
        List<String> missing = askedWords.stream().filter(word -> !titleWords.contains(word)).toList();
        if (missing.isEmpty()) {
            return true;
        }
        String word = missing.get(0);
        return misreadAllowed && missing.size() == 1 && askedWords.size() >= 2 && word.length() >= 4
                && (askedWords.size() >= 3 || word.length() >= 6)
                && titleWords.stream().anyMatch(other -> oneLetterApart(word, other));
    }

    /**
     * Whether {@code title} carries the asked name only behind its own: "9981 Coffee - Wine Tapas |
     * Cafe nhà thờ lớn Hà Nội" is a café beside the cathedral, not "Nhà thờ Lớn Hà Nội". Such a
     * place answers only when Google Maps knows no place of that name, since a title may also be
     * the same name in two languages ("St. Joseph's Cathedral - Nhà thờ Lớn").
     */
    static boolean isNamedAfter(String asked, String title) {
        String ownName = TITLE_SEPARATOR.split(title, 2)[0];
        return !ownName.equals(title) && !sameName(asked, ownName, true);
    }

    /** One letter changed, added or left out. */
    private static boolean oneLetterApart(String first, String second) {
        String shorter = first.length() <= second.length() ? first : second;
        String longer = shorter == first ? second : first;
        if (longer.length() - shorter.length() > 1 || first.equals(second)) {
            return false;
        }
        int index = 0;
        while (index < shorter.length() && shorter.charAt(index) == longer.charAt(index)) {
            index++;
        }
        return shorter.length() == longer.length()
                ? shorter.substring(index + 1).equals(longer.substring(index + 1))
                : shorter.substring(index).equals(longer.substring(index + 1));
    }

    private static Set<String> words(String text) {
        String normalized = MapText.normalize(text);
        return normalized.isEmpty() ? Set.of() : new HashSet<>(Arrays.asList(normalized.split(" ")));
    }

    private static InternalPlaceSearchResponse response(String query, String provider,
                                                        List<InternalPlaceSearchResponse.Candidate> candidates) {
        for (int index = 0; index < candidates.size(); index++) {
            candidates.get(index).setRank(index + 1);
        }
        return InternalPlaceSearchResponse.builder()
                .success(true)
                .query(query)
                .provider(provider)
                .count(candidates.size())
                .candidates(candidates)
                .build();
    }
}
