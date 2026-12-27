package com.ds.goroute.repository;

import com.ds.goroute.dto.response.PlaceDetailRefreshCandidateResponse;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.PlacePromotionRow;
import com.ds.goroute.entity.PlaceTrendingRow;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PlaceRepository {

    void insert(Place place);

    void update(Place place);

    void updateReviewRefreshMetadata(Place place);

    Optional<Place> findById(UUID id);

    Place findByPlaceId(String placeId);

    Place findByCid(String cid);

    List<String> findExistingPlaceIds(List<String> placeIds);

    List<String> findExistingCids(List<String> cids);

    /** Only {@code id}, {@code place_id} and {@code cid} of the places with these Google place ids. */
    List<Place> findReferencesByPlaceIds(List<String> placeIds);

    /** Only {@code id}, {@code place_id} and {@code cid} of the places with these Google cids. */
    List<Place> findReferencesByCids(List<String> cids);

    Place findNearCoordinates(BigDecimal latitude, BigDecimal longitude, BigDecimal maxDistanceMeters);

    /**
     * Up to {@code limit} places within the radius, nearest first, with only the identity
     * columns (id, placeId, cid, title, address, latitude, longitude, distance in metres).
     * Load the full row with {@link #findById} once one is chosen.
     */
    List<Place> findNearbyIdentityCandidates(BigDecimal latitude, BigDecimal longitude,
                                             BigDecimal maxDistanceMeters, int limit);

    boolean existsById(UUID id);

    /** Ward and province codes of one place; empty when the place does not exist. */
    Optional<Place> findGeoCodes(UUID id);

    /**
     * List-card columns for the ids, in no particular order. {@code publicOnly} keeps only
     * places a guest may see (visibility and lifecycle ACTIVE).
     */
    List<Place> findListSummaryByIds(List<UUID> ids, boolean publicOnly);

    /**
     * Public places within {@code radiusMeters} of the point that trips or check-ins used in the
     * last {@code days} days, most used first, at most {@code limit}. With {@code includePromoted}
     * the area's places promoted right now lead the list, used or not.
     */
    List<PlaceTrendingRow> findTrendingUsage(BigDecimal latitude, BigDecimal longitude, BigDecimal radiusMeters,
                                             List<String> placeGroups, int days, boolean excludeAiTrips,
                                             boolean includePromoted, int limit);

    /**
     * {@link #findTrendingUsage} for the AI trip planner: counted in people (distinct trip owners,
     * distinct check-in users), only places two different people used in the window, without
     * trips an AI job or a Pengoo card created, and without promotions.
     */
    List<PlaceTrendingRow> findTrendingByTravellers(BigDecimal latitude, BigDecimal longitude,
                                                    BigDecimal radiusMeters, List<String> placeGroups,
                                                    int days, int limit);

    /**
     * The use {@link #findTrendingByTravellers} counts, for the given places wherever they are and
     * from one person up. {@code tripCount} is people who planned the place, {@code checkinCount}
     * people who checked in there; a place nobody used is absent.
     */
    List<PlaceTrendingRow> findTravellerUse(Collection<UUID> ids, int days);

    /** Promotes the place for {@code days} days from now; {@code days == null} ends the promotion. False when no such place. */
    boolean updatePromotion(UUID id, Integer days, int priority);

    /** The place's promotion as it stands now (no end date when it is not promoted); empty when no such place. */
    Optional<PlacePromotionRow> findPromotion(UUID id);

    /** Places promoted right now, highest priority first. */
    List<PlacePromotionRow> findActivePromotions(int limit);

    /** Map-pin columns for the ids that a guest may see, in no particular order. */
    List<Place> findMapPinsByIds(List<UUID> ids);

    /**
     * Recounts the usage counts (V225) of {@code placeIds}, or of every place when null, and
     * returns the ids whose counts changed.
     */
    List<UUID> recomputeUsageCounts(List<UUID> placeIds);

    /** Catalogue ids of the places named by catalogue id or by Google place id. */
    List<UUID> findIdsByReferences(Collection<UUID> ids, Collection<String> googlePlaceIds);

    /** The place's usage counts (V225); empty when there is no such place. */
    Optional<Place> findUsageCounts(UUID id);

    /** Newest first ({@code created_at DESC, id DESC}), list-card columns only. */
    List<Place> findListPage(List<String> placeGroups, boolean publicOnly, int limit, int offset);

    /** Keyset page (ids after {@code afterId}, ascending) of the columns the search index stores. */
    List<Place> findSearchIndexPage(UUID afterId, int limit);

    Optional<Place> findSearchIndexRow(UUID id);

    /**
     * Every translated name and description of the given places, grouped by place: what a
     * response that names places (a check-in, an activity, a saved place) resolves the
     * reader's language from. One query per 500 ids; a place with no translation is absent.
     */
    java.util.Map<UUID, List<com.ds.goroute.entity.PlaceTranslation>> findTranslationsByPlaceIds(
            java.util.Collection<UUID> placeIds);

    /** The oldest changes the search index has not read yet, one per change, so a place may repeat. */
    List<com.ds.goroute.entity.PlaceSearchChange> findSearchChanges(int limit);

    void deleteSearchChanges(java.util.Collection<Long> changeIds);

    void deleteAllSearchChanges();

    List<Place> findAll();

    long countAll();

    List<Place> findPage(int limit, int offset);

    List<Place> findFilteredPage(@Param("search") String search, @Param("searchId") UUID searchId,
                                 @Param("placeGroups") List<String> placeGroups,
                                 @Param("subTypes") List<String> subTypes,
                                 @Param("visibilityStatus") List<String> visibilityStatus, @Param("trustLevel") List<String> trustLevel,
                                 @Param("locationImageIds") List<UUID> locationImageIds,
                                 @Param("sort") String sort, @Param("descending") boolean descending,
                                 @Param("limit") int limit, @Param("offset") int offset);

    List<PlaceDetailRefreshCandidateResponse> findDetailRefreshCandidates(
            UUID placeId, boolean includeInactive, int limit);

    long countFiltered(@Param("search") String search, @Param("searchId") UUID searchId,
                       @Param("placeGroups") List<String> placeGroups,
                       @Param("subTypes") List<String> subTypes,
                       @Param("visibilityStatus") List<String> visibilityStatus, @Param("trustLevel") List<String> trustLevel,
                       @Param("locationImageIds") List<UUID> locationImageIds);

    List<Place> findByIds(List<UUID> ids);

    /** What a feed card shows of each place: no raw_data, menu, popular times or AI texts. */
    List<Place> findCardsByIds(List<UUID> ids);

    List<Place> findByPlaceIds(List<String> placeIds);

    List<Place> findActiveForAiWithinRadius(BigDecimal latitude, BigDecimal longitude,
                                            BigDecimal radiusKm, List<String> placeGroups, int limit);

    /**
     * {@link #findActiveForAiWithinRadius} restricted to one tourist area; a null area means no
     * area restriction (a destination outside every curated area, e.g. abroad).
     */
    List<Place> findActiveForAiInArea(BigDecimal latitude, BigDecimal longitude, BigDecimal radiusKm,
                                      com.ds.goroute.entity.LocationImage area, List<String> placeGroups, int limit);

    /** How many places the AI planner could be offered in one tourist area; 0 for an area without coordinates. */
    int countActiveForAiInArea(com.ds.goroute.entity.LocationImage area);

    /** {@link #findActiveForAiInArea} limited to the given place ids (an empty list finds nothing). */
    List<Place> findActiveForAiInArea(BigDecimal latitude, BigDecimal longitude, BigDecimal radiusKm,
                                      com.ds.goroute.entity.LocationImage area, List<String> placeGroups,
                                      List<UUID> ids, int limit);

    void delete(UUID id);

    /** Replaces the drawn verification area; null clears it. */
    void updateVerificationGeometry(UUID id, String geoJson);

    void updateWardCode(UUID id, String wardCode);

    /** Replaces the place's sub-types; the generic {@link #update} never touches them. */
    void updateSubTypes(UUID id, String[] subTypes);

    /** Replaces the place's search aliases; the generic {@link #update} never touches them. */
    void updateSearchAliases(UUID id, String[] searchAliases);

    /** Point-in-polygon against the ward table; returns rows changed (0 outside every boundary). */
    int assignWard(UUID id);

    /**
     * Whether the point counts as inside the place's drawn area, allowing the fix's own
     * accuracy as slack. Null when the place has no drawn area.
     */
    Boolean isWithinVerificationGeometry(UUID id, BigDecimal latitude, BigDecimal longitude, BigDecimal accuracyMeters);

    /** Validity, reason and area (km²) of a GeoJSON geometry, as PostGIS sees it. */
    GeometryValidation validateGeometry(String geoJson);

    /** Image columns and compression record of a place (epic 06 §2.13). */
    Optional<com.ds.goroute.entity.PlaceImageState> findImageState(UUID id);

    /** Writes the compression record unless the place already has one; false when it did. */
    boolean recordImageCompression(UUID id, String recordJson);

    /** Ids of places with images and no compression record, in id order after {@code afterId}. */
    List<UUID> findImageCompressionPendingIds(UUID afterId, int limit);

    long countImageCompressionPending();

    // Place edit suggestions (epic 09, V286): narrow writes, never the whole-row update.

    /** PlaceEditField names locked against the re-scrape; empty when none. */
    List<String> findLockedFields(UUID id);

    void addLockedFields(UUID id, Collection<String> fields);

    void removeLockedField(UUID id, String field);

    /** What decides whether a place takes edit suggestions. */
    Optional<com.ds.goroute.entity.PlaceEditGuard> findEditGuard(UUID id);

    void updateAddress(UUID id, String address);

    void updateLocation(UUID id, BigDecimal latitude, BigDecimal longitude);

    /** {@code open_hours} and {@code regular} together, as JSON text. */
    void updateOpenHours(UUID id, String openHoursJson);

    void updatePhone(UUID id, String phone);

    /** The row's own name (Google's English one), under the translations. */
    void updateTitle(UUID id, String title);

    void updateWebsite(UUID id, String website);

    void updatePriceRange(UUID id, String priceRange);

    /** Google's business status text ({@code places.status}); empty while open. */
    void updateStatusText(UUID id, String status);

    /** Visibility, and the place it was merged into when not null. */
    void updateVisibility(UUID id, com.ds.goroute.type.PlaceVisibilityStatus visibility, UUID mergedIntoPlaceId);

    void updatePlaceGroup(UUID id, com.ds.goroute.type.PlaceGroup placeGroup);

    void updateAttributes(UUID id, String attributesJson);

    record GeometryValidation(boolean valid, String reason, double areaKm2, String geometryType) {
    }
}
