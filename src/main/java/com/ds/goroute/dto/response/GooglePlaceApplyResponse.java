package com.ds.goroute.dto.response;

import java.util.List;
import java.util.UUID;

/** @param places the places as they compare after the change */
public record GooglePlaceApplyResponse(List<GooglePlaceCheckResponse> places, List<Failure> failures) {

    public record Failure(UUID placeId, String message) {
    }
}
