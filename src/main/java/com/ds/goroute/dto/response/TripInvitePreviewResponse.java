package com.ds.goroute.dto.response;

import lombok.Builder;

import java.time.LocalDate;
import java.util.UUID;

/**
 * What someone holding an invite link sees before joining: enough to recognise the trip, nothing
 * of its itinerary, addresses, stays or money.
 *
 * @param tripId set only when the viewer is already in the trip ({@code joined})
 */
@Builder
public record TripInvitePreviewResponse(
        String tripName,
        String coverImageUrl,
        String destination,
        LocalDate startDate,
        LocalDate endDate,
        int stopsCount,
        int membersCount,
        String ownerName,
        String ownerAvatarUrl,
        boolean joined,
        UUID tripId) {
}
