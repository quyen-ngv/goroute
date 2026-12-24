package com.ds.goroute.thirdparty.scrape;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** {@code POST /api/v1/profile-reviews/read} and {@code /parse}. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GoogleProfileReviewsResponse(Profile profile, List<Item> items) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Profile(String contributorId, String name, Integer reviewCount) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Item(String reviewId, String googlePlaceId, String googleFeatureId, String googleMapsUrl,
                       String placeName, String address, BigDecimal latitude, BigDecimal longitude,
                       Integer placeReviewCount, List<String> categories, String kind, Integer rating,
                       String caption, OffsetDateTime visitedAt, List<String> photos, String skipReason) {
    }
}
