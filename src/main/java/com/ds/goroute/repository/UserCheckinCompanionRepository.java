package com.ds.goroute.repository;

import com.ds.goroute.entity.UserCheckinCompanion;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Persistence for the people tagged on check-ins (user_checkin_companions, V315). */
public interface UserCheckinCompanionRepository {

    /** Adds the rows; a person already tagged is left as they are. Empty adds nothing. */
    void insertAll(List<UserCheckinCompanion> companions);

    /** Takes these people off one check-in. Empty removes nothing. */
    int deleteUsers(UUID checkinId, Collection<UUID> userIds);

    /** The companions of a page of check-ins; empty ids yield an empty list. */
    List<UserCheckinCompanion> findByCheckinIds(Collection<UUID> checkinIds);

    /**
     * People {@code userId} follows or is followed by, mutual first, without deleted accounts or
     * blocks either way. {@code likeQuery} is already escaped for LIKE; null takes everyone.
     * A read of user_follows/users bound to this feature's picker.
     */
    List<com.ds.goroute.dto.response.CheckinCompanionResponse> findFollowCandidates(
            UUID userId, String likeQuery, int limit);
}
