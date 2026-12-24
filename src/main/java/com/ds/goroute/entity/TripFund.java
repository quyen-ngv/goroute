package com.ds.goroute.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A trip's shared fund ("quỹ chung", V314). Its money is held by one person of the trip, a user
 * or a guest member; contributions, refunds and handovers are settlements with this fund's id.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripFund {
    private UUID id;
    private UUID tripId;
    private String name;
    private String currency;
    private UUID holderUserId;
    private UUID holderGuestMemberId;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime deletedAt;
}
