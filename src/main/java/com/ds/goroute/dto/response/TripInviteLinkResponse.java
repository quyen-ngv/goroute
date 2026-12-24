package com.ds.goroute.dto.response;

/** The link the owner shares, {@code https://<host>/goroute/j/{token}}. */
public record TripInviteLinkResponse(String token, String url) {
}
