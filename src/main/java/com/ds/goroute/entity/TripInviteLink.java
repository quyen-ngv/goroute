package com.ds.goroute.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** The live invite link of a trip ({@code trip_invite_links}); at most one per trip. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripInviteLink {
    private UUID tripId;
    private String token;
    private UUID createdBy;
    private LocalDateTime createdAt;
}
