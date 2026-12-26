package com.ds.goroute.service.mapsearch;

import com.ds.goroute.entity.MapPlaceCacheEntry;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * A search that opens with a Vietnamese word for the kind of place: "Sân bay Suvarnabhumi",
 * "chợ Chatuchak". Mapbox knows places abroad by their local and English names only, and
 * answers the Vietnamese word with anything that sounds like it (a street "Bay Sokak" in Turkey,
 * prod 2026-12-26). Asked for "Suvarnabhumi airport" it finds the airport.
 *
 * @param kind   the Vietnamese words, folded ("san bay")
 * @param name   what is left of the search: "Suvarnabhumi"
 * @param inEnglish the search with the kind in English: "Suvarnabhumi airport"
 */
record VietnameseKind(String kind, String name, String inEnglish) {

    /**
     * Longer phrases first. A one-syllable word counts only with its accents: "cho" and "ho"
     * open many other names. {@code đền} has no single English word (shrine in Japan, temple
     * elsewhere), so only the name is asked for.
     */
    private static final List<String[]> KINDS = List.of(
            kind("sân bay quốc tế", "international airport"),
            kind("bảo tàng quốc gia", "national museum"),
            kind("trung tâm thương mại", "mall"),
            kind("trường đại học", "university"),
            kind("vườn quốc gia", "national park"),
            kind("công viên quốc gia", "national park"),
            kind("ga tàu điện", "station"),
            kind("sân bay", "airport"),
            kind("nhà ga", "station"),
            kind("ga tàu", "station"),
            kind("bến xe", "bus terminal"),
            kind("bến cảng", "port"),
            kind("chợ đêm", "night market"),
            kind("chợ nổi", "floating market"),
            kind("bảo tàng", "museum"),
            kind("công viên", "park"),
            kind("bãi biển", "beach"),
            kind("nhà thờ", "church"),
            kind("cung điện", "palace"),
            kind("lâu đài", "castle"),
            kind("sở thú", "zoo"),
            kind("thủy cung", "aquarium"),
            kind("bệnh viện", "hospital"),
            kind("khách sạn", "hotel"),
            kind("đại học", "university"),
            kind("ga", "station"),
            kind("chùa", "temple"),
            kind("đền", ""),
            kind("chợ", "market"),
            kind("đảo", "island"),
            kind("núi", "mountain"),
            kind("hồ", "lake"),
            kind("thác", "waterfall"),
            kind("cầu", "bridge"),
            kind("tháp", "tower"));

    private static String[] kind(String vietnamese, String english) {
        return new String[]{vietnamese, english};
    }

    /** Null when the text does not open with such a word, or is nothing but it. */
    static VietnameseKind of(String text) {
        String[] words = Normalizer.normalize(text.trim(), Normalizer.Form.NFC).split("\\s+");
        for (String[] kind : KINDS) {
            int length = kind[0].split(" ").length;
            if (words.length <= length) {
                continue;
            }
            String opening = String.join(" ", List.of(words).subList(0, length));
            boolean opens = opening.toLowerCase(Locale.ROOT).equals(kind[0])
                    || length > 1 && MapText.normalize(opening).equals(MapText.normalize(kind[0]));
            if (opens) {
                String name = String.join(" ", List.of(words).subList(length, words.length));
                return new VietnameseKind(MapText.normalize(kind[0]), name, (name + " " + kind[1]).trim());
            }
        }
        return null;
    }

    /** Whether some place carries the name searched for, one mistyped letter per long word aside. */
    boolean answeredBy(List<MapPlaceCacheEntry> places) {
        String[] asked = MapText.normalize(name).split(" ");
        return places.stream().anyMatch(place -> {
            String[] found = MapText.normalize(place.getName()).split(" ");
            for (String word : asked) {
                boolean has = false;
                for (String other : found) {
                    has = has || other.startsWith(word) || word.length() >= 5 && oneEditApart(word, other);
                }
                if (!has) {
                    return false;
                }
            }
            return true;
        });
    }

    /** Places of the kind searched for first (Mapbox names categories in the asker's language). */
    List<MapPlaceCacheEntry> kindFirst(List<MapPlaceCacheEntry> places) {
        return places.stream()
                .sorted(Comparator.comparing((MapPlaceCacheEntry place) ->
                        !(" " + MapText.normalize(place.getCategories()) + " ").contains(" " + kind + " ")))
                .toList();
    }

    /** True for equal words, or words one inserted, dropped or changed letter apart. */
    private static boolean oneEditApart(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 1) {
            return false;
        }
        int start = 0;
        while (start < a.length() && start < b.length() && a.charAt(start) == b.charAt(start)) {
            start++;
        }
        int endA = a.length();
        int endB = b.length();
        while (endA > start && endB > start && a.charAt(endA - 1) == b.charAt(endB - 1)) {
            endA--;
            endB--;
        }
        return endA - start <= 1 && endB - start <= 1;
    }
}
