package com.ds.goroute.repository;

import com.ds.goroute.dto.FeedCursor;
import com.ds.goroute.dto.FeedGeoFilter;
import com.ds.goroute.dto.FeedPlaceKind;
import com.ds.goroute.entity.CheckinCluster;
import com.ds.goroute.entity.CheckinClusterDecision;
import com.ds.goroute.entity.UserCheckin;
import com.ds.goroute.entity.UserCheckinLocationHistory;
import com.ds.goroute.entity.CameraLookUsageRow;
import com.ds.goroute.entity.UserCheckinPhoto;
import com.ds.goroute.entity.CheckinLikeCount;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence for check-ins, their photos and the promotion queue (epic 06). */
public interface UserCheckinRepository {

    int insert(UserCheckin checkin);

    int update(UserCheckin checkin);

    Optional<UserCheckin> findById(UUID id);

    List<UserCheckin> findByIds(java.util.Collection<UUID> ids);

    /**
     * The author's own check-in for a given activity, place or trip, newest first.
     *
     * <p>At least one filter must be given by the caller; with none it would answer
     * "your last check-in anywhere", which is never the question being asked.
     */
    Optional<UserCheckin> findMine(UUID userId, UUID activityId, UUID placeId, UUID tripId);

    Optional<UserCheckin> findByIdempotencyKey(UUID userId, String idempotencyKey);

    /**
     * {@code geo} limits the feed to an area; null means everywhere. {@code after} resumes
     * after a post's sort key (keyset paging); null pages by {@code offset}.
     */
    List<UserCheckin> findFeed(UUID excludeUserId, FeedGeoFilter geo, FeedPlaceKind kind, FeedCursor after,
                               int limit, int offset);

    /**
     * Public check-ins by the people {@code viewerId} follows, newest first, without
     * deleted authors, taken-down posts or blocks in either direction.
     */
    List<UserCheckin> findFollowingFeed(UUID viewerId, Double focusLat, Double focusLng, FeedPlaceKind kind,
                                        int limit, int offset);

    List<UserCheckin> findByUser(UUID userId, boolean includePrivate, int limit, int offset);

    /** {@code byPosted}: newest posted first instead of newest visit first. */
    List<UserCheckin> findByUser(UUID userId, boolean includePrivate, boolean byPosted, int limit, int offset);

    /** How many rows {@link #findByUser} pages through for the same arguments. */
    long countByUser(UUID userId, boolean includePrivate);

    /** The public check-ins {@code userId} is tagged on as a companion, newest posted first. */
    List<UserCheckin> findTaggedForUser(UUID userId, UUID viewerId, int limit, int offset);

    List<UserCheckin> findByPlace(UUID placeId, int limit, int offset);

    /**
     * Public check-ins written during one trip, oldest first.
     *
     * <p>Feeds the shared-trip page, which is readable without signing in, so the
     * visibility filter is in the query rather than left to the caller.
     */
    List<UserCheckin> findByTrip(UUID tripId, int limit);

    /**
     * The author's own check-ins for a trip story, every visibility, oldest first: recorded on the
     * trip, or (when {@code from}/{@code to} are given) made in that window without a trip.
     */
    List<UserCheckin> findMineForTrip(UUID userId, UUID tripId, LocalDateTime from, LocalDateTime to, int limit);

    /** Public, live check-ins made at a local event, newest visit first. */
    List<UserCheckin> findByLocalEvent(UUID eventId, int limit, int offset);

    long countByLocalEvent(UUID eventId);

    /** Of {@code eventIds}, the events this person has a live check-in at. */
    java.util.Set<UUID> findCheckedInLocalEventIds(UUID userId, java.util.Collection<UUID> eventIds);

    long countByUserAndPlace(UUID userId, UUID placeId);

    List<UserCheckin> findLatestRatedPerUserForPlace(UUID placeId);

    List<UserCheckin> findByLocationKey(String locationKey, int limit, int offset);

    long countByUserAndLocationKey(UUID userId, String locationKey);

    List<UserCheckin> findLatestRatedPerUserForLocationKey(String locationKey);

    /** Check-ins of one cluster now pointing at a place, for recomputing their verification. */
    List<UserCheckin> findByLocationKeyAndPlace(String locationKey, UUID placeId);

