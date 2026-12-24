package com.ds.goroute.dto.request;

import com.ds.goroute.type.TakedownReason;
import com.ds.goroute.type.ModerationFlagStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ResolveModerationFlagRequest {

    /** KEPT, REMOVED or ESCALATED. KEPT is recorded as a false-positive signal. */
    @NotNull(message = "A decision is required")
    private ModerationFlagStatus status;

    @Size(max = 1000)
    private String note;
    /**
     * The reason the author is told (E10-S03.6). The console always sends one; older callers
     * get the one the category implies, or OTHER.
     */
    private TakedownReason reasonCode;
}
