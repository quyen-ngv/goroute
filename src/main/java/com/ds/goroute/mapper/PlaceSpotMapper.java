package com.ds.goroute.mapper;

import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.PlaceSpot;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** SQL of {@code place_spot_submissions} (V313, epic 09 S06) and its nearby lookups. */
@Mapper
public interface PlaceSpotMapper {

    int insert(PlaceSpot spot);

    PlaceSpot findById(@Param("id") UUID id);

    /** The row locked for the decision transaction. */
    PlaceSpot lock(@Param("id") UUID id);

    /** Newest first, CANCELLED excluded. */
    List<PlaceSpot> findByUser(@Param("userId") UUID userId, @Param("limit") int limit, @Param("offset") int offset);

    long countByUser(@Param("userId") UUID userId);

    /** Every spot sent since the instant, cancelled ones included. */
    long countSubmittedSince(@Param("userId") UUID userId, @Param("since") LocalDateTime since);

    /** PENDING → CANCELLED for its own submitter only; 0 otherwise. */
    int cancel(@Param("id") UUID id, @Param("userId") UUID userId, @Param("now") LocalDateTime now);

    /** Writes the decision while the row is still PENDING; 0 otherwise. */
    int decide(@Param("id") UUID id,
               @Param("status") String status,
               @Param("placeId") UUID placeId,
               @Param("rejectionReason") String rejectionReason,
               @Param("decidedBy") UUID decidedBy,
               @Param("now") LocalDateTime now);

    /** PENDING oldest first, any other status (or none) newest first. */
    List<PlaceSpot> findAdminPage(@Param("status") String status,
                                  @Param("kind") String kind,
                                  @Param("q") String q,
                                  @Param("limit") int limit,
                                  @Param("offset") int offset);

    long countAdmin(@Param("status") String status, @Param("kind") String kind, @Param("q") String q);

    /** PENDING spots within the radius, nearest first, optionally without one user's or one id. */
    List<PlaceSpot> findPendingNear(@Param("latitude") double latitude,
                                    @Param("longitude") double longitude,
                                    @Param("radiusMeters") double radiusMeters,
                                    @Param("excludeUserId") UUID excludeUserId,
                                    @Param("excludeId") UUID excludeId,
                                    @Param("limit") int limit);

    /**
     * Catalogue places within the radius, nearest first; identity and display columns only,
     * {@code distance} in metres. {@code visibleOnly} keeps what the app may show.
     */
    List<Place> findPlacesNear(@Param("latitude") double latitude,
                               @Param("longitude") double longitude,
                               @Param("radiusMeters") double radiusMeters,
                               @Param("visibleOnly") boolean visibleOnly,
                               @Param("limit") int limit);

    /** Live check-ins that share a cluster key (user_checkins.location_key). */
    long countCheckinsWithLocationKey(@Param("locationKey") String locationKey);
}
