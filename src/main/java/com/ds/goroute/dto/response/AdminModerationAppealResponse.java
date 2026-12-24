package com.ds.goroute.dto.response;

import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationAppealStatus;
import com.ds.goroute.type.ModerationCategory;
import com.ds.goroute.type.TakedownReason;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/** One row of the console "Khiếu nại" queue: the appeal and the takedown it is against. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminModerationAppealResponse {
    private UUID id;
    private UUID takedownId;
    private ModeratedContentType contentType;
    private UUID contentId;
    private UUID userId;
    private String userName;
    private String userEmail;
    private String message;
    private ModerationAppealStatus status;
    private String decisionNote;
    private UUID reviewedBy;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;

    private TakedownReason reasonCode;
    private ModerationCategory category;
    /** What the author was told. */
    private String authorNote;
    /** The internal reason (operator note or what the automatic check decided). */
    private String internalReason;
    /** Null: an automatic takedown. */
    private UUID removedBy;
    private LocalDateTime removedAt;
    private LocalDateTime restoredAt;
    private boolean contentDeleted;
    private Map<String, Object> content;
}
