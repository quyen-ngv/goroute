package com.ds.goroute.entity;

import com.ds.goroute.type.GooglePlaceCheckStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** One row of {@code google_place_checks} (V322): the latest comparison of a place with Google. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GooglePlaceCheck {
    private UUID placeId;
    private GooglePlaceCheckStatus status;
    /** JSON of Google's record; null for NOT_FOUND. */
    private String google;
    /** Comma-separated PlaceEditField names. */
    private String changedFields;
    private LocalDateTime checkedAt;
    private LocalDateTime appliedAt;
    private UUID appliedBy;
}
