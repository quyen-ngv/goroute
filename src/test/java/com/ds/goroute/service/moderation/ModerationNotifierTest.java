package com.ds.goroute.service.moderation;

import com.ds.goroute.entity.ContentTakedown;
import com.ds.goroute.entity.ModerationAppeal;
import com.ds.goroute.entity.User;
import com.ds.goroute.repository.ModerationFlagRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.NotificationService;
import com.ds.goroute.service.notification.NotificationTemplateRenderer;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationCategory;
import com.ds.goroute.type.NotificationType;
import com.ds.goroute.type.TakedownReason;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ModerationNotifierTest {

    private final ModerationFlagRepository flags = mock(ModerationFlagRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final ModerationNotifier notifier = new ModerationNotifier(flags, users,
            new NotificationTemplateRenderer(), notifications, mock(PlatformTransactionManager.class));

    private final UUID owner = UUID.randomUUID();
    private final ContentTakedown takedown = ContentTakedown.builder()
            .id(UUID.randomUUID())
            .contentType(ModeratedContentType.CHECKIN)
            .contentId(UUID.randomUUID())
            .ownerId(owner)
            .category(ModerationCategory.HARASSMENT)
            .authorNote("Lời lẽ xúc phạm người khác")
            .removedAt(LocalDateTime.now())
            .build();

    @Test
    @SuppressWarnings("unchecked")
    void theHiddenNoticeCarriesTheReasonAndNoDeepLink() {
        when(flags.findTakedown("CHECKIN", takedown.getContentId())).thenReturn(Optional.of(takedown));
        when(users.findById(owner)).thenReturn(Optional.of(User.builder().id(owner).language("vi").build()));

        notifier.contentHidden(ModeratedContentType.CHECKIN, takedown.getContentId(), null);

        ArgumentCaptor<Map<String, Object>> data = ArgumentCaptor.forClass(Map.class);
        ArgumentCaptor<String> title = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(notifications).createNotification(eq(owner), eq(null), eq(NotificationType.MODERATION_CONTENT_HIDDEN),
                title.capture(), body.capture(), data.capture(), eq(null));
        assertThat(title.getValue()).isEqualTo("Nội dung của bạn đã bị ẩn");
        assertThat(body.getValue()).contains("Ngôn từ thù ghét");
        // A released app follows data.deepLink for an unknown type; the new types must not carry one.
        assertThat(data.getValue())
                .doesNotContainKey("deepLink")
                .containsEntry("takedownId", takedown.getId().toString())
                .containsEntry("reasonCode", TakedownReason.HATE_HARASSMENT.name())
                .containsEntry("title", "Nội dung của bạn đã bị ẩn");
        assertThat((String) data.getValue().get("body")).contains("Lời lẽ xúc phạm người khác");
    }

    @Test
    void aRestoredOrOwnerlessTakedownSendsNothing() {
        takedown.setRestoredAt(LocalDateTime.now());
        when(flags.findTakedown(anyString(), any())).thenReturn(Optional.of(takedown));

        notifier.contentHidden(ModeratedContentType.CHECKIN, takedown.getContentId(), null);

        verify(notifications, never()).createNotification(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void anUpheldAppealSendsTheFinalNote() {
        when(users.findById(owner)).thenReturn(Optional.empty());
        ModerationAppeal appeal = ModerationAppeal.builder().id(UUID.randomUUID())
                .takedownId(takedown.getId()).contentId(takedown.getContentId()).build();

        notifier.appealDecided(appeal, takedown, false, "Vẫn vi phạm", UUID.randomUUID());

        ArgumentCaptor<Map<String, Object>> data = ArgumentCaptor.forClass(Map.class);
        verify(notifications).createNotification(eq(owner), eq(null), eq(NotificationType.MODERATION_APPEAL_REJECTED),
                anyString(), anyString(), data.capture(), any());
        assertThat(data.getValue()).containsEntry("decisionNote", "Vẫn vi phạm").doesNotContainKey("deepLink");
    }

    @Test
    void aFailedNoticeDoesNotThrow() {
        when(flags.findTakedown(anyString(), any())).thenReturn(Optional.of(takedown));
        doThrow(new IllegalStateException("push down")).when(notifications)
                .createNotification(any(), any(), any(), any(), any(), any(), any());

        assertThatNoException().isThrownBy(
                () -> notifier.contentHidden(ModeratedContentType.CHECKIN, takedown.getContentId(), null));
    }
}
