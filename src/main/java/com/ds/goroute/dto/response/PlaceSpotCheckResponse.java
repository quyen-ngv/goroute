package com.ds.goroute.dto.response;

import com.ds.goroute.type.PlaceSpotKind;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

/** POST /v1/api/place-spots/check. Database and PostGIS only; no paid map call. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlaceSpotCheckResponse {
    private List<NearbyPlace> nearbyPlaces;
    private List<NearbyPendingSpot> nearbyPending;
    private GeoName ward;
    private GeoName province;
    private String addressLabel;
    private int remainingToday;
    /** PLACE_SPOT/ENABLED, or the caller is a beta user. Sending is refused (4030631) when false. */
    private boolean enabled;

    /** A catalogue place near the pin; {@code placeId} is places.id. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NearbyPlace {
        private UUID placeId;
        private String name;
        private String address;
        private Double latitude;
        private Double longitude;
        private Integer distanceMeters;
        private String thumbnailUrl;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NearbyPendingSpot {
        private UUID id;
        private String name;
        private PlaceSpotKind kind;
        private Integer distanceMeters;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GeoName {
        private String code;
        private String name;
    }
}
