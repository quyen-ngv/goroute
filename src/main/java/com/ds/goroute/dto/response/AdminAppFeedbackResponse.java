package com.ds.goroute.dto.response;

import com.ds.goroute.dto.request.AppFeedbackContext;
import com.ds.goroute.type.AppFeedbackSource;
import com.ds.goroute.type.AppFeedbackStatus;
import com.ds.goroute.type.AppFeedbackType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** One piece of app feedback in the console ("Góp ý người dùng"), list and detail alike. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminAppFeedbackResponse {
    private UUID id;
    private AppFeedbackType type;
    private Integer rating;
    private List<String> tags;
    private String message;
    private List<String> screenshots;
    private AppFeedbackContext context;
    private boolean contactAllowed;
    private AppFeedbackSource source;
    private AppFeedbackStatus status;
    private String adminNote;
    private UUID handledBy;
    private LocalDateTime handledAt;
    private LocalDateTime createdAt;
    private UUID userId;
    private String userDisplayName;
    private String username;
    private String avatarUrl;
    /** Only when the person allowed the team to write back. */
    private String email;
}
