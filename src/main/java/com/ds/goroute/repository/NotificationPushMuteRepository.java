package com.ds.goroute.repository;

import com.ds.goroute.type.NotificationGroup;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** {@code notification_push_mutes} (V321): the kinds of push a person turned off. */
public interface NotificationPushMuteRepository {

    Set<NotificationGroup> findGroups(UUID userId);

    /** Which of the people muted the group. */
    Set<UUID> findMutedUserIds(NotificationGroup group, Collection<UUID> userIds);

    void mute(UUID userId, NotificationGroup group);

    void unmute(UUID userId, NotificationGroup group);
}
