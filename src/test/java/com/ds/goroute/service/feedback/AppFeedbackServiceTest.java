package com.ds.goroute.service.feedback;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.AppFeedbackContext;
import com.ds.goroute.dto.request.CreateAppFeedbackRequest;
import com.ds.goroute.dto.response.AppFeedbackSettingsResponse;
import com.ds.goroute.entity.AppFeedback;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.AppFeedbackRepository;
import com.ds.goroute.service.BetaAccessService;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.StorageService;
import com.ds.goroute.type.AppFeedbackSource;
import com.ds.goroute.type.AppFeedbackStatus;
import com.ds.goroute.type.AppFeedbackTag;
import com.ds.goroute.type.AppFeedbackType;
import com.ds.goroute.type.BusinessConfigKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The sending rules of in-app feedback (epic 01 S06): flag, daily limit, validation, what is stored. */
class AppFeedbackServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");
    private static final String STORAGE_URL = "https://cdn.example/goroute/feedback/a.jpg";

    private final AppFeedbackRepository repository = mock(AppFeedbackRepository.class);
    private final BusinessConfigService config = mock(BusinessConfigService.class);
    private final BetaAccessService beta = mock(BetaAccessService.class);
    private final StorageService storage = mock(StorageService.class);

    private final AppFeedbackService service = new AppFeedbackService(repository, config, beta, storage);
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service.clock = Clock.fixed(NOW, ZoneOffset.UTC);
        when(config.getBoolean(BusinessConfigKey.APP_FEEDBACK_ENABLED)).thenReturn(true);
        when(config.getInt(BusinessConfigKey.APP_FEEDBACK_MAX_PER_DAY)).thenReturn(10);
        when(storage.extractObjectKey(startsWith("https://cdn.example/"))).thenReturn("feedback/a.jpg");
    }

    @Test
    void flagOffRefusesEveryoneButBetaUsers() {
        when(config.getBoolean(BusinessConfigKey.APP_FEEDBACK_ENABLED)).thenReturn(false);

        assertThatThrownBy(() -> service.submit(userId, rating(5)))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.APP_FEEDBACK_DISABLED));
        verify(repository, never()).insert(any());

        when(beta.isBetaUser(userId)).thenReturn(true);
        service.submit(userId, rating(5));
        verify(repository).insert(any());
    }

    @Test
    void refusesOverTheRollingDailyLimit() {
        when(repository.countByUserSince(eq(userId), eq(LocalDateTime.of(2026, 12, 22, 10, 0)))).thenReturn(10L);

        assertThatThrownBy(() -> service.submit(userId, rating(4)))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.APP_FEEDBACK_DAILY_LIMIT));
        verify(repository, never()).insert(any());
    }

    @Test
    void ratingNeedsStarsAndAnEmptyBugReportIsRefused() {
        CreateAppFeedbackRequest noStars = CreateAppFeedbackRequest.builder().type(AppFeedbackType.RATING).build();
        assertThatThrownBy(() -> service.submit(userId, noStars)).isInstanceOf(BusinessException.class);

        CreateAppFeedbackRequest emptyBug = CreateAppFeedbackRequest.builder()
                .type(AppFeedbackType.BUG).message("   ").build();
        assertThatThrownBy(() -> service.submit(userId, emptyBug)).isInstanceOf(BusinessException.class);
        verify(repository, never()).insert(any());
    }

    @Test
    void storesTagsOnceScreenshotsFromStorageOnlyAndTheContext() {
        when(storage.extractObjectKey("https://evil.example/x.jpg")).thenReturn(null);
        CreateAppFeedbackRequest request = CreateAppFeedbackRequest.builder()
                .type(AppFeedbackType.RATING)
                .rating(2)
                .tags(List.of(AppFeedbackTag.CRASH, AppFeedbackTag.CRASH, AppFeedbackTag.SLOW_BATTERY))
                .message("  Bị văng khi mở bản đồ  ")
                .screenshots(List.of(STORAGE_URL, "https://evil.example/x.jpg", STORAGE_URL))
                .context(AppFeedbackContext.builder().appVersion("1.9.0").platform("android").locale("vi").build())
                .contactAllowed(true)
                .source(AppFeedbackSource.PROMPT)
                .build();

        service.submit(userId, request);

        ArgumentCaptor<AppFeedback> saved = ArgumentCaptor.forClass(AppFeedback.class);
        verify(repository).insert(saved.capture());
        AppFeedback row = saved.getValue();
        assertThat(row.getUserId()).isEqualTo(userId);
        assertThat(row.getRating()).isEqualTo(2);
        assertThat(row.getTags()).isEqualTo("[\"CRASH\",\"SLOW_BATTERY\"]");
        assertThat(row.getMessage()).isEqualTo("Bị văng khi mở bản đồ");
        assertThat(row.getScreenshots()).isEqualTo("[\"" + STORAGE_URL + "\"]");
        assertThat(row.getContext()).contains("\"appVersion\":\"1.9.0\"").doesNotContain("deviceModel");
        assertThat(row.getContactAllowed()).isTrue();
        assertThat(row.getSource()).isEqualTo(AppFeedbackSource.PROMPT);
        assertThat(row.getStatus()).isEqualTo(AppFeedbackStatus.NEW);
    }

    @Test
    void ideaWithOnlyATopicIsAcceptedAndDefaultsToSettings() {
        service.submit(userId, CreateAppFeedbackRequest.builder()
                .type(AppFeedbackType.IDEA).tags(List.of(AppFeedbackTag.MISSING_FEATURE)).build());

        ArgumentCaptor<AppFeedback> saved = ArgumentCaptor.forClass(AppFeedback.class);
        verify(repository).insert(saved.capture());
        assertThat(saved.getValue().getRating()).isNull();
        assertThat(saved.getValue().getSource()).isEqualTo(AppFeedbackSource.SETTINGS);
        assertThat(saved.getValue().getContactAllowed()).isFalse();
    }

    @Test
    void settingsReportTheEffectiveSwitchesAndTheLastRating() {
        when(config.getBoolean(BusinessConfigKey.APP_FEEDBACK_ENABLED)).thenReturn(false);
        when(config.getBoolean(BusinessConfigKey.APP_FEEDBACK_PROMPT_ENABLED)).thenReturn(false);
        when(config.getInt(BusinessConfigKey.APP_FEEDBACK_PROMPT_COOLDOWN_DAYS)).thenReturn(120);
        LocalDateTime rated = LocalDateTime.of(2026, 10, 1, 9, 0);
        when(repository.findLastRatedAt(userId)).thenReturn(Optional.of(rated));

        AppFeedbackSettingsResponse off = service.settings(userId);
        assertThat(off.isFormEnabled()).isFalse();
        assertThat(off.isPromptEnabled()).isFalse();
        assertThat(off.getPromptCooldownDays()).isEqualTo(120);
        assertThat(off.getLastRatedAt()).isEqualTo(rated);

        when(beta.isBetaUser(userId)).thenReturn(true);
        AppFeedbackSettingsResponse betaUser = service.settings(userId);
        assertThat(betaUser.isFormEnabled()).isTrue();
        assertThat(betaUser.isPromptEnabled()).isTrue();
    }

    private static CreateAppFeedbackRequest rating(int stars) {
        return CreateAppFeedbackRequest.builder().type(AppFeedbackType.RATING).rating(stars).build();
    }
}
