package com.ds.goroute.entity;

import com.ds.goroute.type.ActivityStatus;
import com.ds.goroute.type.TransportMode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Activity {
    private UUID id;
    private UUID tripId;
    private Integer dayNumber;
    private Integer sortOrder;
    private String placeId;
    private UUID customPlaceId;  // Custom place reference
    private UUID placeRefId;
    /** Mapbox's id for a social-video stop that is not in `places` (V259). */
    private String mapboxId;
    /** The local event this stop is (epic 17, V285); null for an ordinary stop. */
    private UUID localEventId;
    private String name;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
    // For transport activities (category=transport): destination point (B).
    // lat/lng above represent the origin point (A); these fields stay NULL for non-transport activities.
    private BigDecimal endLat;
    private BigDecimal endLng;
    private String endAddress;
    private LocalTime startTime;
    private LocalTime endTime;
    private Integer endDayNumber;
    private BigDecimal estimatedCost;
    private String costCurrency;
    private String category;
    private TransportMode transportMode;
    private String distanceToNext;
    private String durationToNext;
    private Integer distanceValueToNext;
    private Integer durationValueToNext;
    private BigDecimal rating;
    private String photoUrl;
    private String notes;
    private String description;
    private ActivityStatus status;
    private UUID addedBy;

    // Special flags
    private Boolean isAccommodation;
    private Boolean isStartingPoint;
    private LocalDateTime startingPointDate;

    /** Kept in place by the Pengoo optimiser (V307); manual edits still move it. */
    private Boolean isPinned;

    // Booking reference
    private UUID bookingId;
    private String bookingSource; // KLOOK, VIATOR, null for user-created

    // Social-video provenance and explicit alternatives. Options are separate rows that can
    // share one time window; provenance remains editable after the trip is created.
    private String optionGroupId;
    private Integer optionIndex;
    private String relation;
    private UUID sourceSocialJobId;
    private String sourceSocialCandidateRef;

    /**
     * The catalogue place behind the stop, if any: the explicit reference, else a {@code placeId}
     * that is itself a catalogue uuid (how the app links a place when it adds one). The same rule
     * as {@code ActivityServiceImpl.linkedInternalPlaceId}.
     */
    public UUID catalogPlaceId() {
        if (placeRefId != null) {
            return placeRefId;
        }
        if (placeId == null || placeId.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(placeId.trim());
        } catch (IllegalArgumentException notAUuid) {
            return null;
        }
    }

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
