package com.ds.goroute.dto.request;

import com.ds.goroute.type.ModerationAppealStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** An operator's answer to an appeal (POST /v1/api/admin/moderation/appeals/{id}/decide). */
@Data
public class DecideModerationAppealRequest {

    /** RESTORED brings the content back; UPHELD keeps it hidden and needs a note. */
    @NotNull(message = "A decision is required")
    private ModerationAppealStatus status;

    /** Shown to the author with the outcome; required when the content stays hidden. */
    @Size(max = 1000)
    private String note;
}
