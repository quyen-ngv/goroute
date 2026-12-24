package com.ds.goroute.service.feedback;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.AppFeedbackContext;
import com.ds.goroute.dto.request.UpdateAppFeedbackRequest;
import com.ds.goroute.dto.response.AdminAppFeedbackResponse;
import com.ds.goroute.dto.response.AppFeedbackSummaryResponse;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.entity.AppFeedback;
import com.ds.goroute.entity.AppFeedbackBucket;
import com.ds.goroute.entity.AppFeedbackRatingStats;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.AppFeedbackRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.type.AppFeedbackStatus;
import com.ds.goroute.type.AppFeedbackTag;
import com.ds.goroute.type.AppFeedbackType;
import com.ds.goroute.utils.JsonUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Console side of in-app feedback ("Góp ý người dùng", epic 01 S06): read, mark, note, summary. */
@Service
@RequiredArgsConstructor
public class AppFeedbackAdminService {

    public static final int MAX_PAGE_SIZE = 100;
    public static final int DEFAULT_SUMMARY_DAYS = 30;
    public static final int MAX_SUMMARY_DAYS = 365;
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };

    private final AppFeedbackRepository repository;
    private final UserRepository userRepository;

    Clock clock = Clock.systemDefaultZone();

    /** Newest first. {@code from} and {@code to} are whole days, both included. */
    @Transactional(readOnly = true)
    public PageResponse<AdminAppFeedbackResponse> list(AppFeedbackType type, Integer rating, AppFeedbackTag tag,
                                                       AppFeedbackStatus status, LocalDate from, LocalDate to,
                                                       int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(MAX_PAGE_SIZE, size));
        LocalDateTime start = from == null ? null : from.atStartOfDay();
        LocalDateTime end = to == null ? null : to.plusDays(1).atStartOfDay();
        List<AppFeedback> rows = repository.findAdminPage(type, rating, tag, status, start, end, safeSize,
                safePage * safeSize);
        Map<UUID, User> users = users(rows);
        List<AdminAppFeedbackResponse> items = rows.stream()
                .map(row -> response(row, users.get(row.getUserId())))
                .toList();
        return PageResponse.of(items, repository.countAdmin(type, rating, tag, status, start, end), safePage, safeSize);
    }

    @Transactional(readOnly = true)
    public AdminAppFeedbackResponse detail(UUID id) {
        AppFeedback feedback = repository.findById(id).orElseThrow(AppFeedbackAdminService::notFound);
        return response(feedback, userRepository.findById(feedback.getUserId()).orElse(null));
    }

    @Transactional
    public AdminAppFeedbackResponse update(UUID id, UpdateAppFeedbackRequest request, UUID adminId) {
        String note = request.getAdminNote() == null || request.getAdminNote().isBlank()
                ? null : request.getAdminNote().trim();
        if (!repository.updateHandling(id, request.getStatus(), note, adminId, LocalDateTime.now(clock))) {
            throw notFound();
        }
        return detail(id);
    }

    @Transactional(readOnly = true)
    public AppFeedbackSummaryResponse summary(int days) {
        int safeDays = Math.max(1, Math.min(MAX_SUMMARY_DAYS, days));
        LocalDateTime since = LocalDateTime.now(clock).minusDays(safeDays);
        AppFeedbackRatingStats stats = repository.statsSince(since);
        return AppFeedbackSummaryResponse.builder()
                .days(safeDays)
                .total(stats.getTotal())
                .ratingCount(stats.getRatingCount())
                .averageRating(stats.getAverageRating() == null ? null
                        : Math.round(stats.getAverageRating() * 100) / 100d)
                .newCount(stats.getNewCount())
                .tags(buckets(repository.countTagsSince(since)))
                .ratings(buckets(repository.countRatingsSince(since)))
                .types(buckets(repository.countTypesSince(since)))
                .build();
    }

    static AdminAppFeedbackResponse response(AppFeedback row, User user) {
        boolean contactAllowed = Boolean.TRUE.equals(row.getContactAllowed());
        List<String> tags = JsonUtils.fromJson(row.getTags(), STRING_LIST);
        List<String> screenshots = JsonUtils.fromJson(row.getScreenshots(), STRING_LIST);
        return AdminAppFeedbackResponse.builder()
                .id(row.getId())
                .type(row.getType())
                .rating(row.getRating())
                .tags(tags == null ? List.of() : tags)
                .message(row.getMessage())
                .screenshots(screenshots == null ? List.of() : screenshots)
                .context(row.getContext() == null ? null : JsonUtils.fromJson(row.getContext(), AppFeedbackContext.class))
                .contactAllowed(contactAllowed)
                .source(row.getSource())
                .status(row.getStatus())
                .adminNote(row.getAdminNote())
                .handledBy(row.getHandledBy())
                .handledAt(row.getHandledAt())
                .createdAt(row.getCreatedAt())
                .userId(row.getUserId())
                .userDisplayName(user == null ? null : user.getFullName())
                .username(user == null ? null : user.getUsername())
                .avatarUrl(user == null ? null : user.getAvatarUrl())
                // Written back to only when the person said so.
                .email(user == null || !contactAllowed ? null : user.getEmail())
                .build();
    }

    private Map<UUID, User> users(List<AppFeedback> rows) {
        List<UUID> ids = rows.stream().map(AppFeedback::getUserId).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userRepository.findByIds(ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
    }

    private static List<AppFeedbackSummaryResponse.Bucket> buckets(List<AppFeedbackBucket> rows) {
        return rows.stream().map(row -> new AppFeedbackSummaryResponse.Bucket(row.getKey(), row.getCount())).toList();
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorConstant.NOT_FOUND, "Feedback not found");
    }
}
