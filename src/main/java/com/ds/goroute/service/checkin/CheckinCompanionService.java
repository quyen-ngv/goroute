package com.ds.goroute.service.checkin;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.response.CheckinCompanionResponse;
import com.ds.goroute.entity.TripMember;
import com.ds.goroute.entity.User;
import com.ds.goroute.entity.UserCheckin;
import com.ds.goroute.entity.UserCheckinCompanion;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.TripMemberRepository;
import com.ds.goroute.repository.UserCheckinCompanionRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.BetaAccessService;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.NotificationService;
import com.ds.goroute.service.TripAccessGuard;
import com.ds.goroute.service.UserBlockService;
import com.ds.goroute.service.notification.NotificationMessage;
import com.ds.goroute.service.notification.NotificationTemplateRenderer;
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.type.ContentVisibility;
import com.ds.goroute.type.MemberStatus;
import com.ds.goroute.type.NotificationType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Travel companions on a check-in ("Đi cùng", epic 08 S04.8, V315).
 *
 * <p>Who may be tagged: the members of the trip the check-in is filed under, and the people the
 * author follows or is followed by — never someone blocked either way, never the author. A person
 * already on the check-in stays taggable through an edit even after an unfollow, so saving a
 * caption never fails over a tag made months ago.
 *
 * <p>A check-in is always public, so a tag adds nothing the tagged person could not already see;
 * what it adds is the post on their profile (under "Được gắn thẻ") and one notification.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CheckinCompanionService {

    /** How many people one check-in may tag. Mirrors the request DTOs' {@code @Size}. */
    public static final int MAX_COMPANIONS = 20;

    /** How many candidates the picker is given at once. */
    public static final int MAX_CANDIDATES = 50;

    private static final String DEEP_LINK_PREFIX = "/checkins/";

    private final UserCheckinCompanionRepository companionRepository;
    private final UserRepository userRepository;
    private final TripMemberRepository tripMemberRepository;
    private final TripAccessGuard tripAccessGuard;
    private final UserBlockService userBlockService;
    private final BusinessConfigService config;
    private final BetaAccessService betaAccess;
    private final NotificationService notificationService;
    private final NotificationTemplateRenderer templateRenderer;

    /** Whether {@code userId} may tag companions: the switch, or a beta tester. */
    public boolean isAllowed(UUID userId) {
        return config.getBoolean(BusinessConfigKey.CHECKIN_COMPANIONS_ENABLED) || betaAccess.isBetaUser(userId);
    }

    /**
     * Sets the people tagged on {@code checkin} to {@code requested} and tells the newly tagged.
     *
     * <p>Null leaves the list alone: an app built before companions sends none on every edit,
     * and must not wipe tags another device made. Empty clears it, which is always allowed.
     *
     * @param placeName what the notification calls the place
     */
    @Transactional
    public void replace(UserCheckin checkin, List<UUID> requested, String placeName) {
        if (requested == null) {
            return;
        }
        UUID authorId = checkin.getUserId();
        Set<UUID> wanted = requested.stream()
                .filter(Objects::nonNull)
                .filter(id -> !id.equals(authorId))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<UUID> current = companionRepository.findByCheckinIds(List.of(checkin.getId())).stream()
                .map(UserCheckinCompanion::getUserId)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<UUID> added = new LinkedHashSet<>(wanted);
        added.removeAll(current);
        if (!added.isEmpty() && !isAllowed(authorId)) {
            throw new BusinessException(ErrorConstant.CHECKIN_COMPANIONS_NOT_ALLOWED,
                    "Tagging travel companions is not available yet.");
        }
        if (wanted.size() > MAX_COMPANIONS) {
            throw new BusinessException(ErrorConstant.CHECKIN_COMPANION_INVALID,
                    "A check-in can tag at most " + MAX_COMPANIONS + " people.");
        }
        requireTaggable(checkin, added);

        Set<UUID> removed = new LinkedHashSet<>(current);
        removed.removeAll(wanted);
        companionRepository.deleteUsers(checkin.getId(), removed);
        companionRepository.insertAll(added.stream()
                .map(userId -> UserCheckinCompanion.builder()
                        .checkinId(checkin.getId())
                        .userId(userId)
                        .taggedBy(authorId)
                        .build())
                .toList());
        if (checkin.getVisibility() == ContentVisibility.PUBLIC) {
            notifyTagged(checkin, added, placeName);
        }
    }

    /** Takes {@code userId} off {@code checkinId}. Idempotent: not being on it is the same answer. */
    @Transactional
    public void removeSelf(UUID userId, UUID checkinId) {
        companionRepository.deleteUsers(checkinId, List.of(userId));
    }

    /**
     * Whom {@code userId} may tag: the members of {@code tripId} first (when given and readable),
     * then the people they follow or are followed by. {@code query} filters by name or username.
     */
    @Transactional(readOnly = true)
    public List<CheckinCompanionResponse> candidates(UUID userId, UUID tripId, String query) {
        String needle = query == null || query.isBlank() ? null : query.trim().toLowerCase();
        Map<UUID, CheckinCompanionResponse> byId = new LinkedHashMap<>();
        if (tripId != null) {
            tripAccessGuard.requireAccess(tripId, userId);
            List<UUID> memberIds = acceptedMemberIds(tripId, userId);
            Set<UUID> blocked = memberIds.isEmpty() ? Set.of() : userBlockService.blockedAmong(userId, memberIds);
            for (User user : orderedUsers(memberIds)) {
                if (blocked.contains(user.getId()) || !matches(user, needle)) {
                    continue;
                }
                CheckinCompanionResponse response = toResponse(user);
                response.setTripMember(true);
                byId.put(user.getId(), response);
            }
        }
        for (CheckinCompanionResponse follow : companionRepository.findFollowCandidates(
                userId, needle == null ? null : escapeLike(needle), MAX_CANDIDATES)) {
            if (byId.size() >= MAX_CANDIDATES) {
                break;
            }
            follow.setTripMember(false);
            byId.putIfAbsent(follow.getUserId(), follow);
        }
        return new ArrayList<>(byId.values());
    }

    /**
     * The companions of a page of check-ins, keyed by check-in, in tag order. Deleted accounts and
     * people blocked either way with {@code viewerId} are left out; a guest sees everyone.
     */
    public Map<UUID, List<CheckinCompanionResponse>> forCheckins(Collection<UUID> checkinIds, UUID viewerId) {
        List<UserCheckinCompanion> rows = companionRepository.findByCheckinIds(checkinIds);
        if (rows.isEmpty()) {
            return Map.of();
        }
        Set<UUID> userIds = rows.stream().map(UserCheckinCompanion::getUserId).collect(Collectors.toSet());
        Map<UUID, User> users = userRepository.findByIds(userIds).stream()
                .filter(user -> user.getDeletedAt() == null)
                .collect(Collectors.toMap(User::getId, user -> user, (first, second) -> first));
        Set<UUID> blocked = viewerId == null ? Set.of() : userBlockService.blockedAmong(viewerId, userIds);
        Map<UUID, List<CheckinCompanionResponse>> result = new HashMap<>();
        for (UserCheckinCompanion row : rows) {
            User user = users.get(row.getUserId());
            if (user == null || blocked.contains(user.getId())) {
                continue;
            }
            result.computeIfAbsent(row.getCheckinId(), id -> new ArrayList<>()).add(toResponse(user));
        }
        return result;
    }

    private void requireTaggable(UserCheckin checkin, Set<UUID> added) {
        if (added.isEmpty()) {
            return;
        }
        UUID authorId = checkin.getUserId();
        Set<UUID> allowed = new java.util.HashSet<>();
        if (checkin.getTripId() != null) {
            allowed.addAll(acceptedMemberIds(checkin.getTripId(), authorId));
        }
        Set<UUID> unknown = new LinkedHashSet<>(added);
        unknown.removeAll(allowed);
        if (!unknown.isEmpty()) {
            for (UUID userId : List.copyOf(unknown)) {
                if (userRepository.isFollowing(authorId, userId) || userRepository.isFollowing(userId, authorId)) {
                    unknown.remove(userId);
                }
            }
        }
        boolean anyMissing = userRepository.findByIds(added).stream()
                .filter(user -> user.getDeletedAt() == null)
                .count() != added.size();
        if (!unknown.isEmpty() || anyMissing || !userBlockService.blockedAmong(authorId, added).isEmpty()) {
            throw new BusinessException(ErrorConstant.CHECKIN_COMPANION_INVALID,
                    "You can tag the people on your trip and the people you follow or who follow you.");
        }
    }

    private List<UUID> acceptedMemberIds(UUID tripId, UUID exceptUserId) {
        return tripMemberRepository.findByTripId(tripId).stream()
                .filter(member -> member.getStatus() == MemberStatus.ACCEPTED)
                .map(TripMember::getUserId)
                .filter(Objects::nonNull)
                .filter(id -> !id.equals(exceptUserId))
                .distinct()
                .toList();
    }

    /** {@code ids}' users in the order given, deleted accounts left out. */
    private List<User> orderedUsers(List<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, User> users = userRepository.findByIds(ids).stream()
                .filter(user -> user.getDeletedAt() == null)
                .collect(Collectors.toMap(User::getId, user -> user, (first, second) -> first));
        return ids.stream().map(users::get).filter(Objects::nonNull).toList();
    }

    private void notifyTagged(UserCheckin checkin, Set<UUID> recipients, String placeName) {
        if (recipients.isEmpty()) {
            return;
        }
        String actorName = userRepository.findById(checkin.getUserId()).map(this::displayName).orElse(null);
        for (User recipient : userRepository.findByIds(recipients)) {
            Map<String, Object> data = new HashMap<>();
            data.put("checkinId", checkin.getId().toString());
            data.put("targetType", "CHECKIN");
            data.put("targetId", checkin.getId().toString());
            if (actorName != null) {
                data.put("actorName", actorName);
            }
            if (placeName != null && !placeName.isBlank()) {
                data.put("placeName", placeName);
            }
            data.put("deepLink", DEEP_LINK_PREFIX + checkin.getId());
            NotificationMessage message = templateRenderer.render(
                    NotificationType.CHECKIN_COMPANION_TAGGED, data, recipient.getLanguage());
            // An app that does not know this type draws the title and body carried in the data.
            data.put("title", message.title());
            data.put("body", message.body());
            try {
                notificationService.createNotification(recipient.getId(), null,
                        NotificationType.CHECKIN_COMPANION_TAGGED, message.title(), message.body(),
                        data, checkin.getUserId());
            } catch (RuntimeException exception) {
                // A failed notification must not undo the tag or the check-in it rides on.
                log.warn("Could not notify {} of a companion tag on check-in {}: {}",
                        recipient.getId(), checkin.getId(), exception.getMessage());
            }
        }
    }

    private CheckinCompanionResponse toResponse(User user) {
        return CheckinCompanionResponse.builder()
                .userId(user.getId())
                .fullName(user.getFullName())
                .username(user.getUsername())
                .avatarUrl(user.getAvatarUrl())
                .build();
    }

    private String displayName(User user) {
        if (user.getFullName() != null && !user.getFullName().isBlank()) {
            return user.getFullName();
        }
        return user.getUsername();
    }

    private static boolean matches(User user, String needle) {
        if (needle == null) {
            return true;
        }
        return (user.getFullName() != null && user.getFullName().toLowerCase().contains(needle))
                || (user.getUsername() != null && user.getUsername().toLowerCase().contains(needle));
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
