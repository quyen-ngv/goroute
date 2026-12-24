package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;
import java.util.UUID;

/**
 * A place spot in the console. The list leaves the three nearby fields null; the detail fills
 * them (places within 300 m, other pending spots within 200 m, check-ins of the spot's cluster).
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class AdminPlaceSpotResponse extends PlaceSpotResponse {
    private UUID userId;
    private String userDisplayName;
    private String username;
    private String avatarUrl;
    private UUID checkinId;
    private List<PlaceSpotCheckResponse.NearbyPlace> nearbyPlaces;
    private List<PlaceSpotCheckResponse.NearbyPendingSpot> nearbyPending;
    private Long clusterCheckinCount;
}
