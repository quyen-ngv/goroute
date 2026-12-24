package com.ds.goroute.repository;

import com.ds.goroute.dto.FeedPlaceKind;
import com.ds.goroute.dto.FeedTripRules;
import com.ds.goroute.dto.PublicTripSearchCriteria;
import com.ds.goroute.entity.AdminTripRow;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripRankRow;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TripRepository {
    void insert(Trip trip);
    
    Optional<Trip> findById(UUID id);
    
    List<Trip> findByOwnerId(UUID ownerId);
    
    List<Trip> findByUserId(UUID userId);
    
    void updateById(Trip trip);
    
    void deleteById(UUID id);
    
    Optional<Trip> findByShareCode(String shareCode);
    
    /**
     * Ranked public trips (id and owner) for one slice of a search, without deleted or
     * taken-down trips and, when {@code excludeUserId} is set, without the trips that user
     * owns or is an accepted member of. With {@code viewerId} it also drops trips hidden
     * from that viewer: blocks either way and their feed_feedback hides. The shared ranking
     * cache passes null for both.
     */
    List<TripRankRow> searchPublicTripRanking(PublicTripSearchCriteria criteria,
                                              UUID excludeUserId,
                                              UUID viewerId,
                                              int limit,
                                              int offset);

    /** The trips among {@code ids} that are still public, live and not taken down. */
    default List<Trip> findPublicByIds(List<UUID> ids) {
        return findPublicByIds(ids, null, null);
    }

    /**
     * {@link #findPublicByIds(List)} for a list shown to {@code viewerId}: with {@code rules}
     * (the listing rule) other people's trips with too few activities are left out too; the
     * viewer's own and joined trips always pass.
     */
    List<Trip> findPublicByIds(List<UUID> ids, FeedTripRules rules, UUID viewerId);

    /**
     * Live PUBLIC and SHARED trips for the admin console, most recently shared first.
     * {@code visibility} narrows to one of the two, {@code hidden} to taken-down or not.
     */
    List<AdminTripRow> findAdminSharedTrips(String search, UUID ownerId, String visibility, Boolean hidden,
                                            int limit, int offset);

    long countAdminSharedTrips(String search, UUID ownerId, String visibility, Boolean hidden);

    /** Recounts {@code trips.activity_count} (V216) for one trip. */
    void refreshActivityCount(UUID tripId);

    /** Stamps followers_notified_at once; true only for the call that stamped it on a public trip. */
    boolean claimFollowersNotification(UUID tripId);

    /** Recounts {@code trips.memory_count} (V216) for one trip. */
    void refreshMemoryCount(UUID tripId);

    /** Repairs both V216 counters for every trip that drifted; returns the rows fixed. */
    int reconcileContentCounts();

    /**
     * Public trips owned by the people {@code viewerId} follows, most recently shared first,
     * without deleted owners, taken-down trips or blocks in either direction. {@code rules}
     * (the Feed's Friends tab) also drops trips not started yet or with too few activities.
     */
    List<Trip> findFollowingTrips(UUID viewerId, Double focusLat, Double focusLng, FeedPlaceKind kind,
                                  FeedTripRules rules, int limit, int offset);

    /**
     * Ids of the public trips that have the catalogue place {@code placeId} in their
     * itinerary, most recently shared first.
     */
    List<UUID> findPublicTripIdsByPlace(UUID placeId, FeedTripRules rules, int limit, int offset);

    void incrementViewCount(UUID id);
    
    void incrementCopyCount(UUID id);

    void updateVoteCounts(Trip trip);

    Optional<Trip> findMostRecentByUserId(UUID userId);

    /** Someone's public trips as other people see them; {@code rules} is the listing rule, may be null. */
    List<Trip> findPublicTripsByOwnerId(UUID ownerId, FeedTripRules rules);

    int countPublicTripsByOwnerId(UUID ownerId, FeedTripRules rules);

    int countTripsByOwnerId(UUID ownerId);

    int sumCopyCountByOwnerId(UUID ownerId);

    int sumHelpfulVotesByOwnerId(UUID ownerId);

    List<Trip> findNotificationCandidates(LocalDate fromDate, LocalDate toDate);

    // --- Feed search index -----------------------------------------------------------

    /** The next {@code limit} trips anyone may find, after {@code afterId} (null: from the start). */
    List<com.ds.goroute.entity.SocialSearchIndexRow> findSearchIndexPage(UUID afterId, int limit);

    /** Trips changed after ({@code afterUpdatedAt}, {@code afterId}), each saying whether it is still findable. */
    List<com.ds.goroute.entity.SocialSearchIndexRow> findSearchIndexChanges(
            java.time.LocalDateTime afterUpdatedAt, UUID afterId, int limit);

    Optional<java.time.LocalDateTime> findSearchIndexMaxUpdatedAt();

    /** Whether the trip's ledger shows simplified debts (V268, default true). */
    boolean findSimplifyDebts(UUID tripId);

    void updateSimplifyDebts(UUID tripId, boolean simplifyDebts);

    /** Sets the owner; a PUBLIC trip becomes PRIVATE, since the new owner did not publish it. */
    void changeOwner(UUID tripId, UUID ownerId);
}
