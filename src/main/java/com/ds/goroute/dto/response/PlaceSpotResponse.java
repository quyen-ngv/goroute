package com.ds.goroute.dto.response;

import com.ds.goroute.type.PlaceSpotKind;
import com.ds.goroute.type.PlaceSpotStatus;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** A place spot as its submitter sees it (epic 09, S06). */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class PlaceSpotResponse {
    private UUID id;
    private String name;
    private PlaceSpotKind kind;
    private Double latitude;
    private Double longitude;
    private Integer radiusMeters;
    private String description;
    private Integer overallRating;
    private String reviewText;
    private List<String> photos;
    private String wardName;
    private String provinceName;
    private String addressLabel;
    private PlaceSpotStatus status;
    /** places.id, when APPROVED or MERGED. */
    private UUID placeId;
    private String placeName;
    private String rejectionReason;
    private LocalDateTime createdAt;
    private LocalDateTime decidedAt;
}
