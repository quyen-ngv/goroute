package com.ds.goroute.service.checkin;

import com.ds.goroute.constant.ErrorConstant;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** "Đi cùng" tags on a check-in (V315): who may be tagged, the switch, and released apps. */
@ExtendWith(MockitoExtension.class)
class CheckinCompanionServiceTest {

    @Mock private UserCheckinCompanionRepository companions;
    @Mock private UserRepository users;
    @Mock private TripMemberRepository tripMembers;
    @Mock private TripAccessGuard tripAccessGuard;
    @Mock private UserBlockService blocks;
    @Mock private BusinessConfigService config;
    @Mock private BetaAccessService beta;
    @Mock private NotificationService notifications;
    @Mock private NotificationTemplateRenderer renderer;

    @InjectMocks private CheckinCompanionService service;

    private final UUID authorId = UUID.randomUUID();
    private final UUID friendId = UUID.randomUUID();

    private UserCheckin checkin(UUID tripId) {
        return UserCheckin.builder().id(UUID.randomUUID()).userId(authorId).tripId(tripId)
                .visibility(ContentVisibility.PUBLIC).build();
    }

    private User user(UUID id) {
        User user = new User();
        user.setId(id);
        user.setFullName("Lan");
        user.setLanguage("vi");
        return user;
    }

    private void switchOn() {
        lenient().when(config.getBoolean(BusinessConfigKey.CHECKIN_COMPANIONS_ENABLED)).thenReturn(true);
    }

    @Test
    @DisplayName("An app built before companions sends none: the stored tags are left alone")
    void nullKeepsTheStoredTags() {
        service.replace(checkin(null), null, "Hồ Gươm");

        verifyNoInteractions(companions, users, notifications);
    }

    @Test
    @DisplayName("Tagging someone while the switch is off and the author is not beta is refused")
    void addingIsRefusedWhileTheSwitchIsOff() {
        UserCheckin checkin = checkin(null);
        when(companions.findByCheckinIds(List.of(checkin.getId()))).thenReturn(List.of());

        assertThatThrownBy(() -> service.replace(checkin, List.of(friendId), "Hồ Gươm"))
                .isInstanceOf(BusinessException.class)
                .extracting("error.code").isEqualTo(ErrorConstant.CHECKIN_COMPANIONS_NOT_ALLOWED);
        verify(companions, never()).insertAll(any());
    }

    @Test
    @DisplayName("Removing tags works even with the switch off")
    void clearingIsAlwaysAllowed() {
        UserCheckin checkin = checkin(null);
        when(companions.findByCheckinIds(List.of(checkin.getId()))).thenReturn(List.of(
                UserCheckinCompanion.builder().checkinId(checkin.getId()).userId(friendId).taggedBy(authorId).build()));

        service.replace(checkin, List.of(), "Hồ Gươm");

        verify(companions).deleteUsers(eq(checkin.getId()), eq(Set.of(friendId)));
        verifyNoInteractions(notifications);
    }

    @Test
    @DisplayName("Someone neither on the trip nor in a follow either way cannot be tagged")
    void aStrangerIsRefused() {
        switchOn();
        UserCheckin checkin = checkin(null);
        when(companions.findByCheckinIds(List.of(checkin.getId()))).thenReturn(List.of());
        when(users.isFollowing(any(), any())).thenReturn(false);
        lenient().when(users.findByIds(anyCollection())).thenReturn(List.of(user(friendId)));
        lenient().when(blocks.blockedAmong(any(), anyCollection())).thenReturn(Set.of());

        assertThatThrownBy(() -> service.replace(checkin, List.of(friendId), "Hồ Gươm"))
                .isInstanceOf(BusinessException.class)
                .extracting("error.code").isEqualTo(ErrorConstant.CHECKIN_COMPANION_INVALID);
    }

