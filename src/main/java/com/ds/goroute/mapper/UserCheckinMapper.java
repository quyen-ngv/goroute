package com.ds.goroute.mapper;

import com.ds.goroute.dto.FeedPlaceKind;
import com.ds.goroute.entity.CheckinCluster;
import com.ds.goroute.entity.CheckinClusterDecision;
import com.ds.goroute.entity.UserCheckin;
import com.ds.goroute.entity.UserCheckinLocationHistory;
import com.ds.goroute.entity.CameraLookUsageRow;
import com.ds.goroute.entity.UserCheckinPhoto;
import com.ds.goroute.entity.CheckinLikeCount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Mapper
public interface UserCheckinMapper {

    int insert(UserCheckin checkin);

    int update(UserCheckin checkin);

    int updateVerification(UserCheckin checkin);

    List<com.ds.goroute.dto.response.VisitedWardResponse> findVisitedWards(@Param("userId") UUID userId,
                                                                           @Param("includePrivate") boolean includePrivate);

    UserCheckin findById(@Param("id") UUID id);

    List<UserCheckin> findByIds(@Param("ids") java.util.Collection<UUID> ids);

    /** Resolves a repeated submit of the same composition back to the row it created. */
    UserCheckin findMine(@Param("userId") UUID userId,
                         @Param("activityId") UUID activityId,
                         @Param("placeId") UUID placeId,
                         @Param("tripId") UUID tripId);

    UserCheckin findByIdempotencyKey(@Param("userId") UUID userId,
                                     @Param("idempotencyKey") String idempotencyKey);

    /**
     * Public feed: posts with photos first, newest first within each group. With a cursor
     * (all three cursor values set) it returns the rows after that sort key and the offset
     * should be 0.
     */
    List<UserCheckin> findFeed(@Param("excludeUserId") UUID excludeUserId,
                               @Param("latitude") BigDecimal latitude,
                               @Param("longitude") BigDecimal longitude,
                               @Param("radiusKm") BigDecimal radiusKm,
                               @Param("kind") FeedPlaceKind kind,
                               @Param("cursorHasPhoto") Boolean cursorHasPhoto,
                               @Param("cursorCreatedAt") LocalDateTime cursorCreatedAt,
                               @Param("cursorId") UUID cursorId,
                               @Param("limit") int limit,
                               @Param("offset") int offset);

    /**
     * Public check-ins by the people {@code viewerId} follows, newest first; with a focus
     * point, those in its province first, then by 100 km ring (see the XML).
     */
    List<UserCheckin> findFollowingFeed(@Param("viewerId") UUID viewerId,
                                        @Param("focusLat") Double focusLat,
                                        @Param("focusLng") Double focusLng,
                                        @Param("kind") FeedPlaceKind kind,
                                        @Param("limit") int limit,
                                        @Param("offset") int offset);

    List<UserCheckin> findByUser(@Param("userId") UUID userId,
                                 @Param("includePrivate") boolean includePrivate,
                                 @Param("byPosted") boolean byPosted,
                                 @Param("limit") int limit,
                                 @Param("offset") int offset);

    long countByUser(@Param("userId") UUID userId, @Param("includePrivate") boolean includePrivate);

    /**
     * The public check-ins {@code userId} was tagged on as a companion (V315), newest posted
     * first, without removed or taken-down posts, and without authors blocked either way with
     * {@code userId} or with {@code viewerId} (null for a guest).
     */
    List<UserCheckin> findTaggedForUser(@Param("userId") UUID userId,
                                        @Param("viewerId") UUID viewerId,
                                        @Param("limit") int limit,
                                        @Param("offset") int offset);

    List<UserCheckin> findByPlace(@Param("placeId") UUID placeId,
                                  @Param("limit") int limit,
                                  @Param("offset") int offset);

    /** Public check-ins written during one trip, oldest first. */
    List<UserCheckin> findByTrip(@Param("tripId") UUID tripId, @Param("limit") int limit);

    List<UserCheckin> findMineForTrip(@Param("userId") UUID userId, @Param("tripId") UUID tripId,
                                      @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                                      @Param("limit") int limit);

    List<UserCheckin> findByLocalEvent(@Param("eventId") UUID eventId,
                                       @Param("limit") int limit,
                                       @Param("offset") int offset);

    long countByLocalEvent(@Param("eventId") UUID eventId);

    List<UUID> findCheckedInLocalEventIds(@Param("userId") UUID userId,
                                          @Param("eventIds") java.util.Collection<UUID> eventIds);

    long countByUserAndPlace(@Param("userId") UUID userId,
                             @Param("placeId") UUID placeId);

    /** The check-in currently backing each author's one review of this place. */
    List<UserCheckin> findLatestRatedPerUserForPlace(@Param("placeId") UUID placeId);

    List<UserCheckin> findByLocationKey(@Param("locationKey") String locationKey,
                                        @Param("limit") int limit,
                                        @Param("offset") int offset);

    /** Counts this author's check-ins in a location cluster without a public-feed limit. */
    long countByUserAndLocationKey(@Param("userId") UUID userId,
                                   @Param("locationKey") String locationKey);

    /**
     * The user's most recent rating at one spot. Used when a cluster is promoted: a person
     * can have rated the same spot several times, and a review is one per person, so the
     * most recent opinion is the one that becomes the review.
     */
    List<UserCheckin> findLatestRatedPerUserForLocationKey(@Param("locationKey") String locationKey);

    List<UserCheckin> findByLocationKeyAndPlace(@Param("locationKey") String locationKey,
                                                @Param("placeId") UUID placeId);

