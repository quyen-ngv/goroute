package com.ds.goroute.service.impl;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.response.NotificationResponse;
import com.ds.goroute.dto.response.UserResponse;
import com.ds.goroute.entity.Notification;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.NotificationRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.NotificationService;
import com.ds.goroute.service.external.FirebaseService;
import com.ds.goroute.service.notification.NotificationChangePublisher;
import com.ds.goroute.service.notification.NotificationDataKeys;
import com.ds.goroute.service.notification.NotificationPayloadFactory;
import com.ds.goroute.service.notification.event.TripEvent;
import com.ds.goroute.type.NotificationType;
import com.ds.goroute.utils.JsonUtils;
import com.google.gson.Gson;
import jakarta.annotation.Resource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
// import org.springframework.cache.annotation.CacheEvict;
// import org.springframework.cache.annotation.Cacheable;
// import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
// import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final FirebaseService firebaseService;
    private final NotificationPayloadFactory payloadFactory;
    private final com.ds.goroute.mapper.UserDeviceMapper userDeviceMapper;
    // private final RedisTemplate<String, Object> redisTemplate;
    private final Gson gson;
    private final NotificationChangePublisher changePublisher;

    @Resource(name = "notificationExecutor")
    private Executor notificationExecutor;

    @Override
    @Transactional
    // @CacheEvict(value = "notifications", key = "#userId + '_unread'")
    public void createNotification(UUID userId, UUID tripId, NotificationType type,
                                   String title, String body, Map<String, Object> data, UUID actorId) {
        createNotificationInternal(userId, tripId, type, title, body, data, actorId);
    }

    @Override
    @Transactional
    public void createNotification(UUID userId, TripEvent event) {
        Map<String, Object> data = payloadFactory.build(event);
        createNotificationInternal(userId, event.getTripId(), event.getType(), null, null, data, event.getActorId());
    }

    private void createNotificationInternal(UUID userId, UUID tripId, NotificationType type,
                                            String title, String body, Map<String, Object> data, UUID actorId) {
        pushAfterCommit(userId, type,
                persistNotification(userId, tripId, type, title, body, data, actorId));
    }

    /**
     * Writes the row and waits for the push, reporting whether a device accepted it.
     *
     * <p>Only the admin broadcast endpoints use this: they answer the caller with a
     * per-recipient delivery breakdown, so that answer has to be the real one.
     */
    private boolean createNotificationAndPush(UUID userId, UUID tripId, NotificationType type,
                                              String title, String body, Map<String, Object> data, UUID actorId) {
        Map<String, Object> payload =
                persistNotification(userId, tripId, type, title, body, data, actorId);
        try {
            return sendPushNotification(userId, type, payload);
        } catch (Exception e) {
            log.error("Failed to send push notification: {}", e.getMessage(), e);
            return false;
        }
    }

    /** Writes the notification row and returns the push payload built alongside it. */
    private Map<String, Object> persistNotification(UUID userId, UUID tripId, NotificationType type,
                                                    String title, String body, Map<String, Object> data, UUID actorId) {
        Map<String, Object> payload = rowData(data, type, tripId);

        Notification notification = Notification.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .tripId(tripId)
                .type(type)
                .title(title)
                .body(body)
                .data(gson.toJson(payload))
                .actorId(actorId)
                .isRead(false)
                .createdAt(LocalDateTime.now())
                .build();

        notificationRepository.insert(notification);
        log.info("Created notification: userId={}, type={}", userId, type);
        changePublisher.rowChanged(userId, notification.getId(), type);
        // Only the push carries the row id: the row knows its own id already.
        payload.put(NotificationDataKeys.NOTIFICATION_ID, notification.getId().toString());
        return payload;
    }

    /** What a row stores: the caller's data, never routing lists, plus type and trip. */
    private Map<String, Object> rowData(Map<String, Object> data, NotificationType type, UUID tripId) {
        Map<String, Object> payload = new java.util.HashMap<>();
        if (data != null) {
            payload.putAll(data);
        }
        NotificationDataKeys.ROUTING_ONLY.forEach(payload::remove);
        payload.remove(NotificationDataKeys.NOTIFICATION_ID);
        payload.putIfAbsent("type", type.name());
        if (tripId != null) {
            payload.putIfAbsent("tripId", tripId.toString());
        }
        return payload;
    }

    @Override
    @Transactional
    public void refreshCoalescedNotification(Notification notification, Map<String, Object> data, boolean isPushed) {
        Map<String, Object> payload = rowData(data, notification.getType(), notification.getTripId());
        notification.setData(gson.toJson(payload));
        notificationRepository.updateSocialNotification(notification);
        changePublisher.rowChanged(notification.getUserId(), notification.getId(), notification.getType());
        if (isPushed) {
            payload.put(NotificationDataKeys.NOTIFICATION_ID, notification.getId().toString());
            pushAfterCommit(notification.getUserId(), notification.getType(), payload);
        }
    }

    @Override
    @Transactional
    public void markConversationNotificationsRead(UUID userId, UUID conversationId) {
        if (notificationRepository.markConversationNotificationsRead(userId, conversationId) > 0) {
            changePublisher.listChanged(userId);
            syncBadgeAfterCommit(userId);
        }
    }

    /**
     * Queues the FCM push for after this transaction commits, on the notification executor.
     *
     * <p>The notification row is still written in the caller's transaction, so nothing about
     * what the user ends up seeing changes. Only the push moves: it used to be a blocking HTTP
     * call per device made before commit, inside transactions that were holding real locks --
     * reserved booking inventory, an expiring hold, the AI-trip job row -- so every device
     * Firebase was slow to answer for extended the time those locks were held. After commit, no
     * lock is held, and on a rollback there is no notification row to push about either.
     *
     * <p>Outside a transaction (a caller that is not {@code @Transactional}) it is simply
     * handed to the executor straight away.
     */
    private void pushAfterCommit(UUID userId, NotificationType type, Map<String, Object> payload) {
        afterCommit(userId, () -> sendPushNotification(userId, type, payload));
    }

    /**
     * Puts the app icon count right once reading or removing notifications lowered it. A push
     * sets the count when it arrives, so without this the icon kept the old number after "read
     * all" until the next push.
     */
    private void syncBadgeAfterCommit(UUID userId) {
        afterCommit(userId, () -> {
            try {
                firebaseService.syncBadge(userId);
            } catch (RuntimeException e) {
                log.debug("Badge sync failed for user {}: {}", userId, e.getMessage());
            }
        });
    }

    private void afterCommit(UUID userId, Runnable push) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            notificationExecutor.execute(push);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                // An exception here propagates to the caller of the already-committed
                // transactional method and turns a successful booking into a 500. The executor
                // uses CallerRunsPolicy, so a full queue runs the push inline on this thread.
                try {
                    notificationExecutor.execute(push);
                } catch (Exception ex) {
                    log.error("Push notification could not be queued after commit for user {}", userId, ex);
                }
            }
        });
    }

    @Override
    public boolean sendPushNotification(UUID userId, NotificationType type, Map<String, Object> data) {
        try {
            return firebaseService.sendPushToUser(userId, type, data);
        } catch (Exception e) {
            log.error("Error sending push notification to user {}: {}", userId, e.getMessage(), e);
            return false;
        }
    }

    @Override
    public List<NotificationResponse> getNotifications(UUID userId, Integer page, Integer size, Boolean unreadOnly, UUID tripId) {
        log.info("Service getNotifications - userId: {}, tripId: {}, unreadOnly: {}", userId, tripId, unreadOnly);
        int safePage = Math.max(0, page == null ? 0 : page);
        int safeSize = Math.max(1, Math.min(size == null ? 20 : size, 100));
        List<Notification> notifications = notificationRepository.findPageByUserId(
                userId, tripId, Boolean.TRUE.equals(unreadOnly), safeSize, safePage * safeSize);
        log.info("Service getNotifications - found {} notifications from DB", notifications.size());

        return notifications.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    // @CacheEvict(value = "notifications", key = "#notificationId")
    public void markAsRead(UUID userId, UUID notificationId) {
        if (notificationRepository.markAsRead(notificationId, userId) != 1) {
            throw new BusinessException(ErrorConstant.NOT_FOUND, "Notification not found");
        }
        changePublisher.listChanged(userId);
        syncBadgeAfterCommit(userId);

        // Invalidate unread count cache
        // Notification notification = notificationRepository.findById(notificationId);
        // if (notification != null) {
        //     String cacheKey = "notifications:" + notification.getUserId() + "_unread";
        //     redisTemplate.delete(cacheKey);
        // }
    }

    @Override
    @Transactional
    // @CacheEvict(value = "notifications", key = "#userId + '_unread'")
    public void markAllAsRead(UUID userId, UUID tripId) {
        if (notificationRepository.markAllAsRead(userId, tripId) > 0) {
            changePublisher.listChanged(userId);
        }
        // Also when nothing was unread: the icon may still show a count a push left.
        syncBadgeAfterCommit(userId);
    }

    @Override
    @Transactional
    // @CacheEvict(value = "notifications", allEntries = true)
    public void deleteNotification(UUID userId, UUID notificationId) {
        if (notificationRepository.deleteByIdAndUserId(notificationId, userId) != 1) {
            throw new BusinessException(ErrorConstant.NOT_FOUND, "Notification not found");
        }
        changePublisher.listChanged(userId);
        syncBadgeAfterCommit(userId);
    }

    @Override
    // @Cacheable(value = "notifications", key = "#userId + '_unread'")
    public Integer getUnreadCount(UUID userId) {
        return notificationRepository.countUnread(userId);
    }

    @Override
    public com.ds.goroute.dto.response.AdminPushNotificationResponse sendAdminPushNotification(
            List<String> emails,
            String title,
            String body,
            String deepLink,
            Map<String, Object> data,
            String imageUrl,
            String priority) {

        List<String> notFoundEmails = new java.util.ArrayList<>();
        List<String> noDeviceEmails = new java.util.ArrayList<>();
        List<String> failedEmails = new java.util.ArrayList<>();
        int successCount = 0;

        for (String email : emails) {
            try {
                // Find user by email
                var userOpt = userRepository.findByEmail(email);
                if (userOpt.isEmpty()) {
                    notFoundEmails.add(email);
                    continue;
                }

                UUID userId = userOpt.get().getId();

                // Check if user has active devices
                java.util.List<com.ds.goroute.entity.UserDevice> devices = 
                    userDeviceMapper.findActiveByUserId(userId);
                
                if (devices.isEmpty()) {
                    noDeviceEmails.add(email);
                    continue;
                }

                Map<String, Object> notificationData = buildAdminNotificationData(
                        title,
                        body,
                        deepLink,
                        data,
                        imageUrl
                );

                // Create notification record in DB
                boolean sent = createNotificationAndPush(
                    userId,
                    null, // no tripId for admin notifications
                    NotificationType.ADMIN_ANNOUNCEMENT,
                    title,
                    body,
                    notificationData,
                    null // no actor for admin notifications
                );

                if (sent) {
                    successCount++;
                    log.info("Successfully sent admin push to: {}", email);
                } else {
                    failedEmails.add(email);
                    log.warn("Created admin notification but failed to send push to: {}", email);
                }

            } catch (Exception e) {
                log.error("Failed to send admin push to {}: {}", email, e.getMessage(), e);
                failedEmails.add(email);
            }
        }

        String message = String.format(
            "Sent %d/%d notifications successfully, failed=%d",
            successCount,
            emails.size(),
            failedEmails.size()
        );

        return com.ds.goroute.dto.response.AdminPushNotificationResponse.builder()
                .totalRequested(emails.size())
                .successCount(successCount)
                .notFoundCount(notFoundEmails.size())
                .notFoundEmails(notFoundEmails)
                .noDeviceCount(noDeviceEmails.size())
                .noDeviceEmails(noDeviceEmails)
                .failedCount(failedEmails.size())
                .failedEmails(failedEmails)
                .message(message)
                .build();
    }

    @Override
    public com.ds.goroute.dto.response.AdminPushNotificationResponse sendAdminPushNotificationToUsers(
            List<UUID> userIds,
            String title,
            String body,
            String deepLink,
            Map<String, Object> data,
            String imageUrl,
            String priority) {

        List<String> notFound = new java.util.ArrayList<>();
        List<String> noDevice = new java.util.ArrayList<>();
        List<String> failed = new java.util.ArrayList<>();
        int successCount = 0;

        Map<String, Object> notificationData = buildAdminNotificationData(title, body, deepLink, data, imageUrl);

        for (UUID userId : userIds) {
            String label = userId.toString();
            try {
                var userOpt = userRepository.findById(userId);
                if (userOpt.isEmpty()) {
                    notFound.add(label);
                    continue;
                }
                String email = userOpt.get().getEmail();
                if (email != null && !email.isBlank()) label = email;

                boolean hasDevice = !userDeviceMapper.findActiveByUserId(userId).isEmpty();

                boolean pushed = createNotificationAndPush(
                        userId,
                        null,
                        NotificationType.ADMIN_ANNOUNCEMENT,
                        title,
                        body,
                        notificationData,
                        null
                );

                if (!hasDevice) noDevice.add(label);
                else if (pushed) successCount++;
                else failed.add(label);
            } catch (Exception e) {
                log.error("Failed to send admin announcement to {}: {}", label, e.getMessage(), e);
                failed.add(label);
            }
        }

        String message = String.format(
                "Delivered push to %d/%d recipients; %d have no device, %d failed",
                successCount, userIds.size(), noDevice.size(), failed.size());

        return com.ds.goroute.dto.response.AdminPushNotificationResponse.builder()
                .totalRequested(userIds.size())
                .successCount(successCount)
                .notFoundCount(notFound.size())
                .notFoundEmails(notFound)
                .noDeviceCount(noDevice.size())
                .noDeviceEmails(noDevice)
                .failedCount(failed.size())
                .failedEmails(failed)
                .message(message)
                .build();
    }

    @Override
    public com.ds.goroute.dto.response.AdminPushNotificationResponse sendAdminPushNotificationToUser(
            UUID userId,
            String email,
            String title,
            String body,
            String deepLink,
            Map<String, Object> data,
            String imageUrl,
            String priority) {

        if (userId == null && (email == null || email.isBlank())) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Either userId or email is required");
        }

        if (email != null && !email.isBlank()) {
            return sendAdminPushNotification(
                    List.of(email),
                    title,
                    body,
                    deepLink,
                    data,
                    imageUrl,
                    priority
            );
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.USER_NOT_FOUND, "User not found"));

        return sendAdminPushNotification(
                List.of(user.getEmail()),
                title,
                body,
                deepLink,
                data,
                imageUrl,
                priority
        );
    }

    private Map<String, Object> buildAdminNotificationData(String title,
                                                           String body,
                                                           String deepLink,
                                                           Map<String, Object> data,
                                                           String imageUrl) {
        Map<String, Object> notificationData = new java.util.HashMap<>();
        if (data != null) {
            notificationData.putAll(data);
        }
        if (deepLink != null) {
            notificationData.put("deepLink", deepLink);
        }
        if (imageUrl != null) {
            notificationData.put("imageUrl", imageUrl);
        }
        notificationData.put("title", title);
        notificationData.put("body", body);
        return notificationData;
    }

    private NotificationResponse toResponse(Notification notification) {
        UserResponse actor = null;
        if (notification.getActorId() != null) {
            User actorUser = userRepository.findById(notification.getActorId()).orElse(null);
            if (actorUser != null) {
                actor = UserResponse.builder()
                        .id(actorUser.getId())
                        .fullName(actorUser.getFullName())
                        .avatarUrl(actorUser.getAvatarUrl())
                        .build();
            }
        }

        // Parse deepLink from data JSON
        String deepLink = null;
        if (notification.getData() != null) {
            try {
                @SuppressWarnings("unchecked")
                java.util.Map<String, Object> dataMap = gson.fromJson(notification.getData(), java.util.Map.class);
                if (dataMap != null && dataMap.containsKey("deepLink")) {
                    deepLink = (String) dataMap.get("deepLink");
                }
            } catch (Exception e) {
                log.warn("Failed to parse deepLink from notification data: {}", e.getMessage(), e);
            }
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> data = notification.getData() != null
                ? JsonUtils.fromJson(notification.getData(), Map.class)
                : null;

        return NotificationResponse.builder()
                .id(notification.getId())
                .type(notification.getType())
                .tripId(notification.getTripId())
                .title(notification.getTitle())
                .body(notification.getBody())
                .deepLink(deepLink)
                .actor(actor)
                .data(data)
                .isRead(notification.getIsRead())
                .createdAt(notification.getCreatedAt())
                .build();
    }
}
