package com.ds.goroute.repository.impl;

import com.ds.goroute.mapper.NotificationPushMuteMapper;
import com.ds.goroute.repository.NotificationPushMuteRepository;
import com.ds.goroute.type.NotificationGroup;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class NotificationPushMuteRepositoryImpl implements NotificationPushMuteRepository {

    private final NotificationPushMuteMapper mapper;

    @Override
    public Set<NotificationGroup> findGroups(UUID userId) {
        return new HashSet<>(mapper.selectGroupsByUserId(userId));
    }

    @Override
    public Set<UUID> findMutedUserIds(NotificationGroup group, Collection<UUID> userIds) {
        if (userIds.isEmpty()) return Set.of();
        return new HashSet<>(mapper.selectMutedUserIds(group, userIds));
    }

    @Override
    public void mute(UUID userId, NotificationGroup group) {
        mapper.insert(userId, group);
    }

    @Override
    public void unmute(UUID userId, NotificationGroup group) {
        mapper.delete(userId, group);
    }
}
