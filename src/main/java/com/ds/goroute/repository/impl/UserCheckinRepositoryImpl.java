package com.ds.goroute.repository.impl;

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
import com.ds.goroute.event.PlaceUsageChangedEvent;
import com.ds.goroute.mapper.UserCheckinMapper;
import com.ds.goroute.repository.UserCheckinRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class UserCheckinRepositoryImpl implements UserCheckinRepository {

    private final UserCheckinMapper mapper;
    private final ApplicationEventPublisher events;

    @Override
    public int insert(UserCheckin checkin) {
        return mapper.insert(checkin);
    }

    @Override
    public int update(UserCheckin checkin) {
        return mapper.update(checkin);
    }

    @Override
    public Optional<UserCheckin> findById(UUID id) {
        return Optional.ofNullable(mapper.findById(id));
    }

    @Override
    public List<UserCheckin> findByIds(java.util.Collection<UUID> ids) {
        return ids.isEmpty() ? List.of() : mapper.findByIds(ids);
    }

    @Override
    public Optional<UserCheckin> findMine(UUID userId, UUID activityId, UUID placeId, UUID tripId) {
        return Optional.ofNullable(mapper.findMine(userId, activityId, placeId, tripId));
    }

    @Override
    public Optional<UserCheckin> findByIdempotencyKey(UUID userId, String idempotencyKey) {
        return Optional.ofNullable(mapper.findByIdempotencyKey(userId, idempotencyKey));
    }

    @Override
    public List<UserCheckin> findFeed(UUID excludeUserId, FeedGeoFilter geo, FeedPlaceKind kind,
                                      FeedCursor after, int limit, int offset) {
        return mapper.findFeed(excludeUserId,
                geo == null ? null : geo.latitude(),
                geo == null ? null : geo.longitude(),
                geo == null ? null : geo.radiusKm(),
                kind,
                after == null ? null : after.hasPhoto(),
                after == null ? null : after.createdAt(),
                after == null ? null : after.id(),
                limit, after == null ? offset : 0);
    }

    @Override
    public List<UserCheckin> findFollowingFeed(UUID viewerId, Double focusLat, Double focusLng,
                                               FeedPlaceKind kind, int limit, int offset) {
        return mapper.findFollowingFeed(viewerId, focusLat, focusLng, kind, limit, offset);
    }

    @Override
    public List<UserCheckin> findByUser(UUID userId, boolean includePrivate, int limit, int offset) {
        return mapper.findByUser(userId, includePrivate, false, limit, offset);
    }

    @Override
    public List<UserCheckin> findByUser(UUID userId, boolean includePrivate, boolean byPosted, int limit, int offset) {
        return mapper.findByUser(userId, includePrivate, byPosted, limit, offset);
    }

    @Override
    public long countByUser(UUID userId, boolean includePrivate) {
        return mapper.countByUser(userId, includePrivate);
    }

    @Override
    public List<UserCheckin> findTaggedForUser(UUID userId, UUID viewerId, int limit, int offset) {
        return mapper.findTaggedForUser(userId, viewerId, limit, offset);
    }

    @Override
    public List<UserCheckin> findByPlace(UUID placeId, int limit, int offset) {
        return mapper.findByPlace(placeId, limit, offset);
    }

    @Override
    public List<UserCheckin> findByTrip(UUID tripId, int limit) {
        return mapper.findByTrip(tripId, limit);
    }

    @Override
    public List<UserCheckin> findMineForTrip(UUID userId, UUID tripId, LocalDateTime from, LocalDateTime to,
                                             int limit) {
        return mapper.findMineForTrip(userId, tripId, from, to, limit);
    }

    @Override
    public List<UserCheckin> findByLocalEvent(UUID eventId, int limit, int offset) {
        return mapper.findByLocalEvent(eventId, limit, offset);
    }

    @Override
    public long countByLocalEvent(UUID eventId) {
        return mapper.countByLocalEvent(eventId);
    }

    @Override
    public java.util.Set<UUID> findCheckedInLocalEventIds(UUID userId, java.util.Collection<UUID> eventIds) {
        if (userId == null || eventIds == null || eventIds.isEmpty()) {
            return java.util.Set.of();
        }
        return new java.util.HashSet<>(mapper.findCheckedInLocalEventIds(userId, eventIds));
    }

    @Override
    public long countByUserAndPlace(UUID userId, UUID placeId) {
        return mapper.countByUserAndPlace(userId, placeId);
    }

    @Override
    public List<UserCheckin> findLatestRatedPerUserForPlace(UUID placeId) {
        return mapper.findLatestRatedPerUserForPlace(placeId);
    }

    @Override
    public List<UserCheckin> findByLocationKey(String locationKey, int limit, int offset) {
        return mapper.findByLocationKey(locationKey, limit, offset);
    }

    @Override
    public long countByUserAndLocationKey(UUID userId, String locationKey) {
        return mapper.countByUserAndLocationKey(userId, locationKey);
    }

    @Override
    public List<UserCheckin> findByLocationKeyAndPlace(String locationKey, UUID placeId) {
        return mapper.findByLocationKeyAndPlace(locationKey, placeId);
    }

    @Override
    public List<UserCheckin> findLatestRatedPerUserForLocationKey(String locationKey) {
        return mapper.findLatestRatedPerUserForLocationKey(locationKey);
    }

    @Override
    public int markRemoved(UUID id, UUID userId) {
        return mapper.markRemoved(id, userId);
    }

    @Override
    public List<UUID> findRemovedCheckinIdsWithPhotos(int limit) {
        return mapper.findRemovedCheckinIdsWithPhotos(limit);
    }

    @Override
    public int attachPlaceToCluster(String locationKey, UUID placeId) {
        int attached = mapper.attachPlaceToCluster(locationKey, placeId);
        if (attached > 0) {
            publishPlaceUsageChange(Set.of(placeId.toString()));
        }
        return attached;
    }

    @Override
    public int attachReview(UUID id, UUID reviewId) {
        return mapper.attachReview(id, reviewId);
    }

    @Override
    public int detachReview(UUID reviewId) {
        return mapper.detachReview(reviewId);
    }

    @Override
    public int recordReward(UUID id, int rewardPoints, String rewardReason) {
        return mapper.recordReward(id, rewardPoints, rewardReason);
    }

    @Override
    public int sumRewardPointsSince(UUID userId, LocalDateTime since) {
        Integer total = mapper.sumRewardPointsSince(userId, since);
        return total == null ? 0 : total;
    }

    @Override
    public int insertPhoto(UserCheckinPhoto photo) {
        return mapper.insertPhoto(photo);
    }

    @Override
    public List<UserCheckinPhoto> findPhotos(UUID checkinId) {
        return mapper.findPhotos(checkinId);
    }

    @Override
    public List<UserCheckinPhoto> findPhotosForCheckins(List<UUID> checkinIds) {
        return checkinIds.isEmpty() ? List.of() : mapper.findPhotosForCheckins(checkinIds);
    }

    @Override
    public int deletePhotos(UUID checkinId) {
        return mapper.deletePhotos(checkinId);
    }

    @Override
    public List<CameraLookUsageRow> countPhotosByFilterKeys(List<String> filterKeys) {
        return filterKeys.isEmpty() ? List.of() : mapper.countPhotosByFilterKeys(filterKeys);
    }

    @Override
    public List<CameraLookUsageRow> countPhotosByFrameKeys(List<String> frameKeys) {
        return frameKeys.isEmpty() ? List.of() : mapper.countPhotosByFrameKeys(frameKeys);
    }

    @Override
    public boolean hasLike(UUID checkinId, UUID userId) {
        return mapper.hasLike(checkinId, userId);
    }

    @Override
    public int insertLike(UUID checkinId, UUID userId) {
        return mapper.insertLike(checkinId, userId);
    }

    @Override
    public int deleteLike(UUID checkinId, UUID userId) {
        return mapper.deleteLike(checkinId, userId);
    }

    @Override
    public int countLikes(UUID checkinId) {
        return mapper.countLikes(checkinId);
    }

    @Override
    public List<CheckinLikeCount> findLikeCounts(List<UUID> checkinIds) {
        return checkinIds == null || checkinIds.isEmpty() ? List.of() : mapper.findLikeCounts(checkinIds);
    }

    @Override
    public List<UUID> findLikedCheckinIds(UUID userId, List<UUID> checkinIds) {
        return userId == null || checkinIds == null || checkinIds.isEmpty()
                ? List.of() : mapper.findLikedCheckinIds(userId, checkinIds);
    }

    @Override
    public List<CheckinCluster> findClusters(int minUsers, int minCheckins, int limit, int offset) {
        return mapper.findClusters(minUsers, minCheckins, limit, offset);
    }

    @Override
    public long countClusters(int minUsers, int minCheckins) {
        return mapper.countClusters(minUsers, minCheckins);
    }

    @Override
    public Optional<CheckinCluster> findCluster(String locationKey) {
        return Optional.ofNullable(mapper.findCluster(locationKey));
    }

    @Override
    public int upsertClusterDecision(CheckinClusterDecision decision) {
        return mapper.upsertClusterDecision(decision);
    }

    @Override
    public Optional<CheckinClusterDecision> findClusterDecision(String locationKey) {
        return Optional.ofNullable(mapper.findClusterDecision(locationKey));
    }

    @Override
    public int deleteClusterDecision(String locationKey) {
        return mapper.deleteClusterDecision(locationKey);
    }

    @Override
    public List<UserCheckin> findWithoutPassportEvent(int limit) {
        return mapper.findWithoutPassportEvent(limit);
    }

    @Override
    public List<String> findVisitedProvinceCodes(UUID userId) {
        return mapper.findVisitedProvinceCodes(userId);
    }

    @Override
    public List<UserCheckin> findAllForAdmin(String search, UUID userId, Boolean hidden, boolean needsPlace,
                                             int limit, int offset) {
        return mapper.findAllForAdmin(search, userId, hidden, needsPlace, limit, offset);
    }

    @Override
    public long countAllForAdmin(String search, UUID userId, Boolean hidden, boolean needsPlace) {
        return mapper.countAllForAdmin(search, userId, hidden, needsPlace);
    }

    @Override
    public int dismissPlace(UUID id, UUID adminId) {
        return mapper.dismissPlace(id, adminId);
    }

    @Override
    public int assignPlace(UUID id, UUID placeId, String locationKey, String provinceCode) {
        UserCheckin before = mapper.findById(id);
        int assigned = mapper.assignPlace(id, placeId, locationKey, provinceCode);
        if (assigned > 0) {
            Set<String> places = new HashSet<>();
            places.add(placeId.toString());
            if (before != null && before.getPlaceId() != null) {
                places.add(before.getPlaceId().toString());
            }
            publishPlaceUsageChange(places);
        }
        return assigned;
    }

    /** A check-in moved to a place changes the place's usage counts (V225). */
    private void publishPlaceUsageChange(Set<String> places) {
        events.publishEvent(new PlaceUsageChangedEvent(places));
    }

    @Override
    public int insertLocationHistory(UserCheckinLocationHistory history) {
        return mapper.insertLocationHistory(history);
    }

    @Override
    public List<UserCheckinLocationHistory> findLocationHistory(UUID checkinId) {
        return mapper.findLocationHistory(checkinId);
    }

    @Override
    public List<UUID> findReassignedCheckinIds(List<UUID> checkinIds) {
        return checkinIds == null || checkinIds.isEmpty() ? List.of() : mapper.findReassignedCheckinIds(checkinIds);
    }

    @Override
    public int updateVerification(UserCheckin checkin) {
        return mapper.updateVerification(checkin);
    }

    @Override
    public List<com.ds.goroute.dto.response.VisitedWardResponse> findVisitedWards(UUID userId, boolean includePrivate) {
        return mapper.findVisitedWards(userId, includePrivate);
    }

    @Override
    public List<com.ds.goroute.entity.SocialSearchIndexRow> findSearchIndexPage(UUID afterId, int limit) {
        return mapper.selectSearchIndexPage(afterId, limit);
    }

    @Override
    public List<com.ds.goroute.entity.SocialSearchIndexRow> findSearchIndexChanges(
            LocalDateTime afterUpdatedAt, UUID afterId, int limit) {
        return mapper.selectSearchIndexChanges(afterUpdatedAt, afterId, limit);
    }

    @Override
    public Optional<LocalDateTime> findSearchIndexMaxUpdatedAt() {
        return Optional.ofNullable(mapper.selectSearchIndexMaxUpdatedAt());
    }

    @Override
    public List<UUID> convertLegacyReviews(int limit) {
        return mapper.convertLegacyReviews(limit);
    }
}
