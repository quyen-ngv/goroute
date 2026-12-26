package com.ds.goroute.service.assistant;

import com.ds.goroute.entity.LocationImage;
import com.ds.goroute.repository.LocationImageRepository;
import com.ds.goroute.service.placelookup.PlaceHit;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Which catalogue destination a city named by the model is.
 *
 * <p>The destination table is searched by trigram similarity, which is right for a search box
 * and wrong here: it answered Bangkok ("Băng Cốc") with Cao Bằng, Sapporo with Sapa and Tri Tôn
 * with Quảng Trị (8.5% of the measured searches, prod 2026-12). So the closest destination is
 * taken only when the names really agree: the same name, one inside the other as whole words, or
 * one letter apart ("Nha Trag"). Accents, case and spaces never matter ("Da Lat", "Dalat",
 * "Sa Pa"). Anything else is not a catalogue destination, and the caller asks the map.
 */
final class AssistantCities {

    /** Names shorter than this are not matched one letter apart: "Hue" is not "Hua". */
    private static final int MIN_TYPO_LENGTH = 5;

    /** The catalogue calls it "Sài Gòn", which shares no word with its official name. */
    private static final Pattern HO_CHI_MINH_CITY =
            Pattern.compile("((tp|thanh pho) ?)?(ho chi minh|hcm)( city)?|hcmc|saigon");

    private AssistantCities() {
    }

    /** The destination the city names; the part before a comma is the city ("Hội An, Quảng Nam"). */
    static Optional<LocationImage> find(LocationImageRepository areas, String city) {
        if (city == null) return Optional.empty();
        String asked = fold(city.split(",")[0]);
        if (asked.isEmpty()) return Optional.empty();
        if (HO_CHI_MINH_CITY.matcher(asked).matches()) asked = "sai gon";
        String name = asked;
        return areas.findBestMatch(name)
                .flatMap(found -> areas.findById(found.getId()))
                .filter(area -> sameCity(name, area.getFullAddress()));
    }

    /** The catalogue destination that a part after the first comma names: "Quận 3, Hồ Chí Minh". */
    static Optional<LocationImage> findWider(LocationImageRepository areas, String city) {
        String[] parts = city == null ? new String[0] : city.split(",");
        for (int i = 1; i < parts.length; i++) {
            Optional<LocationImage> wider = find(areas, parts[i]);
            if (wider.isPresent()) return wider;
        }
        return Optional.empty();
    }

    /**
     * The map's area that the asked city is: the first one of that name, else the map's first
     * answer, whose name may be in another language ("Japan" is "Nhật Bản"). That second choice is
     * refused when the name only contains the asked word ("Vinh" is not "Vịnh Chesapeake") or the
     * asker named a wider place too ("Quận 3, Hồ Chí Minh" came back as a commune of Hà Nội).
     */
    static Optional<PlaceHit> pick(String city, List<PlaceHit> hits) {
        String asked = fold(city.split(",")[0]);
        Optional<PlaceHit> named = hits.stream().filter(hit -> sameCity(asked, hit.name())).findFirst();
        if (named.isPresent() || city.contains(",") || asked.isEmpty()) return named;
        return hits.stream().findFirst()
                .filter(hit -> !(" " + fold(hit.name()) + " ").contains(" " + asked + " "));
    }

    /**
     * @param asked    the asked city, folded
     * @param areaName the destination as the catalogue writes it; brackets and dashes separate
     *                 its names ("An Giang (Châu Đốc)", "Cam Ranh - Bình Ba")
     */
    static boolean sameCity(String asked, String areaName) {
        if (areaName == null) return false;
        for (String part : areaName.split("[()/]| - ")) {
            String name = fold(part);
            if (name.isEmpty()) continue;
            String askedJoined = asked.replace(" ", "");
            String nameJoined = name.replace(" ", "");
            if (askedJoined.equals(nameJoined)) return true;
            if ((" " + asked + " ").contains(" " + name + " ")) return true;
            if (asked.contains(" ") && (" " + name + " ").contains(" " + asked + " ")) return true;
            if (Math.min(askedJoined.length(), nameJoined.length()) >= MIN_TYPO_LENGTH
                    && oneLetterApart(askedJoined, nameJoined)) {
                return true;
            }
        }
        return false;
    }

    private static String fold(String text) {
        return AssistantToolService.normalize(text).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** One letter changed, added or left out. */
    private static boolean oneLetterApart(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 1) return false;
        String shorter = a.length() <= b.length() ? a : b;
        String longer = a.length() <= b.length() ? b : a;
        int i = 0;
        while (i < shorter.length() && shorter.charAt(i) == longer.charAt(i)) i++;
        return shorter.length() == longer.length()
                ? shorter.substring(Math.min(i + 1, shorter.length())).equals(longer.substring(Math.min(i + 1, longer.length())))
                : shorter.substring(i).equals(longer.substring(i + 1));
    }
}
