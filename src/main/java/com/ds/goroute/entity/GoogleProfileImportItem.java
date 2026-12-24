package com.ds.goroute.entity;

import com.ds.goroute.type.GoogleProfileItemKind;
import com.ds.goroute.type.GoogleProfileItemStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** One Google Maps review of an imported profile ({@code google_profile_import_items}, V322). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GoogleProfileImportItem {
    private UUID id;
    private UUID importId;
    private String googleReviewId;
    private String googlePlaceId;
    private String googleDataId;
    private String googleMapsUrl;
    private String placeName;
    private String address;
    private BigDecimal latitude;
    private BigDecimal longitude;
    private GoogleProfileItemKind kind;
    /** JSON array of Google category names. */
    private String categories;
    private Integer placeReviewCount;
    private Integer rating;
    private String caption;
    /** JSON array of Google photo URLs. */
    private String photos;
    private LocalDateTime visitedAt;
    private String skipReason;
    private GoogleProfileItemStatus status;
    private String error;
    private UUID placeId;
    private UUID checkinId;
}
