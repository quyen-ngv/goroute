package com.ds.goroute.repository;

import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.PlaceSpot;
import com.ds.goroute.type.PlaceSpotKind;
import com.ds.goroute.type.PlaceSpotStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@code place_spot_submissions} (V313, epic 09 S06) and the nearby lookups its screens need. */
public interface PlaceSpotRepository {

    void insert(PlaceSpot spot);

    Optional<PlaceSpot> findById(UUID id);

    /** The row locked (SELECT ... FOR UPDATE) for the decision transaction. */
    Optional<PlaceSpot> lock(UUID id);

    /** Newest first, CANCELLED excluded. */
    List<PlaceSpot> findByUser(UUID userId, int limit, int offset);

    long countByUser(UUID userId);

    /** Every spot the user sent since the instant, cancelled ones included. */
    long countSubmittedSince(UUID userId, LocalDateTime since);

    /** PENDING to CANCELLED for its own submitter only; false when the row was not PENDING. */
    boolean cancel(UUID id, UUID userId, LocalDateTime now);

    /** Writes the decision only while the row is still PENDING; false otherwise. */
    boolean decide(UUID id, PlaceSpotStatus status, UUID placeId, String rejectionReason, UUID decidedBy,
                   LocalDateTime now);

    /** PENDING oldest first, any other status (or none) newest first. */
    List<PlaceSpot> findAdminPage(PlaceSpotStatus status, PlaceSpotKind kind, String q, int limit, int offset);

    long countAdmin(PlaceSpotStatus status, PlaceSpotKind kind, String q);

    /** PENDING spots within the radius, nearest first, optionally without one user's or one id. */
    List<PlaceSpot> findPendingNear(double latitude, double longitude, double radiusMeters, UUID excludeUserId,
                                    UUID excludeId, int limit);

    /** Catalogue places within the radius, nearest first; {@code visibleOnly} keeps what the app shows. */
    List<Place> findPlacesNear(double latitude, double longitude, double radiusMeters, boolean visibleOnly,
                               int limit);

    /** Live check-ins sharing a cluster key (user_checkins.location_key). */
    long countCheckinsWithLocationKey(String locationKey);
}
