package com.ds.goroute.service.placelookup;

import com.ds.goroute.repository.MapResponseCacheRepository;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.mapsearch.MapText;
import com.ds.goroute.thirdparty.scrape.ScrapePlaceSearchResponse;
import com.ds.goroute.thirdparty.scrape.ScrapeServiceClient;
import com.ds.goroute.type.BusinessConfigKey;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Finds a place by name on Google Maps, near a point, through the scraper's plain HTTP search
 * (the one the nationwide place import uses): about a second, with Google's place id, address
 * and coordinates. The place id is what {@code places.place_id} holds, so a hit that is already
 * in the catalogue is recognised whatever its catalogue title is.
 *
 * <p>This is an unofficial Google endpoint behind another service. Nothing here throws: switched
 * off, the scraper down, Google refusing or answering nothing are all an empty list, and callers
 * carry on with their other sources. A successful answer is kept in {@code map_response_cache}
 * for {@link #CACHE_TTL}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GoogleMapsPlaceSearch {

    static final String CACHE_OPERATION = "GOOGLE_MAPS_SEARCH";
    static final String CACHE_PROVIDER = "GOOGLE";
    static final Duration CACHE_TTL = Duration.ofDays(7);
    static final int MAX_QUERY = 200;
    static final int MAX_LIMIT = 10;
    /** App languages Google is asked in besides English (and Chinese, by script). */
    private static final Set<String> GOOGLE_LANGUAGES = Set.of("vi", "ja", "ko", "th", "ru", "hi", "fr", "de", "es");
    /** Web Mercator: metres of latitude a 768 px high viewport shows at zoom 0. */
    private static final double VIEWPORT_METRES_AT_ZOOM_0 = 40_075_000d * 768 / 256;
    /**
     * Words that say what kind of place it is, not which one: two names sharing only these are
     * not the same place ("Quán cà phê" and "Quán cà phê Tùng").
     */
    private static final Set<String> GENERIC_WORDS = Set.of(
            "quan", "nha", "hang", "ca", "phe", "cafe", "coffee", "tra", "sua", "an", "uong", "sang", "trua", "toi",
            "khach", "san", "hotel", "homestay", "resort", "cho", "dem", "bao", "tang", "cong", "vien", "chua", "den",
            "bien", "bai", "tam", "nghi", "ngoi", "tham", "di", "dao", "tu", "do", "thoi", "gian", "mua", "sam",
            "tai", "o", "va", "the", "restaurant", "bar", "pub", "shop", "store", "check", "in", "tp", "thanh", "pho");

    private final ScrapeServiceClient scrapeClient;
    private final MapResponseCacheRepository cache;
    private final BusinessConfigService config;
    private final ObjectMapper objectMapper;

    /**
     * Google Maps places for the text around the point, nearest-to-the-name first as Google ranks
     * them. Empty when the lookup is off, has nothing to ask, or got no answer.
     */
    public List<GoogleMapsPlace> search(String text, BigDecimal latitude, BigDecimal longitude,
                                        int radiusMeters, int limit) {
        return search(text, latitude, longitude, radiusMeters, limit, null);
    }

    /**
     * {@link #search(String, BigDecimal, BigDecimal, int, int)} with Google's names in
     * {@code language} (an app locale code: vi, en, zh-CN …); null keeps English, which the
     * place import relies on. Pengoo asks in the asker's app language so a Vietnamese answer does
     * not name "Dalat Night Market".
     */
    public List<GoogleMapsPlace> search(String text, BigDecimal latitude, BigDecimal longitude,
                                        int radiusMeters, int limit, String language) {
        try {
            String query = text == null ? "" : text.trim().replaceAll("\\s+", " ");
            if (query.isEmpty() || latitude == null || longitude == null
                    || !config.getBoolean(BusinessConfigKey.MAP_PROVIDER_GOOGLE_MAPS_LOOKUP_ENABLED)) {
                return List.of();
            }
            if (query.length() > MAX_QUERY) query = query.substring(0, MAX_QUERY).trim();
            int zoom = zoomFor(radiusMeters);
            int wanted = Math.max(1, Math.min(limit, MAX_LIMIT));
            String hl = googleLanguage(language);
            String key = hl == null
                    ? MapText.key(CACHE_OPERATION, MapText.normalize(query),
                    latitude.setScale(3, RoundingMode.HALF_UP), longitude.setScale(3, RoundingMode.HALF_UP), zoom, wanted)
                    : MapText.key(CACHE_OPERATION, MapText.normalize(query),
                    latitude.setScale(3, RoundingMode.HALF_UP), longitude.setScale(3, RoundingMode.HALF_UP), zoom, wanted, hl);
            List<GoogleMapsPlace> cached = cached(key);
            if (cached != null) return cached;
            ScrapePlaceSearchResponse response = hl == null
                    ? scrapeClient.searchPlacesNear(query, latitude, longitude, zoom, wanted)
                    : scrapeClient.searchPlacesNear(query, latitude, longitude, zoom, wanted, hl);
            if (response == null || response.getCandidates() == null) return List.of();
            List<GoogleMapsPlace> places = new ArrayList<>();
            for (ScrapePlaceSearchResponse.Candidate candidate : response.getCandidates()) {
                GoogleMapsPlace place = place(candidate);
                if (place != null) places.add(place);
            }
            // An empty answer may be Google refusing the scraper: asked again next time, never kept.
            if (!places.isEmpty()) store(key, places);
            return places;
        } catch (RuntimeException e) {
            log.warn("Google Maps place search gave no answer: {}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    /**
     * Whether two names are the same venue: equal once folded, or one holds every word of the
     * other; either way they share a word that identifies the place (not just "quán", "cà phê",
     * "ăn tối"). The
     * shorter name needs two words when it is the asked one ("Bún chả Hương Liên" inside
     * "Bún chả Hương Liên - Lê Văn Hưu") and three when it is the found one (a place name inside
     * a longer stop title, "Ăn trưa tại Cơm Gà Bà Buội").
     */
    public static boolean sameVenue(String asked, String found) {
        Set<String> askedWords = words(asked);
        Set<String> foundWords = words(found);
        if (askedWords.isEmpty() || foundWords.isEmpty()) return false;
        if (askedWords.equals(foundWords)) return identifies(askedWords);
        if (foundWords.containsAll(askedWords)) return askedWords.size() >= 2 && identifies(askedWords);
        if (askedWords.containsAll(foundWords)) return foundWords.size() >= 3 && identifies(foundWords);
        return false;
    }

    /**
     * Google's {@code hl} for an app locale code: the app languages only, Chinese by script; null
     * for English or anything else, which keeps the default English search.
     */
    static String googleLanguage(String locale) {
        if (locale == null || locale.isBlank()) return null;
        String tag = locale.trim().replace('_', '-').toLowerCase(Locale.ROOT);
        String primary = tag.split("-")[0];
        if (primary.equals("zh")) {
            return tag.startsWith("zh-tw") || tag.startsWith("zh-hant") || tag.startsWith("zh-hk") ? "zh-TW" : "zh-CN";
        }
        return GOOGLE_LANGUAGES.contains(primary) ? primary : null;
    }

    /** Kilometres between two points. */
    public static double distanceKm(BigDecimal aLat, BigDecimal aLng, BigDecimal bLat, BigDecimal bLng) {
        double dLat = Math.toRadians(bLat.doubleValue() - aLat.doubleValue());
        double dLng = Math.toRadians(bLng.doubleValue() - aLng.doubleValue());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(aLat.doubleValue()))
                * Math.cos(Math.toRadians(bLat.doubleValue())) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6371 * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
    }

    private static boolean identifies(Set<String> words) {
        for (String word : words) {
            if (word.length() >= 2 && !GENERIC_WORDS.contains(word)) return true;
        }
        return false;
    }

    private static Set<String> words(String name) {
        Set<String> words = new LinkedHashSet<>();
        if (name == null) return words;
        String folded = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT).replaceAll("[^\\p{Alnum}]+", " ").trim();
        for (String word : folded.split(" ")) {
            if (!word.isEmpty()) words.add(word);
        }
        return words;
    }

    /** The map zoom whose viewport is about twice the radius high, within what the scraper accepts. */
    static int zoomFor(int radiusMeters) {
        double span = Math.max(600, 2d * radiusMeters);
        int zoom = (int) Math.round(Math.log(VIEWPORT_METRES_AT_ZOOM_0 / span) / Math.log(2));
        return Math.max(3, Math.min(21, zoom));
    }

    private static GoogleMapsPlace place(ScrapePlaceSearchResponse.Candidate candidate) {
        if (candidate == null || blank(candidate.getPlaceId()) || blank(candidate.getTitle())
                || candidate.getLatitude() == null || candidate.getLongitude() == null) {
            return null;
        }
        String url = blank(candidate.getGoogleMapsLink()) ? candidate.getResolvedUrl() : candidate.getGoogleMapsLink();
        return new GoogleMapsPlace(candidate.getPlaceId().trim(), candidate.getTitle().trim(),
                blank(candidate.getAddress()) ? null : candidate.getAddress().trim(),
                candidate.getLatitude(), candidate.getLongitude(),
                blank(candidate.getCategory()) ? null : candidate.getCategory().trim(),
                blank(url) ? null : url.trim(), count(candidate.getReviewText()), rating(candidate.getRatingText()));
    }

    private static BigDecimal rating(String text) {
        if (blank(text)) return null;
        try {
            BigDecimal rating = new BigDecimal(text.trim().replace(',', '.'));
            return rating.signum() > 0 && rating.compareTo(BigDecimal.valueOf(5)) <= 0 ? rating : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer count(String text) {
        if (blank(text)) return null;
        String digits = text.replaceAll("[^0-9]", "");
        if (digits.isEmpty() || digits.length() > 9) return null;
        return Integer.valueOf(digits);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private List<GoogleMapsPlace> cached(String key) {
        try {
            String body = cache.find(key, LocalDateTime.now(ZoneOffset.UTC)).orElse(null);
            return body == null ? null : objectMapper.readValue(body, new TypeReference<List<GoogleMapsPlace>>() {
            });
        } catch (Exception e) {
            log.warn("Google Maps place search: cache read failed: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    private void store(String key, List<GoogleMapsPlace> places) {
        try {
            cache.save(key, CACHE_OPERATION, CACHE_PROVIDER, objectMapper.writeValueAsString(places),
                    LocalDateTime.now(ZoneOffset.UTC).plus(CACHE_TTL));
        } catch (Exception e) {
            log.warn("Google Maps place search: cache write failed: {}", e.getClass().getSimpleName());
        }
    }
}
