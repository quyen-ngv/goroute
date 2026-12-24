package com.ds.goroute.thirdparty.scrape;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** {@code POST /api/v1/places/google-record}: what Google Maps shows now for one place. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GooglePlaceRecordResponse(Status status, GooglePlace place) {

    /** BLOCKED: Google refused the request, so nothing is known about the place. */
    public enum Status { OK, NOT_FOUND, BLOCKED }

    /**
     * @param closed      FOREVER, FOR_NOW or null while open
     * @param openHours   English day name to Google's own hour texts; null when Google shows none
     * @param specialDays days whose hours are of a holiday this week, not the usual ones
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GooglePlace(String placeId, String dataId, String nameEn, String nameVi, String address,
                              BigDecimal latitude, BigDecimal longitude, String phone, List<String> categories,
                              BigDecimal rating, Integer reviewCount, String closed,
                              Map<String, List<String>> openHours, List<String> specialDays) {
    }
}
