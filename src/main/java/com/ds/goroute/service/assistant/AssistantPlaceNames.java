package com.ds.goroute.service.assistant;

import com.ds.goroute.entity.PlaceTranslation;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.service.PlaceTranslationService;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Catalogue place names in the asker's or reader's language for what Pengoo reads and shows.
 *
 * <p>A place's {@code title} is often Google's English name (the nationwide import searches with
 * {@code hl=en} and keeps the Vietnamese name as a {@code vi} translation), so tool rows, the trip
 * snapshot and plan cards that used the title put "Ngo Quyen Hill" into a Vietnamese answer. The
 * name is resolved like everywhere else in the app ({@link PlaceTranslationService#localizedName}:
 * the locale, its Chinese sibling, English, Vietnamese); a place without translations keeps its
 * title. Stored payloads keep the title, so {@link PlaceTranslationService#localizedCopy} still
 * recognises a copied name when a reader in another language opens the trip.
 */
final class AssistantPlaceNames {

    private AssistantPlaceNames() {
    }

    /** Place id → its name in {@code locale}, only for places that have one; one query. */
    static Map<UUID, String> localized(PlaceRepository places, Collection<UUID> placeIds, String locale) {
        Map<UUID, List<PlaceTranslation>> translations = translations(places, placeIds);
        Map<UUID, String> out = new HashMap<>();
        translations.forEach((placeId, rows) -> {
            String name = PlaceTranslationService.localizedName(rows, locale);
            if (name != null) out.put(placeId, name);
        });
        return out;
    }

    /** Place id → every translation of it; empty when there is nothing to read. */
    static Map<UUID, List<PlaceTranslation>> translations(PlaceRepository places, Collection<UUID> placeIds) {
        if (places == null || placeIds == null) return Map.of();
        List<UUID> ids = placeIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Map.of();
        Map<UUID, List<PlaceTranslation>> found = places.findTranslationsByPlaceIds(ids);
        return found == null ? Map.of() : found;
    }

    /**
     * Replaces the {@code name} of each row whose {@code id} is a catalogue place with that place's
     * name in {@code locale}. Rows of other kinds (map places, events) are left as they are.
     */
    static void localizeRows(PlaceRepository places, List<Map<String, Object>> rows, String locale) {
        if (rows == null || rows.isEmpty()) return;
        Map<UUID, String> names = localized(places, rows.stream()
                .map(row -> row.get("id") instanceof UUID id ? id : null)
                .filter(Objects::nonNull)
                .toList(), locale);
        if (names.isEmpty()) return;
        for (Map<String, Object> row : rows) {
            if (row.get("id") instanceof UUID id && names.containsKey(id)) row.put("name", names.get(id));
        }
    }
}
