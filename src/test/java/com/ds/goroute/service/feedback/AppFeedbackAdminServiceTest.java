package com.ds.goroute.service.feedback;

import com.ds.goroute.dto.request.UpdateAppFeedbackRequest;
import com.ds.goroute.dto.response.AdminAppFeedbackResponse;
import com.ds.goroute.dto.response.AppFeedbackSummaryResponse;
import com.ds.goroute.entity.AppFeedback;
import com.ds.goroute.entity.AppFeedbackBucket;
import com.ds.goroute.entity.AppFeedbackRatingStats;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.AppFeedbackRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.type.AppFeedbackStatus;
import com.ds.goroute.type.AppFeedbackType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Console side of in-app feedback (epic 01 S06): date window, e-mail only with consent, summary, update. */
class AppFeedbackAdminServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");

    private final AppFeedbackRepository repository = mock(AppFeedbackRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AppFeedbackAdminService service = new AppFeedbackAdminService(repository, users);
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service.clock = Clock.fixed(NOW, ZoneOffset.UTC);
    }

    @Test
    void listTurnsWholeDaysIntoAnExclusiveEndAndCapsTheSize() {
        LocalDate from = LocalDate.of(2026, 12, 1);
        LocalDate to = LocalDate.of(2026, 12, 23);
        when(repository.findAdminPage(any(), any(), any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(List.of());

        service.list(null, null, null, AppFeedbackStatus.NEW, from, to, 2, 500);

        verify(repository).findAdminPage(null, null, null, AppFeedbackStatus.NEW,
                LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 24, 0, 0),
                AppFeedbackAdminService.MAX_PAGE_SIZE, 2 * AppFeedbackAdminService.MAX_PAGE_SIZE);
    }

    @Test
    void emailIsShownOnlyWhenThePersonAllowedContact() {
        User user = User.builder().id(userId).email("a@example.com").username("an").build();

        AdminAppFeedbackResponse allowed = AppFeedbackAdminService.response(row(true), user);
        AdminAppFeedbackResponse notAllowed = AppFeedbackAdminService.response(row(false), user);

        assertThat(allowed.getEmail()).isEqualTo("a@example.com");
        assertThat(notAllowed.getEmail()).isNull();
        assertThat(allowed.getTags()).containsExactly("CRASH");
        assertThat(allowed.getScreenshots()).isEmpty();
        assertThat(allowed.getContext().getAppVersion()).isEqualTo("1.9.0");
    }

    @Test
    void updateOfAMissingRowIs404AndANoteIsTrimmed() {
        UUID id = UUID.randomUUID();
        when(repository.updateHandling(any(), any(), any(), any(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.update(id, new UpdateAppFeedbackRequest(AppFeedbackStatus.DONE, "x"), userId))
                .isInstanceOf(BusinessException.class);

        when(repository.updateHandling(any(), any(), any(), any(), any())).thenReturn(true);
        when(repository.findById(id)).thenReturn(Optional.of(row(false)));
        service.update(id, new UpdateAppFeedbackRequest(AppFeedbackStatus.READ, "  đã chuyển dev  "), userId);
        verify(repository).updateHandling(id, AppFeedbackStatus.READ, "đã chuyển dev", userId,
                LocalDateTime.of(2026, 12, 23, 10, 0));
    }

    @Test
    void summaryRoundsTheAverageAndClampsTheWindow() {
        when(repository.statsSince(any())).thenReturn(new AppFeedbackRatingStats(12, 9, 4.3333, 5));
        when(repository.countTagsSince(any())).thenReturn(List.of(new AppFeedbackBucket("PENGOO", 4)));
        when(repository.countRatingsSince(any())).thenReturn(List.of(new AppFeedbackBucket("5", 6)));
        when(repository.countTypesSince(any())).thenReturn(List.of(new AppFeedbackBucket("RATING", 9)));

        AppFeedbackSummaryResponse summary = service.summary(9999);

        assertThat(summary.getDays()).isEqualTo(AppFeedbackAdminService.MAX_SUMMARY_DAYS);
        assertThat(summary.getAverageRating()).isEqualTo(4.33);
        assertThat(summary.getTags()).extracting(AppFeedbackSummaryResponse.Bucket::getKey).containsExactly("PENGOO");
        verify(repository).statsSince(LocalDateTime.of(2025, 12, 23, 10, 0));
    }

    private AppFeedback row(boolean contactAllowed) {
        return AppFeedback.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .type(AppFeedbackType.RATING)
                .rating(2)
                .tags("[\"CRASH\"]")
                .screenshots("[]")
                .context("{\"appVersion\":\"1.9.0\"}")
                .contactAllowed(contactAllowed)
                .status(AppFeedbackStatus.NEW)
                .build();
    }
}
