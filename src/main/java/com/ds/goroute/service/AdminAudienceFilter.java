package com.ds.goroute.service;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.AdminNotificationAudienceRequest;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.type.AdminNotificationAudience;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A checked audience, ready for the {@code AudienceConditions} SQL. Announcements and direct
 * broadcasts both build it here, so the same segment means the same people on both pages.
 */
public record AdminAudienceFilter(AdminNotificationAudience audience, List<UUID> userIds, Integer withinDays) {

    private static final int DEFAULT_WITHIN_DAYS = 7;

    public static AdminAudienceFilter of(AdminNotificationAudienceRequest request) {
        if (request == null || request.getAudience() == null) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Audience is required");
        }
        AdminNotificationAudience audience = request.getAudience();
        return new AdminAudienceFilter(audience,
                pickedUserIds(audience, request.getUserIds()),
                withinDays(audience, request.getWithinDays()));
    }

    private static Integer withinDays(AdminNotificationAudience audience, Integer requested) {
        if (!audience.requiresWithinDays()) return null;
        return requested == null ? DEFAULT_WITHIN_DAYS : requested;
    }

    private static List<UUID> pickedUserIds(AdminNotificationAudience audience, List<UUID> userIds) {
        if (audience != AdminNotificationAudience.SPECIFIC_USERS) return null;
        List<UUID> picked = userIds == null
                ? List.of()
                : userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (picked.isEmpty()) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Vui lòng chọn ít nhất một người dùng");
        }
        return picked;
    }
}
