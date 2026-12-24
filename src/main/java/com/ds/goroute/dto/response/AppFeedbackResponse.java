package com.ds.goroute.dto.response;

import com.ds.goroute.type.AppFeedbackType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** What the app gets back after sending feedback. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppFeedbackResponse {
    private UUID id;
    private AppFeedbackType type;
    private Integer rating;
    private LocalDateTime createdAt;
}
