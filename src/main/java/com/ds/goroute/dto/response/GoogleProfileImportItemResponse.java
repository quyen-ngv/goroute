package com.ds.goroute.dto.response;

import com.ds.goroute.type.GoogleProfileItemKind;
import com.ds.goroute.type.GoogleProfileItemStatus;
import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Value
@Builder
public class GoogleProfileImportItemResponse {
    UUID id;
    String placeName;
    String address;
    String googleMapsUrl;
    GoogleProfileItemKind kind;
    List<String> categories;
    Integer placeReviewCount;
    Integer rating;
    String caption;
    List<String> photos;
    LocalDateTime visitedAt;
    String skipReason;
    /** False when it can never be a check-in: no photo, no position, or a visit too long ago. */
    boolean importable;
    GoogleProfileItemStatus status;
    String error;
    UUID placeId;
    UUID checkinId;
}
