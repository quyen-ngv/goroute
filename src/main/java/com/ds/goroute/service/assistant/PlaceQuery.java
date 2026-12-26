package com.ds.goroute.service.assistant;

import com.ds.goroute.type.PlaceGroup;
import com.ds.goroute.type.PlaceSubType;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pengoo's place request reduced to what the catalogue search can use: words to look for in
 * place names, sub-type codes, and the place group.
 *
 * <p>Names are searched word by word, so a kind word ("cà phê", "bảo tàng") in the words would
 * rank by the word instead of the kind and miss every café not named "cà phê". Kind words
 * become sub types instead, and filler ("quán", "gần đây", "ngon") is dropped. What is left is
 * a dish, a brand or a name, and only that searches names.
 *
 * <p>A proper name is kept whole. Half the measured misses (prod 2026-12) were names cut to a
 * fragment: "Đại Nội" to "đại", "Óc Eo" to "eo" plus SEAFOOD, "Trà Sư" to "sư" plus TEA. So:
 * a word typed with accents is a kind or filler word only when the accents agree ("ốc" is
 * seafood, "óc" is not; "nơi" is filler, "nội" is not); a kind word next to one capitalised word
 * is part of that name ("cầu Đất", "Nhà thờ Lớn"), as is a capitalised one beside a capitalised
 * word ("rừng tràm Trà Sư"); and when the model sent types, only a kind word naming one of them
 * is dropped.
 */
record PlaceQuery(String words, List<String> subTypes, List<String> groups) {

    /** Kind phrases as written to the sub types they mean. Longest phrases are tried first. */
    private static final Map<String, List<String>> KIND_PHRASES = new LinkedHashMap<>();
    /** Phrases asking for somewhere to sleep: the accommodation group, which has no sub types. */
    private static final Set<String> STAY_PHRASES = Set.of(
            "khách sạn", "hotel", "homestay", "home stay", "resort", "nhà nghỉ", "hostel", "villa",
            "chỗ ở", "chỗ ngủ", "lưu trú", "accommodation", "motel", "guesthouse", "guest house", "căn hộ");
    /** Words that say nothing about the name of a place. */
    private static final Set<String> FILLER = Set.of(
            "quán", "nhà hàng", "tiệm", "địa điểm", "điểm", "cho", "chỗ", "chợ", "nơi", "ở", "gần", "gần đây",
            "quanh", "tại", "ngon", "đẹp", "tốt", "hay", "rẻ", "bình dân", "nổi tiếng", "đông người", "yên tĩnh",
            "chill", "view", "dễ", "để", "gặp", "gặp gỡ", "bạn", "bạn mới", "kết bạn", "làm quen", "người mới",
            "chỗ ngồi", "ngồi", "một", "mình", "các", "những", "nào", "và", "với", "của", "cho mình", "tìm", "gợi ý",
            "place", "places", "spot", "spots", "good", "best", "nice", "near", "nearby", "cheap", "the", "a",
            "to", "meet", "new", "people", "friends", "for", "with", "and", "in");
    /** The same tables without accents, for a query typed without them. */
    private static final Map<String, List<String>> PLAIN_KIND_PHRASES = new LinkedHashMap<>();
    private static final Set<String> PLAIN_STAY_PHRASES = new LinkedHashSet<>();
    private static final Set<String> PLAIN_FILLER = new LinkedHashSet<>();

