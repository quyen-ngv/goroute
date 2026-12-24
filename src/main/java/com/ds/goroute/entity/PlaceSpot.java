package com.ds.goroute.entity;

import com.ds.goroute.type.PlaceSpotKind;
import com.ds.goroute.type.PlaceSpotStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** One row of {@code place_spot_submissions} (V313). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlaceSpot {
    private UUID id;
    private UUID userId;
    private String name;
    private PlaceSpotKind kind;
    private PlaceSpotStatus status;
    private Double latitude;
    private Double longitude;
    private Integer radiusMeters;
    private String description;
    private Integer overallRating;
    private String reviewText;
    /** JSON array of storage URLs. */
    private String photos;
    private UUID checkinId;
    private String wardCode;
    private String wardName;
    private String provinceCode;
    private String provinceName;
    private String addressLabel;
    private UUID placeId;
    private String rejectionReason;
    private UUID decidedBy;
    private LocalDateTime decidedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    /** Metres from the query point; set by the nearby queries only. */
    private Double distanceMeters;
}
