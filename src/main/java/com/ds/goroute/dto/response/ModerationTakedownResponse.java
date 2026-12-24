package com.ds.goroute.dto.response;

import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.TakedownReason;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * What the author of hidden content is shown (GET /v1/api/moderation/takedowns/{id}): the content,
 * the reason, and the appeal. Only the author can read it.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ModerationTakedownResponse {
    private UUID id;
    private ModeratedContentType contentType;
    private UUID contentId;
    private TakedownReason reasonCode;
    /** The operator's note to the author; null for an automatic takedown. */
    private String note;
    /** Hidden by an automatic check, not by a person. */
    private boolean automatic;
    private LocalDateTime removedAt;
    /** Visible again (restored by an operator, on appeal or otherwise). */
    private boolean restored;
    private LocalDateTime restoredAt;
    /** The content itself was deleted: it can neither come back nor be appealed. */
    private boolean contentDeleted;
    /** {title, text, imageUrl}, any of them absent. The image is the real one, not the placeholder. */
    private Map<String, Object> content;
    private ModerationAppealResponse appeal;
    /** MODERATION/APPEALS_ENABLED or a beta user. */
    private boolean appealsEnabled;
    /** Appeals are on, the content is still hidden and not deleted, and no appeal exists yet. */
    private boolean canAppeal;
}
