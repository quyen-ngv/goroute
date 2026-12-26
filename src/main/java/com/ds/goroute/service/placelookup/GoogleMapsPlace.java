package com.ds.goroute.service.placelookup;

import java.math.BigDecimal;

/**
 * One place Google Maps answered a name search with ({@link GoogleMapsPlaceSearch}).
 *
 * @param placeId       Google's own place id ({@code ChIJ…}), the value {@code places.place_id} holds
 * @param googleMapsUrl a link that opens exactly this place; the place import jobs take it as is
 * @param reviewCount   Google's review count, or null when it was not in the answer
 * @param rating        Google's score (1..5), or null when it was not in the answer or the cache
 */
public record GoogleMapsPlace(
        String placeId,
        String name,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        String category,
        String googleMapsUrl,
        Integer reviewCount,
        BigDecimal rating) {
}
