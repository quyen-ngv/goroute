package com.ds.goroute.service;

import com.ds.goroute.dto.response.PlaceResponse;
import com.ds.goroute.dto.response.TripIndoorSwapResponse;
import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.Place;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.type.PlaceSearchSort;
import com.ds.goroute.type.PlaceSubType;
import com.ds.goroute.type.PlaceVisibilityStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Indoor places that could replace the outdoor stops of a rainy day (E02-S08). Plain rules over the
 * catalogue, no model call, so every member gets it. The swap itself is the backup flow of
 * {@link TripWishlistService}: the indoor place is saved as a backup of the stop and promoted, which
 * keeps the outdoor place as the backup for when the sky clears.
 */
@Service
@RequiredArgsConstructor
public class TripIndoorSwapService {

    /** A museum at a park is still indoors, so a stop with any indoor kind is not an outdoor one. */
    static final Set<PlaceSubType> OUTDOOR = Set.of(PlaceSubType.NATURE, PlaceSubType.BEACH, PlaceSubType.PARK,
            PlaceSubType.VIEWPOINT, PlaceSubType.THEME_PARK);
    static final List<PlaceSubType> INDOOR = List.of(PlaceSubType.MUSEUM, PlaceSubType.SHOPPING, PlaceSubType.ENTERTAINMENT);
    static final BigDecimal RADIUS_KM = BigDecimal.TEN;
    static final int PLACES_PER_STOP = 4;
    /** Read past what is shown: some hits are outdoor too, or already in the trip. */
    private static final int CANDIDATES = 24;

    private final TripAccessGuard tripAccessGuard;
    private final ActivityRepository activities;
    private final PlaceRepository places;
    private final PlaceService placeService;

    /** The day's outdoor stops in clock order; a stop with nothing indoors near it is left out. */
    public List<TripIndoorSwapResponse> suggest(UUID tripId, int dayNumber, UUID userId) {
        tripAccessGuard.requireAccess(tripId, userId);
        List<Activity> all = activities.findByTripId(tripId);
        Set<UUID> planned = new HashSet<>();
        all.stream().map(Activity::getPlaceRefId).filter(Objects::nonNull).forEach(planned::add);

        List<Activity> stops = all.stream()
                .filter(stop -> Objects.equals(stop.getDayNumber(), dayNumber) && stop.getPlaceRefId() != null)
                .sorted(Comparator.comparing(Activity::getStartTime, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        if (stops.isEmpty()) {
            return List.of();
        }
        Map<UUID, Place> linked = new HashMap<>();
        places.findByIds(stops.stream().map(Activity::getPlaceRefId).distinct().toList())
                .forEach(place -> linked.put(place.getId(), place));

        List<TripIndoorSwapResponse> swaps = new ArrayList<>();
        Set<UUID> offered = new HashSet<>();
        for (Activity stop : stops) {
            Place place = linked.get(stop.getPlaceRefId());
            if (place == null || place.getLatitude() == null || place.getLongitude() == null
                    || !isOutdoor(place.getSubTypes() == null ? List.of() : Arrays.asList(place.getSubTypes()))) {
                continue;
            }
            List<TripIndoorSwapResponse.IndoorPlace> options = near(place, planned, offered);
            if (!options.isEmpty()) {
                swaps.add(new TripIndoorSwapResponse(stop.getId(), stop.getName(), stop.getStartTime(), options));
            }
        }
        return swaps;
    }

    private List<TripIndoorSwapResponse.IndoorPlace> near(Place outdoor, Set<UUID> planned, Set<UUID> offered) {
        List<PlaceResponse> hits = PlaceService.withDistanceFrom(
                placeService.searchPlaces(null, outdoor.getLatitude(), outdoor.getLongitude(), RADIUS_KM, null, null,
                        INDOOR.stream().map(Enum::name).toList(), null, PlaceSearchSort.POPULARITY, null, null,
                        null, false, null, 0, CANDIDATES),
                outdoor.getLatitude(), outdoor.getLongitude());
        List<TripIndoorSwapResponse.IndoorPlace> options = new ArrayList<>();
        for (PlaceResponse hit : hits) {
            if (options.size() >= PLACES_PER_STOP) {
                break;
            }
            boolean visible = hit.getVisibilityStatus() == null
                    || PlaceVisibilityStatus.ACTIVE.name().equals(hit.getVisibilityStatus());
            boolean closed = hit.getBusinessStatus() != null && hit.getBusinessStatus().endsWith("CLOSED");
            if (hit.getId() == null || !visible || closed || planned.contains(hit.getId())
                    || hasKind(hit.getSubTypes(), OUTDOOR) || !offered.add(hit.getId())) {
                continue;
            }
            options.add(new TripIndoorSwapResponse.IndoorPlace(hit.getId(),
                    hit.getTitle() != null ? hit.getTitle() : hit.getName(), hit.getAddress(), hit.getThumbnail(),
                    hit.getReviewRating(), hit.getReviewCount(), hit.getDistance(), hit.getSubTypes()));
        }
        return options;
    }

    static boolean isOutdoor(List<String> subTypes) {
        return hasKind(subTypes, OUTDOOR) && !hasKind(subTypes, INDOOR);
    }

    private static boolean hasKind(List<String> subTypes, java.util.Collection<PlaceSubType> kinds) {
        return subTypes != null && subTypes.stream().map(PlaceSubType::fromCode).filter(Objects::nonNull)
                .anyMatch(kinds::contains);
    }
}
