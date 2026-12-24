package com.ds.goroute.dto.response;

import com.ds.goroute.type.ModerationAppealStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** The author's appeal as the author sees it. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ModerationAppealResponse {
    private UUID id;
    private String message;
    private ModerationAppealStatus status;
    /** The operator's final note; set once decided. */
    private String decisionNote;
    private LocalDateTime createdAt;
    private LocalDateTime reviewedAt;
}