    int markRemoved(UUID id, UUID userId);

    /** Soft-deleted check-ins that still own photo rows, bounded for background cleanup. */
    List<UUID> findRemovedCheckinIdsWithPhotos(int limit);

    int attachPlaceToCluster(String locationKey, UUID placeId);

    int attachReview(UUID id, UUID reviewId);

    /**
     * Clears the link from every check-in that pointed at a review which no longer exists,
     * so a deleted review cannot leave rows claiming to carry one.
     */
    int detachReview(UUID reviewId);

    int recordReward(UUID id, int rewardPoints, String rewardReason);

    int sumRewardPointsSince(UUID userId, LocalDateTime since);

    int insertPhoto(UserCheckinPhoto photo);

    List<UserCheckinPhoto> findPhotos(UUID checkinId);

    List<UserCheckinPhoto> findPhotosForCheckins(List<UUID> checkinIds);

    int deletePhotos(UUID checkinId);

    /** Live check-in photos per filter key (camera looks, V293); keys with none are absent. */
    List<CameraLookUsageRow> countPhotosByFilterKeys(List<String> filterKeys);

    /** Live check-in photos per frame key (camera looks, V293); keys with none are absent. */
    List<CameraLookUsageRow> countPhotosByFrameKeys(List<String> frameKeys);

    boolean hasLike(UUID checkinId, UUID userId);

    int insertLike(UUID checkinId, UUID userId);

    int deleteLike(UUID checkinId, UUID userId);

    int countLikes(UUID checkinId);

    List<CheckinLikeCount> findLikeCounts(List<UUID> checkinIds);

    List<UUID> findLikedCheckinIds(UUID userId, List<UUID> checkinIds);

    List<CheckinCluster> findClusters(int minUsers, int minCheckins, int limit, int offset);

    long countClusters(int minUsers, int minCheckins);

    Optional<CheckinCluster> findCluster(String locationKey);

    int upsertClusterDecision(CheckinClusterDecision decision);

    Optional<CheckinClusterDecision> findClusterDecision(String locationKey);

    int deleteClusterDecision(String locationKey);

    List<UserCheckin> findWithoutPassportEvent(int limit);

    List<String> findVisitedProvinceCodes(UUID userId);

    // --- admin console ----------------------------------------------------------------

    /**
     * Every live check-in, newest first, for the admin console's own listing.
     *
     * @param hidden null for both, true for only the ones a takedown currently hides
     */
    List<UserCheckin> findAllForAdmin(String search, UUID userId, Boolean hidden, boolean needsPlace,
                                      int limit, int offset);

    long countAllForAdmin(String search, UUID userId, Boolean hidden, boolean needsPlace);

    /** Moves a check-in onto a catalogue place, keeping the author's own wording. */
    int assignPlace(UUID id, UUID placeId, String locationKey, String provinceCode);

    int dismissPlace(UUID id, UUID adminId);

    int insertLocationHistory(UserCheckinLocationHistory history);

    List<UserCheckinLocationHistory> findLocationHistory(UUID checkinId);

    List<UUID> findReassignedCheckinIds(List<UUID> checkinIds);

    /** Rewrites only the verification verdict, distance and ward of an existing row. */
    int updateVerification(UserCheckin checkin);

    List<com.ds.goroute.dto.response.VisitedWardResponse> findVisitedWards(UUID userId, boolean includePrivate);

    // --- Feed search index -----------------------------------------------------------

    /** The next {@code limit} check-ins anyone may find, after {@code afterId} (null: from the start). */
    List<com.ds.goroute.entity.SocialSearchIndexRow> findSearchIndexPage(UUID afterId, int limit);

    /** Check-ins changed after ({@code afterUpdatedAt}, {@code afterId}), each saying whether it is still findable. */
    List<com.ds.goroute.entity.SocialSearchIndexRow> findSearchIndexChanges(
            LocalDateTime afterUpdatedAt, UUID afterId, int limit);

    Optional<LocalDateTime> findSearchIndexMaxUpdatedAt();

    // --- legacy reviews --------------------------------------------------------------

    /**
     * Turns up to {@code limit} reviews that no check-in carries into check-ins with the
     * review's photos, oldest first. Returns the place of each check-in created.
     */
    List<UUID> convertLegacyReviews(int limit);
}
