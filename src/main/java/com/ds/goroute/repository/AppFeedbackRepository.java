package com.ds.goroute.repository;

import com.ds.goroute.entity.AppFeedback;
import com.ds.goroute.entity.AppFeedbackBucket;
import com.ds.goroute.entity.AppFeedbackRatingStats;
import com.ds.goroute.type.AppFeedbackStatus;
import com.ds.goroute.type.AppFeedbackTag;
import com.ds.goroute.type.AppFeedbackType;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@code app_feedback} (V319, epic 01 S06). */
public interface AppFeedbackRepository {

    void insert(AppFeedback feedback);

    Optional<AppFeedback> findById(UUID id);

    /** Every row the user sent since the instant. */
    long countByUserSince(UUID userId, LocalDateTime since);

    /** When the user last sent a RATING. */
    Optional<LocalDateTime> findLastRatedAt(UUID userId);

    /** Newest first; a null filter is not applied, {@code to} is exclusive. */
    List<AppFeedback> findAdminPage(AppFeedbackType type, Integer rating, AppFeedbackTag tag, AppFeedbackStatus status,
                                    LocalDateTime from, LocalDateTime to, int limit, int offset);

    long countAdmin(AppFeedbackType type, Integer rating, AppFeedbackTag tag, AppFeedbackStatus status,
                    LocalDateTime from, LocalDateTime to);

    /** False when the row does not exist. */
    boolean updateHandling(UUID id, AppFeedbackStatus status, String adminNote, UUID handledBy, LocalDateTime now);

    AppFeedbackRatingStats statsSince(LocalDateTime since);

    List<AppFeedbackBucket> countTagsSince(LocalDateTime since);

    List<AppFeedbackBucket> countRatingsSince(LocalDateTime since);

    List<AppFeedbackBucket> countTypesSince(LocalDateTime since);
}