    static {
        kind(List.of("CAFE"), "cà phê", "cafe", "café", "coffee", "caphe", "cf");
        kind(List.of("TEA"), "trà sữa", "trà chanh", "trà", "tea", "milk tea");
        kind(List.of("BAR"), "bar", "pub", "bia", "beer", "cocktail", "rooftop", "quán nhậu", "nhậu");
        kind(List.of("BAKERY"), "tiệm bánh", "bakery", "bánh ngọt");
        kind(List.of("DESSERT"), "chè", "kem", "dessert", "ice cream", "tráng miệng");
        kind(List.of("STREET_FOOD"), "vỉa hè", "ăn vặt", "street food", "đồ ăn đường phố");
        kind(List.of("SEAFOOD"), "hải sản", "seafood", "ốc");
        kind(List.of("VEGETARIAN", "VEGAN"), "ăn chay", "chay", "vegetarian", "vegan");
        kind(List.of("HALAL"), "halal");
        kind(List.of("RESTAURANT"), "restaurant", "ăn tối", "ăn trưa");
        kind(List.of("MUSEUM"), "bảo tàng", "museum", "triển lãm", "gallery");
        kind(List.of("SPIRITUAL"), "chùa", "đền", "nhà thờ", "pagoda", "temple", "church", "miếu", "thánh đường");
        kind(List.of("HERITAGE"), "di tích", "cố đô", "làng", "lăng", "heritage", "phủ cổ", "phố cổ", "thành cổ");
        kind(List.of("BEACH"), "bãi biển", "biển", "beach");
        kind(List.of("PARK"), "công viên", "park", "vườn");
        kind(List.of("NATURE"), "thác", "núi", "rừng", "waterfall", "mountain", "nature", "trekking");
        kind(List.of("VIEWPOINT"), "ngắm cảnh", "view point", "viewpoint", "hoàng hôn", "sunset", "ngắm hoàng hôn");
        // A bare "chợ" folds to "cho", also the verb "give" ("cho mình"), so only market phrases count.
        kind(List.of("MARKET"), "chợ đêm", "chợ truyền thống", "market", "night market", "chợ sáng", "chợ cá",
                "chợ hải sản", "chợ biển", "chợ quê", "chợ phiên", "chợ nổi", "fish market", "morning market");
        kind(List.of("SHOPPING"), "mua sắm", "shopping", "mall", "trung tâm thương mại", "quà lưu niệm");
        kind(List.of("ENTERTAINMENT"), "board game", "boardgame", "karaoke", "bowling", "giải trí", "entertainment",
                "escape room", "phòng game", "billiard", "bida");
        kind(List.of("THEME_PARK"), "khu vui chơi", "công viên giải trí", "theme park", "water park");
        kind(List.of("LANDMARK"), "cầu", "landmark", "biểu tượng");
        for (String phrase : STAY_PHRASES) PLAIN_STAY_PHRASES.add(AssistantToolService.normalize(phrase));
        for (String phrase : FILLER) PLAIN_FILLER.add(AssistantToolService.normalize(phrase));
    }

    private static void kind(List<String> subTypes, String... phrases) {
        for (String phrase : phrases) {
            KIND_PHRASES.putIfAbsent(phrase, subTypes);
            PLAIN_KIND_PHRASES.putIfAbsent(AssistantToolService.normalize(phrase), subTypes);
        }
    }

    static PlaceQuery of(String query, List<String> typeArgs, String kindArg) {
        Set<String> subTypes = new LinkedHashSet<>();
        if (typeArgs != null) {
            for (String code : typeArgs) {
                PlaceSubType kind = PlaceSubType.fromCode(code);
                if (kind != null) subTypes.add(kind.name());
            }
        }
        boolean stay = "stay".equalsIgnoreCase(kindArg);
        String words = null;
        if (query != null) {
            // An apostrophe stays inside its word: "Chill'n House" is not the filler "chill" plus "n house".
            List<String> raw = Arrays.stream(Normalizer.normalize(query, Normalizer.Form.NFC)
                    .replaceAll("[\\p{Punct}&&[^']]", " ").trim().split("\\s+")).filter(word -> !word.isEmpty()).toList();
            List<String> written = raw.stream().map(word -> word.toLowerCase(Locale.ROOT)).toList();
            List<String> plain = written.stream()
                    .map(word -> AssistantToolService.normalize(word).replaceAll("[^a-z0-9]", "")).toList();
            Mark[] marks = new Mark[raw.size()];
            Set<String> meant = new LinkedHashSet<>();
            boolean askedStay = markPhrases(raw, written, plain, marks, subTypes, meant);
            List<String> kept = new ArrayList<>();
            List<String> name = new ArrayList<>();
            boolean properName = false;
            for (int i = 0; i < marks.length; i++) {
                if (marks[i] == null) {
                    kept.add(written.get(i));
                    properName = capitalised(raw.get(i));
                }
                if (marks[i] == null || marks[i] == Mark.KIND) name.add(written.get(i));
            }
            if (kept.size() == 1 && name.size() > 1 && properName && !askedStay) {
                kept = name;
            } else if (subTypes.isEmpty()) {
                subTypes.addAll(meant);
            }
            stay = stay || askedStay;
            words = kept.isEmpty() ? null : String.join(" ", kept);
        }
        if (stay) {
            // Places to sleep carry no sub types, so the kinds are dropped rather than intersected.
            return new PlaceQuery(words, null, List.of(PlaceGroup.ACCOMMODATION.name()));
        }
        List<String> groups = groups(kindArg, subTypes);
        return new PlaceQuery(words, subTypes.isEmpty() ? null : List.copyOf(subTypes), groups);
    }