    @Test
    @DisplayName("A follower blocked either way cannot be tagged")
    void aBlockedFollowerIsRefused() {
        switchOn();
        UserCheckin checkin = checkin(null);
        when(companions.findByCheckinIds(List.of(checkin.getId()))).thenReturn(List.of());
        when(users.isFollowing(authorId, friendId)).thenReturn(true);
        when(users.findByIds(anyCollection())).thenReturn(List.of(user(friendId)));
        when(blocks.blockedAmong(eq(authorId), anyCollection())).thenReturn(Set.of(friendId));

        assertThatThrownBy(() -> service.replace(checkin, List.of(friendId), "Hồ Gươm"))
                .isInstanceOf(BusinessException.class)
                .extracting("error.code").isEqualTo(ErrorConstant.CHECKIN_COMPANION_INVALID);
    }

    @Test
    @DisplayName("A trip member is tagged, told once, and the author's own id is ignored")
    void aTripMemberIsTaggedAndNotified() {
        switchOn();
        UUID tripId = UUID.randomUUID();
        UserCheckin checkin = checkin(tripId);
        when(companions.findByCheckinIds(List.of(checkin.getId()))).thenReturn(List.of());
        when(tripMembers.findByTripId(tripId)).thenReturn(List.of(
                TripMember.builder().tripId(tripId).userId(authorId).status(MemberStatus.ACCEPTED).build(),
                TripMember.builder().tripId(tripId).userId(friendId).status(MemberStatus.ACCEPTED).build()));
        when(users.findByIds(anyCollection())).thenReturn(List.of(user(friendId)));
        when(blocks.blockedAmong(eq(authorId), anyCollection())).thenReturn(Set.of());
        when(users.findById(authorId)).thenReturn(Optional.of(user(authorId)));
        when(renderer.render(eq(NotificationType.CHECKIN_COMPANION_TAGGED), anyMap(), anyString()))
                .thenReturn(new NotificationMessage("Lan", "Đã gắn thẻ bạn đi cùng tại Hồ Gươm"));

        service.replace(checkin, List.of(friendId, authorId, friendId), "Hồ Gươm");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<UserCheckinCompanion>> inserted = ArgumentCaptor.forClass(List.class);
        verify(companions).insertAll(inserted.capture());
        assertThat(inserted.getValue()).extracting(UserCheckinCompanion::getUserId).containsExactly(friendId);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> data = ArgumentCaptor.forClass(Map.class);
        verify(notifications).createNotification(eq(friendId), isNull(),
                eq(NotificationType.CHECKIN_COMPANION_TAGGED), eq("Lan"),
                eq("Đã gắn thẻ bạn đi cùng tại Hồ Gươm"), data.capture(), eq(authorId));
        assertThat(data.getValue())
                .containsEntry("targetId", checkin.getId().toString())
                .containsEntry("title", "Lan")
                .containsKey("body");
    }

    @Test
    @DisplayName("More than twenty people is refused")
    void tooManyIsRefused() {
        switchOn();
        UserCheckin checkin = checkin(null);
        when(companions.findByCheckinIds(List.of(checkin.getId()))).thenReturn(List.of());
        List<UUID> crowd = java.util.stream.Stream.generate(UUID::randomUUID)
                .limit(CheckinCompanionService.MAX_COMPANIONS + 1).toList();

        assertThatThrownBy(() -> service.replace(checkin, crowd, null))
                .isInstanceOf(BusinessException.class)
                .extracting("error.code").isEqualTo(ErrorConstant.CHECKIN_COMPANION_INVALID);
    }

    @Test
    @DisplayName("Viewers do not see tagged people they blocked or who blocked them")
    void displayLeavesOutBlockedPeople() {
        UUID checkinId = UUID.randomUUID();
        UUID viewer = UUID.randomUUID();
        UUID blocked = UUID.randomUUID();
        when(companions.findByCheckinIds(anyCollection())).thenReturn(List.of(
                UserCheckinCompanion.builder().checkinId(checkinId).userId(friendId).build(),
                UserCheckinCompanion.builder().checkinId(checkinId).userId(blocked).build()));
        when(users.findByIds(anyCollection())).thenReturn(List.of(user(friendId), user(blocked)));
        when(blocks.blockedAmong(eq(viewer), anyCollection())).thenReturn(Set.of(blocked));

        Map<UUID, ?> shown = service.forCheckins(List.of(checkinId), viewer);

        assertThat((Collection<?>) shown.get(checkinId)).hasSize(1);
    }
}
