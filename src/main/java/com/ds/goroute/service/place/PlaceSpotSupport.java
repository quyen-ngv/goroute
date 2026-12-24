package com.ds.goroute.service.place;

import com.ds.goroute.dto.response.PlaceSpotCheckResponse;
import com.ds.goroute.dto.response.PlaceSpotResponse;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.PlaceSpot;
import com.ds.goroute.repository.PlaceSpotRepository;
import com.ds.goroute.utils.JsonUtils;
import com.ds.goroute.utils.LocationAreaMatcher;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Nearby lookups and response building shared by the app and console sides of place spots. */
@Component
@RequiredArgsConstructor
public class PlaceSpotSupport {

    /** Candidates read before the name-similar ones are moved to the front. */
    private static final int NEARBY_CANDIDATES = 20;
    static final int NEARBY_LIMIT = 5;

    private final PlaceSpotRepository spotRepository;

    /**
     * Catalogue places within the radius: those whose name looks like {@code name} first, then
     * nearest first; at most five.
     */
    public List<PlaceSpotCheckResponse.NearbyPlace> nearbyPlaces(double latitude, double longitude, double radius,
                                                                String name, boolean visibleOnly) {
        String wanted = LocationAreaMatcher.normalize(name);
        return spotRepository.findPlacesNear(latitude, longitude, radius, visibleOnly, NEARBY_CANDIDATES).stream()
                .sorted(Comparator.comparingInt((Place place) -> similar(wanted, place.getTitle()) ? 0 : 1)
                        .thenComparingDouble(place -> place.getDistance() == null ? 0 : place.getDistance()))
                .limit(NEARBY_LIMIT)
                .map(place -> PlaceSpotCheckResponse.NearbyPlace.builder()
                        .placeId(place.getId())
                        .name(place.getTitle())
                        .address(place.getAddress())
                        .latitude(place.getLatitude() == null ? null : place.getLatitude().doubleValue())
                        .longitude(place.getLongitude() == null ? null : place.getLongitude().doubleValue())
                        .distanceMeters(metres(place.getDistance()))
                        .thumbnailUrl(place.getThumbnail())
                        .build())
                .toList();
    }

    public List<PlaceSpotCheckResponse.NearbyPendingSpot> nearbyPending(double latitude, double longitude,
                                                                       double radius, UUID excludeUserId,
                                                                       UUID excludeId) {
        return spotRepository.findPendingNear(latitude, longitude, radius, excludeUserId, excludeId, NEARBY_LIMIT).stream()
                .map(spot -> PlaceSpotCheckResponse.NearbyPendingSpot.builder()
                        .id(spot.getId())
                        .name(spot.getName())
                        .kind(spot.getKind())
                        .distanceMeters(metres(spot.getDistanceMeters()))
                        .build())
                .toList();
    }

    /** Accent-free containment either way; an empty wanted name matches nothing. */
    static boolean similar(String wanted, String title) {
        if (wanted == null || wanted.isEmpty()) {
            return false;
        }
        String normalized = LocationAreaMatcher.normalize(title);
        return !normalized.isEmpty() && (normalized.contains(wanted) || wanted.contains(normalized));
    }

    public <T extends PlaceSpotResponse.PlaceSpotResponseBuilder<?, ?>> T fill(T builder, PlaceSpot spot,
                                                                              String placeName) {
        builder.id(spot.getId())
                .name(spot.getName())
                .kind(spot.getKind())
                .latitude(spot.getLatitude())
                .longitude(spot.getLongitude())
                .radiusMeters(spot.getRadiusMeters())
                .description(spot.getDescription())
                .overallRating(spot.getOverallRating())
                .reviewText(spot.getReviewText())
                .photos(photos(spot))
                .wardName(spot.getWardName())
                .provinceName(spot.getProvinceName())
                .addressLabel(spot.getAddressLabel())
                .status(spot.getStatus())
                .placeId(spot.getPlaceId())
                .placeName(placeName)
                .rejectionReason(spot.getRejectionReason())
                .createdAt(spot.getCreatedAt())
                .decidedAt(spot.getDecidedAt());
        return builder;
    }

    public static List<String> photos(PlaceSpot spot) {
        if (spot.getPhotos() == null || spot.getPhotos().isBlank()) {
            return List.of();
        }
        List<String> parsed = JsonUtils.fromJson(spot.getPhotos(), new TypeReference<List<String>>() {});
        return parsed == null ? List.of() : parsed;
    }

    private static Integer metres(Double distance) {
        return distance == null ? null : (int) Math.round(distance);
    }
}
