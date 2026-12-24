package com.ds.goroute.service.feedback;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.AppFeedbackContext;
import com.ds.goroute.dto.request.CreateAppFeedbackRequest;
import com.ds.goroute.dto.response.AppFeedbackResponse;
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
import com.ds.goroute.utils.JsonUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The app side of in-app feedback (epic 01 S06): one form for a star rating, a bug report and an
 * idea. Signed-in users only; the form is behind APP_FEEDBACK/ENABLED with the beta bypass, and
 * the smart prompt reads its effective switch and thresholds from {@link #settings}.
 */
@Service
@RequiredArgsConstructor
public class AppFeedbackService {

    public static final int MAX_SCREENSHOTS = 3;

    private final AppFeedbackRepository repository;
    private final BusinessConfigService config;
    private final BetaAccessService betaAccess;
    private final StorageService storageService;

    Clock clock = Clock.systemDefaultZone();

    @Transactional(readOnly = true)
    public AppFeedbackSettingsResponse settings(UUID userId) {
        boolean beta = betaAccess.isBetaUser(userId);
        return AppFeedbackSettingsResponse.builder()
                .formEnabled(beta || config.getBoolean(BusinessConfigKey.APP_FEEDBACK_ENABLED))
                .promptEnabled(beta || config.getBoolean(BusinessConfigKey.APP_FEEDBACK_PROMPT_ENABLED))
                .promptMinInstallDays(config.getInt(BusinessConfigKey.APP_FEEDBACK_PROMPT_MIN_INSTALL_DAYS))
                .promptCooldownDays(config.getInt(BusinessConfigKey.APP_FEEDBACK_PROMPT_COOLDOWN_DAYS))
                .promptMaxDismissals(config.getInt(BusinessConfigKey.APP_FEEDBACK_PROMPT_MAX_DISMISSALS))
                .promptCheckinMilestone(config.getInt(BusinessConfigKey.APP_FEEDBACK_PROMPT_CHECKIN_MILESTONE))
                .lastRatedAt(repository.findLastRatedAt(userId).orElse(null))
                .build();
    }

    @Transactional
    public AppFeedbackResponse submit(UUID userId, CreateAppFeedbackRequest request) {
        if (!isEnabled(userId)) {
            throw new BusinessException(ErrorConstant.APP_FEEDBACK_DISABLED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (repository.countByUserSince(userId, now.minusHours(24))
                >= config.getInt(BusinessConfigKey.APP_FEEDBACK_MAX_PER_DAY)) {
            throw new BusinessException(ErrorConstant.APP_FEEDBACK_DAILY_LIMIT);
        }
        if (request.getType() == AppFeedbackType.RATING && request.getRating() == null) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "A rating needs 1 to 5 stars");
        }
        String message = blankToNull(request.getMessage());
        List<AppFeedbackTag> tags = tags(request.getTags());
        // A bug report or an idea with nothing in it tells the team nothing.
        if (request.getType() != AppFeedbackType.RATING && message == null && tags.isEmpty()) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Say what happened or pick a topic");
        }
        AppFeedback feedback = AppFeedback.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .type(request.getType())
                .rating(request.getRating())
                .tags(JsonUtils.toJson(tags.stream().map(Enum::name).toList()))
                .message(message)
                .screenshots(JsonUtils.toJson(storageUrls(request.getScreenshots())))
                .context(JsonUtils.toJson(request.getContext() == null
                        ? new AppFeedbackContext() : request.getContext()))
                .contactAllowed(Boolean.TRUE.equals(request.getContactAllowed()))
                .source(request.getSource() == null ? AppFeedbackSource.SETTINGS : request.getSource())
                .status(AppFeedbackStatus.NEW)
                .createdAt(now)
                .updatedAt(now)
                .build();
        repository.insert(feedback);
        return AppFeedbackResponse.builder()
                .id(feedback.getId())
                .type(feedback.getType())
                .rating(feedback.getRating())
                .createdAt(now)
                .build();
    }

    /** The form flag; beta users always pass. */
    boolean isEnabled(UUID userId) {
        return config.getBoolean(BusinessConfigKey.APP_FEEDBACK_ENABLED) || betaAccess.isBetaUser(userId);
    }

    private static List<AppFeedbackTag> tags(List<AppFeedbackTag> tags) {
        return tags == null ? List.of() : tags.stream().filter(Objects::nonNull).distinct().toList();
    }

    private List<String> storageUrls(List<String> urls) {
        if (urls == null) {
            return List.of();
        }
        return urls.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(url -> storageService.extractObjectKey(url) != null)
                .distinct()
                .limit(MAX_SCREENSHOTS)
                .toList();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
