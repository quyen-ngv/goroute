package com.ds.goroute.entity;

import com.ds.goroute.type.AppFeedbackSource;
import com.ds.goroute.type.AppFeedbackStatus;
import com.ds.goroute.type.AppFeedbackType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** One row of {@code app_feedback} (V319, epic 01 S06). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppFeedback {
    private UUID id;
    private UUID userId;
    private AppFeedbackType type;
    private Integer rating;
    /** JSON array of AppFeedbackTag names. */
    private String tags;
    private String message;
    /** JSON array of storage URLs. */
    private String screenshots;
    /** JSON object of what the app attached (version, device, OS, locale, screen). */
    private String context;
    private Boolean contactAllowed;
    private AppFeedbackSource source;
    private AppFeedbackStatus status;
    private String adminNote;
    private UUID handledBy;
    private LocalDateTime handledAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
