package com.ds.goroute.dto.response;

import com.ds.goroute.type.PlaceEditField;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** A catalogue place next to what Google Maps shows for it. */
@Value
@Builder
public class GooglePlaceCheckResponse {
    UUID placeId;
    String googlePlaceId;
    String name;
    String address;
    String thumbnail;
    String googleMapsLink;
    String visibilityStatus;
    /** CHANGED, SAME, NOT_FOUND or IGNORED; BLOCKED when Google refused just now (nothing is stored). */
    String status;
    List<Change> changes;
    LocalDateTime checkedAt;
    LocalDateTime appliedAt;

    /** One field that differs; both values have the shape of a place edit suggestion. */
    @Value
    @Builder
    public static class Change {
        PlaceEditField field;
        JsonNode current;
        JsonNode google;
        /** An approved edit suggestion locked the field: a person already corrected it. */
        boolean locked;
        /** LOCATION only: how far apart the two pins are. */
        Integer distanceMeters;
    }
}
