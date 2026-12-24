package com.ds.goroute.entity;

import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationCategory;
import com.ds.goroute.type.TakedownReason;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A takedown hides content everywhere it is public; it never deletes the row, because
 * appeals and escalations need the original.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContentTakedown {
    private UUID id;
    private ModeratedContentType contentType;
    private UUID contentId;
    private UUID ownerId;
    private ModerationCategory category;
    /** Internal reason: the operator note, or what the automatic check decided. */
    private String reason;
    /** What the author is told (V316). Derived from the category when not chosen. */
    private TakedownReason reasonCode;
    /** The operator's note shown to the author; null for an automatic takedown. */
    private String authorNote;
    /** JSON {title, text, imageUrl}: what the author sees on the takedown screen. */
    private String contentSnapshot;
    /** The content row was deleted, so the takedown cannot be restored or appealed. */
    private Boolean contentDeleted;
    private UUID removedBy;
    private LocalDateTime removedAt;
    private UUID restoredBy;
    private LocalDateTime restoredAt;
}
