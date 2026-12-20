package com.ds.goroute.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A place the trip's members want to visit and have not scheduled ({@code trip_wishlist_items},
 * V301), or a backup option of one activity when {@code backupForActivityId} is set.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripWishlistItem {
    private UUID id;
    private UUID tripId;
    /** The live activity this item is a backup of; null for a plain wish. */
    private UUID backupForActivityId;
    /** As on an activity: a {@code places.id}, a legacy Google id, or null. */
    private String placeId;
    private UUID placeRefId;
    private String mapboxId;
    private String name;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
    private String category;
    private String photoUrl;
    private String note;
    private UUID addedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
