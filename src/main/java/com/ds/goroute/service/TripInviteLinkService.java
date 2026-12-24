package com.ds.goroute.service;

import com.ds.goroute.dto.response.TripInviteAcceptedResponse;
import com.ds.goroute.dto.response.TripInviteLinkResponse;
import com.ds.goroute.dto.response.TripInvitePreviewResponse;

import java.util.Optional;
import java.util.UUID;

/**
 * The invite link of a trip: the owner shares it, whoever opens it sees a short preview and joins
 * as a viewer at once. Unlike the 8-character share code, which only asks the owner for access.
 */
public interface TripInviteLinkService {

    /** The trip's link, created on first use. Owner only, like every other way to invite. */
    TripInviteLinkResponse getOrCreate(UUID tripId, UUID userId);

    /** Turns the link off; the next {@link #getOrCreate} makes a different one. Owner only. */
    void revoke(UUID tripId, UUID userId);

    /** Removing somebody turns the link off, or the one they still hold would let them back in. */
    void onMemberRemoved(UUID tripId);

    /** The trip behind a link; empty when the link was turned off or the trip is gone or taken down. */
    Optional<TripInvitePreviewResponse> preview(String token, UUID viewerId);

    /** Joins the trip. Somebody already in it just gets its id back. */
    TripInviteAcceptedResponse accept(String token, UUID userId);
}
