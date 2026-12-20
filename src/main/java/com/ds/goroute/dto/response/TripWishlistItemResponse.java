package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** One wish of a trip, or one backup option of an activity when {@code backupForActivityId} is set. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripWishlistItemResponse {
    private UUID id;
    private UUID tripId;
    private UUID backupForActivityId;
    /** The catalogue place ({@code places.id}) when the item is one; opens Place Detail. */
    private UUID placeId;
    private String mapboxId;
    private String name;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
    private String category;
    private String photoUrl;
    private String note;
    /** Who added it: id, full name and avatar only. */
    private UserResponse addedBy;
    private LocalDateTime createdAt;
}
