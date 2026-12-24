package com.ds.goroute.entity;

import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationAppealStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** An author's one appeal against a takedown (V316 {@code moderation_appeals}). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ModerationAppeal {
    private UUID id;
    private UUID takedownId;
    private ModeratedContentType contentType;
    private UUID contentId;
    private UUID userId;
    private String message;
    private ModerationAppealStatus status;
    private String decisionNote;
    private UUID reviewedBy;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