    int markRemoved(@Param("id") UUID id, @Param("userId") UUID userId);

    /**
     * Soft-deleted check-ins whose photo rows have not been purged yet.
     * The cleanup job consumes this bounded queue in oldest-removal order.
     */
    List<UUID> findRemovedCheckinIdsWithPhotos(@Param("limit") int limit);

    int attachPlaceToCluster(@Param("locationKey") String locationKey, @Param("placeId") UUID placeId);

    int attachReview(@Param("id") UUID id, @Param("reviewId") UUID reviewId);

    int detachReview(@Param("reviewId") UUID reviewId);

    int recordReward(@Param("id") UUID id,
                     @Param("rewardPoints") int rewardPoints,
                     @Param("rewardReason") String rewardReason);

    /** Points already granted today, for the daily cap. */
    Integer sumRewardPointsSince(@Param("userId") UUID userId, @Param("since") LocalDateTime since);

    int insertPhoto(UserCheckinPhoto photo);

    List<UserCheckinPhoto> findPhotos(@Param("checkinId") UUID checkinId);

    List<UserCheckinPhoto> findPhotosForCheckins(@Param("checkinIds") List<UUID> checkinIds);

    int deletePhotos(@Param("checkinId") UUID checkinId);

    List<CameraLookUsageRow> countPhotosByFilterKeys(@Param("keys") List<String> keys);

    List<CameraLookUsageRow> countPhotosByFrameKeys(@Param("keys") List<String> keys);

    boolean hasLike(@Param("checkinId") UUID checkinId, @Param("userId") UUID userId);

    int insertLike(@Param("checkinId") UUID checkinId, @Param("userId") UUID userId);

    int deleteLike(@Param("checkinId") UUID checkinId, @Param("userId") UUID userId);

    int countLikes(@Param("checkinId") UUID checkinId);

    List<CheckinLikeCount> findLikeCounts(@Param("checkinIds") List<UUID> checkinIds);

    List<UUID> findLikedCheckinIds(@Param("userId") UUID userId,
                                   @Param("checkinIds") List<UUID> checkinIds);

    // --- CHK-12: the promotion queue -------------------------------------------------

    List<CheckinCluster> findClusters(@Param("minUsers") int minUsers,
                                      @Param("minCheckins") int minCheckins,
                                      @Param("limit") int limit,
                                      @Param("offset") int offset);

    long countClusters(@Param("minUsers") int minUsers, @Param("minCheckins") int minCheckins);

    CheckinCluster findCluster(@Param("locationKey") String locationKey);

    int upsertClusterDecision(CheckinClusterDecision decision);

    CheckinClusterDecision findClusterDecision(@Param("locationKey") String locationKey);

    int deleteClusterDecision(@Param("locationKey") String locationKey);

    // --- PAS-02: the projection into passport events ---------------------------------

    /** Check-ins that have not produced a passport event yet, oldest first. */
    List<UserCheckin> findWithoutPassportEvent(@Param("limit") int limit);

    /** Distinct provinces this user has a verified or unverified presence in. */
    List<String> findVisitedProvinceCodes(@Param("userId") UUID userId);

    // --- admin console ----------------------------------------------------------------

    List<UserCheckin> findAllForAdmin(@Param("search") String search,
                                      @Param("userId") UUID userId,
                                      @Param("hidden") Boolean hidden,
                                      @Param("needsPlace") boolean needsPlace,
                                      @Param("limit") int limit,
                                      @Param("offset") int offset);

    long countAllForAdmin(@Param("search") String search,
                          @Param("userId") UUID userId,
                          @Param("hidden") Boolean hidden,
                          @Param("needsPlace") boolean needsPlace);

    /**
     * Moves a check-in onto a catalogue place. The author's own name for the spot is left
     * alone: the place card is rendered from the place, and overwriting their words would
     * rewrite their memory rather than correct the catalogue link.
     */
    int assignPlace(@Param("id") UUID id,
                    @Param("placeId") UUID placeId,
                    @Param("locationKey") String locationKey,
                    @Param("provinceCode") String provinceCode);

    /** Takes a check-in with no place out of the queue for one: it names no real place. */
    int dismissPlace(@Param("id") UUID id, @Param("adminId") UUID adminId);

    int insertLocationHistory(UserCheckinLocationHistory history);

    List<UserCheckinLocationHistory> findLocationHistory(@Param("checkinId") UUID checkinId);

    /** Which of these check-ins an operator has already moved, for the list badge. */
    List<UUID> findReassignedCheckinIds(@Param("checkinIds") List<UUID> checkinIds);

    /** Feed search index: the next {@code limit} findable check-ins after {@code afterId}, by id. */
    List<com.ds.goroute.entity.SocialSearchIndexRow> selectSearchIndexPage(@Param("afterId") UUID afterId,
                                                                          @Param("limit") int limit);

    /** Feed search index: check-ins changed after the cursor, findable or not, oldest change first. */
    List<com.ds.goroute.entity.SocialSearchIndexRow> selectSearchIndexChanges(
            @Param("afterUpdatedAt") java.time.LocalDateTime afterUpdatedAt,
            @Param("afterId") UUID afterId,
            @Param("limit") int limit);

    java.time.LocalDateTime selectSearchIndexMaxUpdatedAt();

    /** Up to {@code limit} reviews with no check-in become check-ins; returns each new check-in's place. */
    List<UUID> convertLegacyReviews(@Param("limit") int limit);
}
