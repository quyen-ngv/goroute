package com.ds.goroute.service.notification;

import com.ds.goroute.dto.response.NotificationPreferenceResponse;
import com.ds.goroute.repository.NotificationPushMuteRepository;
import com.ds.goroute.type.NotificationGroup;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Which kinds of push a person receives (E04-S06.6); every kind is on until they turn it off. */
@Service
@RequiredArgsConstructor
public class NotificationPreferenceService {

    private final NotificationPushMuteRepository repository;

    @Transactional(readOnly = true)
    public List<NotificationPreferenceResponse> getPreferences(UUID userId) {
        Set<NotificationGroup> muted = repository.findGroups(userId);
        return Arrays.stream(NotificationGroup.values())
                .map(group -> new NotificationPreferenceResponse(group, !muted.contains(group)))
                .toList();
    }

    @Transactional
    public List<NotificationPreferenceResponse> setPushEnabled(UUID userId, NotificationGroup group,
                                                               boolean pushEnabled) {
        if (pushEnabled) {
            repository.unmute(userId, group);
        } else {
            repository.mute(userId, group);
        }
        return getPreferences(userId);
    }
}