    boolean hasKinds() {
        return subTypes != null;
    }

    private enum Mark { KIND, STAY, FILLER }

    /**
     * Marks kind phrases and filler, longest phrases first so "công viên giải trí" wins over
     * "công viên". With types from the model, a kind phrase counts only when it names one of them;
     * without, its sub types are collected in {@code meant}.
     *
     * @return whether a phrase asked for somewhere to sleep
     */
    private static boolean markPhrases(List<String> raw, List<String> written, List<String> plain, Mark[] marks,
                                       Set<String> given, Set<String> meant) {
        boolean stay = false;
        for (int size = 4; size >= 1; size--) {
            for (int start = 0; start + size <= marks.length; start++) {
                if (anyMarked(marks, start, size)) continue;
                String phrase = String.join(" ", written.subList(start, start + size));
                String folded = String.join(" ", plain.subList(start, start + size));
                // Typed with accents, the accents must agree; typed without, the folded form decides.
                boolean accented = !phrase.equals(folded);
                List<String> kinds = accented ? KIND_PHRASES.get(phrase) : PLAIN_KIND_PHRASES.get(folded);
                if (kinds != null && (given.isEmpty() || !Collections.disjoint(kinds, given))) {
                    if (insideName(raw, start, size)) continue;
                    meant.addAll(kinds);
                    Arrays.fill(marks, start, start + size, Mark.KIND);
                } else if ((accented ? STAY_PHRASES : PLAIN_STAY_PHRASES).contains(accented ? phrase : folded)) {
                    stay = true;
                    Arrays.fill(marks, start, start + size, Mark.STAY);
                } else if ((accented ? FILLER : PLAIN_FILLER).contains(accented ? phrase : folded)) {
                    Arrays.fill(marks, start, start + size, Mark.FILLER);
                }
            }
        }
        return stay;
    }

    /** "Trà Sư", "Hải Sản Bé Mặn": a capitalised kind phrase beside another capitalised word is a name. */
    private static boolean insideName(List<String> raw, int start, int size) {
        for (int i = start; i < start + size; i++) if (!capitalised(raw.get(i))) return false;
        return (start > 0 && capitalised(raw.get(start - 1)))
                || (start + size < raw.size() && capitalised(raw.get(start + size)));
    }

    private static boolean capitalised(String word) {
        return Character.isUpperCase(word.codePointAt(0));
    }

    private static boolean anyMarked(Mark[] marks, int start, int size) {
        for (int i = start; i < start + size; i++) if (marks[i] != null) return true;
        return false;
    }

    /** The place group from the explicit kind, else from the sub types when they all share one. */
    private static List<String> groups(String kind, Set<String> subTypes) {
        // The types decide when there are any: "kind food" with MARKET (a sight) used to filter the
        // market out before the search ran (prod 2026-10-25, "chợ buổi sáng ở bãi biển").
        if (kind != null && subTypes.isEmpty()) {
            switch (kind.toLowerCase(Locale.ROOT)) {
                case "food" -> {
                    return List.of(PlaceGroup.FOOD_AND_DRINK.name());
                }
                case "sight" -> {
                    return List.of(PlaceGroup.ATTRACTIONS.name());
                }
                default -> {
                }
            }
        }
        Set<PlaceSubType.Family> families = new LinkedHashSet<>();
        for (String code : subTypes) families.add(PlaceSubType.valueOf(code).getFamily());
        if (families.size() != 1) return null;
        return List.of(families.contains(PlaceSubType.Family.FOOD)
                ? PlaceGroup.FOOD_AND_DRINK.name() : PlaceGroup.ATTRACTIONS.name());
    }
}
