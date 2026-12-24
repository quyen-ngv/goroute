package com.ds.goroute.mapper;

import com.ds.goroute.entity.AppFeedback;
import com.ds.goroute.entity.AppFeedbackBucket;
import com.ds.goroute.entity.AppFeedbackRatingStats;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** SQL of {@code app_feedback} (V319, epic 01 S06). */
@Mapper
public interface AppFeedbackMapper {

    int insert(AppFeedback feedback);

    AppFeedback findById(@Param("id") UUID id);

    /** Every row the user sent since the instant. */
    long countByUserSince(@Param("userId") UUID userId, @Param("since") LocalDateTime since);

    /** When the user last sent a RATING; NULL when never. */
    LocalDateTime findLastRatedAt(@Param("userId") UUID userId);

    /** Newest first; every filter is optional. */
    List<AppFeedback> findAdminPage(@Param("type") String type,
                                    @Param("rating") Integer rating,
                                    @Param("tag") String tag,
                                    @Param("status") String status,
                                    @Param("from") LocalDateTime from,
                                    @Param("to") LocalDateTime to,
                                    @Param("limit") int limit,
                                    @Param("offset") int offset);

    long countAdmin(@Param("type") String type,
                    @Param("rating") Integer rating,
                    @Param("tag") String tag,
                    @Param("status") String status,
                    @Param("from") LocalDateTime from,
                    @Param("to") LocalDateTime to);

    /** Writes the operator's status and note; 0 when the row does not exist. */
    int updateHandling(@Param("id") UUID id,
                       @Param("status") String status,
                       @Param("adminNote") String adminNote,
                       @Param("handledBy") UUID handledBy,
                       @Param("now") LocalDateTime now);

    AppFeedbackRatingStats statsSince(@Param("since") LocalDateTime since);

    List<AppFeedbackBucket> countTagsSince(@Param("since") LocalDateTime since);

    List<AppFeedbackBucket> countRatingsSince(@Param("since") LocalDateTime since);

    List<AppFeedbackBucket> countTypesSince(@Param("since") LocalDateTime since);
}
