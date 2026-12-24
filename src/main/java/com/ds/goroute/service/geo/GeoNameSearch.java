package com.ds.goroute.service.geo;

import com.ds.goroute.dto.response.GeoSearchResultResponse;
import com.ds.goroute.entity.GeoSearchEntry;
import com.ds.goroute.repository.GeoSearchEntryRepository;
import com.ds.goroute.utils.LocationAreaMatcher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Free area search for the map-pin picker (GET /v1/api/public/geo/search, epic 09 S06): the 34
 * provinces and their wards by name, accent-insensitive, with or without the administrative
 * prefix ("Phường", "Xã", "Tỉnh", "Thành phố", "Đặc khu"). No map provider is called.
 *
 * <p>Boundaries only change with a dataset import, which needs a restart to be seen here: the
 * whole list (a few thousand rows) is read once and kept, and answers are cached per query.
 *
 * <p>Ranking: exact name, then name prefix, then a word of the name starting with the query,
 * then the query anywhere in the name; provinces before wards on a tie, then shorter names.
 *
 * <p>People still write the 63 provinces of before the July 2025 merger ("Tuy An Đông, Phú
 * Yên"): a province also answers to the names it absorbed ({@link #FORMER_PROVINCES}), and a
 * query that is a ward name followed by its province ("tuy an dong phu yen") finds the ward.
 */
@Component
@RequiredArgsConstructor
public class GeoNameSearch {

    public static final int MIN_QUERY_LENGTH = 2;
    public static final int MAX_LIMIT = 20;
    private static final int MAX_CACHED_QUERIES = 5000;

    /** Normalized (accent-free, lower case) prefixes, longest first so "thanh pho" wins over "thanh". */
    private static final List<String> PREFIXES = List.of(
            "thanh pho ", "dac khu ", "phuong ", "tinh ", "xa ", "tp ", "p ");

    /**
     * The provinces merged into each of today's 34 (Resolution 202/2025/QH15), by normalized
     * name of the province that remains. Provinces left unchanged are absent.
     */
    static final Map<String, List<String>> FORMER_PROVINCES = Map.ofEntries(
            Map.entry("tuyen quang", List.of("ha giang")),
            Map.entry("lao cai", List.of("yen bai")),
            Map.entry("thai nguyen", List.of("bac kan", "bac can")),
            Map.entry("phu tho", List.of("vinh phuc", "hoa binh")),
            Map.entry("bac ninh", List.of("bac giang")),
            Map.entry("hung yen", List.of("thai binh")),
            Map.entry("hai phong", List.of("hai duong")),
            Map.entry("ninh binh", List.of("ha nam", "nam dinh")),
            Map.entry("quang tri", List.of("quang binh")),
            Map.entry("da nang", List.of("quang nam")),
            Map.entry("quang ngai", List.of("kon tum")),
            Map.entry("gia lai", List.of("binh dinh")),
            Map.entry("dak lak", List.of("phu yen")),
            Map.entry("khanh hoa", List.of("ninh thuan")),
            Map.entry("lam dong", List.of("dak nong", "binh thuan")),
            Map.entry("dong nai", List.of("binh phuoc")),
            Map.entry("ho chi minh", List.of("binh duong", "ba ria vung tau", "vung tau", "sai gon")),
            Map.entry("tay ninh", List.of("long an")),
            Map.entry("dong thap", List.of("tien giang")),
            Map.entry("vinh long", List.of("ben tre", "tra vinh")),
            Map.entry("can tho", List.of("soc trang", "hau giang")),
            Map.entry("ca mau", List.of("bac lieu")),
            Map.entry("an giang", List.of("kien giang")));

    private final GeoSearchEntryRepository entryRepository;

    private volatile List<Indexed> entries;
    private final Map<String, List<GeoSearchResultResponse>> cache = new ConcurrentHashMap<>();

    public List<GeoSearchResultResponse> search(String query, int limit) {
        String typed = LocationAreaMatcher.normalize(query);
        String q = stripPrefix(typed);
        if (q.length() < MIN_QUERY_LENGTH) {
            return List.of();
        }
        // "Xà Phìn" normalizes to "xa phin": stripping "xa " would lose half the name, so the
        // typed text is matched as well and the better of the two tiers counts.
        List<String> queries = typed.equals(q) ? List.of(q) : List.of(typed, q);
        int safeLimit = Math.max(1, Math.min(limit, MAX_LIMIT));
        String cacheKey = typed + "|" + safeLimit;
        List<GeoSearchResultResponse> cached = cache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        List<Indexed> all = entries();
        List<Scored> matches = new ArrayList<>();
        for (Indexed entry : all) {
            int tier = tier(entry, queries);
            if (tier < 0) {
                tier = wardInProvinceTier(entry, q);
            }
            if (tier >= 0) {
                matches.add(new Scored(entry, tier));
            }
        }
        List<GeoSearchResultResponse> result = matches.stream()
                .sorted(Comparator.comparingInt(Scored::tier)
                        .thenComparingInt(scored -> "PROVINCE".equals(scored.entry().row().getType()) ? 0 : 1)
                        .thenComparingInt(scored -> scored.entry().key().length())
                        .thenComparing(scored -> scored.entry().key()))
                .limit(safeLimit)
                .map(scored -> toResponse(scored.entry().row()))
                .toList();
        if (!all.isEmpty() && cache.size() < MAX_CACHED_QUERIES) {
            cache.put(cacheKey, result);
        }
        return result;
    }

    /** Best tier over every query form: 0 exact, 1 prefix, 2 word prefix, 3 contains; -1 no match. */
    static int tier(Indexed entry, List<String> queries) {
        int best = -1;
        for (String q : queries) {
            int tier = tier(entry, q);
            if (tier >= 0 && (best < 0 || tier < best)) {
                best = tier;
            }
        }
        return best;
    }

    /** 0 exact, 1 prefix, 2 word prefix, 3 contains; -1 no match. */
    static int tier(Indexed entry, String q) {
        int best = -1;
        for (String key : entry.keys()) {
            int tier;
            if (key.equals(q)) {
                tier = 0;
            } else if (key.startsWith(q)) {
                tier = 1;
            } else if ((" " + key).contains(" " + q)) {
                tier = 2;
            } else if (key.contains(q)) {
                tier = 3;
            } else {
                continue;
            }
            if (best < 0 || tier < best) {
                best = tier;
            }
        }
        return best;
    }

    /**
     * "tuy an dong phu yen": a ward's name followed by its province (today's name or a former
     * one, with or without "tinh"/"thanh pho"). The ward part must match at least as a word
     * prefix, the province part as a prefix, so "an dong phu" does not reach Phú Yên's wards.
     * Ranked one tier below the same match on the ward name alone.
     */
    static int wardInProvinceTier(Indexed entry, String q) {
        if (entry.provinceKeys().isEmpty()) {
            return -1;
        }
        String[] words = q.split(" ");
        int best = -1;
        for (int split = 1; split < words.length; split++) {
            String head = String.join(" ", Arrays.copyOfRange(words, 0, split));
            String tail = stripPrefix(String.join(" ", Arrays.copyOfRange(words, split, words.length)));
            if (tail.length() < MIN_QUERY_LENGTH
                    || entry.provinceKeys().stream().noneMatch(key -> key.startsWith(tail))) {
                continue;
            }
            int tier = tier(entry, List.of(head, stripPrefix(head)));
            if (tier >= 0 && tier <= 2) {
                int ranked = tier + 1;
                if (best < 0 || ranked < best) {
                    best = ranked;
                }
            }
        }
        return best;
    }

    static String stripPrefix(String normalized) {
        for (String prefix : PREFIXES) {
            if (normalized.startsWith(prefix) && normalized.length() > prefix.length()) {
                return normalized.substring(prefix.length());
            }
        }
        return normalized;
    }

    private List<Indexed> entries() {
        List<Indexed> loaded = entries;
        if (loaded == null || loaded.isEmpty()) {
            synchronized (this) {
                loaded = entries;
                if (loaded == null || loaded.isEmpty()) {
                    loaded = entryRepository.findAll().stream().map(GeoNameSearch::index).toList();
                    entries = loaded;
                }
            }
        }
        return loaded;
    }

    static Indexed index(GeoSearchEntry row) {
        String plain = LocationAreaMatcher.normalize(row.getName());
        String key = stripPrefix(plain);
        String fullName = row.getFullName() == null ? "" : row.getFullName();
        // A ward's full name ends with ", <province>"; only its own part is a name of the ward.
        String own = "WARD".equals(row.getType()) && fullName.contains(",")
                ? fullName.substring(0, fullName.lastIndexOf(',')) : fullName;
        String fullKey = stripPrefix(LocationAreaMatcher.normalize(own));
        List<String> keys = new ArrayList<>(Arrays.asList(key, plain, fullKey));
        if ("PROVINCE".equals(row.getType())) {
            keys.addAll(FORMER_PROVINCES.getOrDefault(key, List.of()));
        }
        keys = keys.stream().filter(value -> !value.isEmpty()).distinct().toList();
        List<String> provinceKeys = List.of();
        if ("WARD".equals(row.getType()) && row.getProvinceName() != null) {
            String province = stripPrefix(LocationAreaMatcher.normalize(row.getProvinceName()));
            List<String> names = new ArrayList<>();
            names.add(province);
            names.addAll(FORMER_PROVINCES.getOrDefault(province, List.of()));
            provinceKeys = names.stream().filter(value -> !value.isEmpty()).distinct().toList();
        }
        return new Indexed(row, key, keys, provinceKeys);
    }

    private static GeoSearchResultResponse toResponse(GeoSearchEntry row) {
        List<Double> bbox = row.getMinLng() == null ? null
                : List.of(row.getMinLng(), row.getMinLat(), row.getMaxLng(), row.getMaxLat());
        return GeoSearchResultResponse.builder()
                .type(row.getType())
                .code(row.getCode())
                .name(row.getName())
                .fullName(row.getFullName())
                .provinceName(row.getProvinceName())
                .latitude(row.getLatitude())
                .longitude(row.getLongitude())
                .bbox(bbox)
                .build();
    }

    record Indexed(GeoSearchEntry row, String key, List<String> keys, List<String> provinceKeys) {
    }

    private record Scored(Indexed entry, int tier) {
    }
}
