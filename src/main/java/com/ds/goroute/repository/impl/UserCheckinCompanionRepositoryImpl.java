package com.ds.goroute.repository.impl;

import com.ds.goroute.entity.UserCheckinCompanion;
import com.ds.goroute.mapper.UserCheckinCompanionMapper;
import com.ds.goroute.repository.UserCheckinCompanionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class UserCheckinCompanionRepositoryImpl implements UserCheckinCompanionRepository {

    private final UserCheckinCompanionMapper mapper;

    @Override
    public void insertAll(List<UserCheckinCompanion> companions) {
        if (!companions.isEmpty()) {
            mapper.insertAll(companions);
        }
    }

    @Override
    public int deleteUsers(UUID checkinId, Collection<UUID> userIds) {
        return userIds.isEmpty() ? 0 : mapper.deleteUsers(checkinId, userIds);
    }

    @Override
    public List<UserCheckinCompanion> findByCheckinIds(Collection<UUID> checkinIds) {
        return checkinIds.isEmpty() ? List.of() : mapper.selectByCheckinIds(checkinIds);
    }

    @Override
    public List<com.ds.goroute.dto.response.CheckinCompanionResponse> findFollowCandidates(
            UUID userId, String likeQuery, int limit) {
        return mapper.selectFollowCandidates(userId, likeQuery, limit);
    }
}
