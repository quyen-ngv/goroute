package com.ds.goroute.repository.impl;

import com.ds.goroute.entity.AppFeedback;
import com.ds.goroute.entity.AppFeedbackBucket;
import com.ds.goroute.entity.AppFeedbackRatingStats;
import com.ds.goroute.mapper.AppFeedbackMapper;
import com.ds.goroute.repository.AppFeedbackRepository;
import com.ds.goroute.type.AppFeedbackStatus;
import com.ds.goroute.type.AppFeedbackTag;
import com.ds.goroute.type.AppFeedbackType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class AppFeedbackRepositoryImpl implements AppFeedbackRepository {

    private final AppFeedbackMapper mapper;

    @Override
    public void insert(AppFeedback feedback) {
        mapper.insert(feedback);
    }

    @Override
    public Optional<AppFeedback> findById(UUID id) {
        return Optional.ofNullable(mapper.findById(id));
    }

    @Override
    public long countByUserSince(UUID userId, LocalDateTime since) {
        return mapper.countByUserSince(userId, since);
    }

    @Override
    public Optional<LocalDateTime> findLastRatedAt(UUID userId) {
        return Optional.ofNullable(mapper.findLastRatedAt(userId));
    }

    @Override
    public List<AppFeedback> findAdminPage(AppFeedbackType type, Integer rating, AppFeedbackTag tag,
                                           AppFeedbackStatus status, LocalDateTime from, LocalDateTime to,
                                           int limit, int offset) {
        return mapper.findAdminPage(name(type), rating, name(tag), name(status), from, to, limit, offset);
    }

    @Override
    public long countAdmin(AppFeedbackType type, Integer rating, AppFeedbackTag tag, AppFeedbackStatus status,
                           LocalDateTime from, LocalDateTime to) {
        return mapper.countAdmin(name(type), rating, name(tag), name(status), from, to);
    }

    @Override
    public boolean updateHandling(UUID id, AppFeedbackStatus status, String adminNote, UUID handledBy,
                                  LocalDateTime now) {
        return mapper.updateHandling(id, status.name(), adminNote, handledBy, now) > 0;
    }

    @Override
    public AppFeedbackRatingStats statsSince(LocalDateTime since) {
        AppFeedbackRatingStats stats = mapper.statsSince(since);
        return stats == null ? new AppFeedbackRatingStats(0, 0, null, 0) : stats;
    }

    @Override
    public List<AppFeedbackBucket> countTagsSince(LocalDateTime since) {
        return mapper.countTagsSince(since);
    }

    @Override
    public List<AppFeedbackBucket> countRatingsSince(LocalDateTime since) {
        return mapper.countRatingsSince(since);
    }

    @Override
    public List<AppFeedbackBucket> countTypesSince(LocalDateTime since) {
        return mapper.countTypesSince(since);
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
