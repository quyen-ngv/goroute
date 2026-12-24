package com.ds.goroute.dto.request;

import com.ds.goroute.type.TakedownReason;
import com.ds.goroute.type.ModerationCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** A console takedown of a post (POST /v1/api/admin/posts/{postId}/hide). */
@Data
public class HidePostRequest {

    /** Shown to the author, so it must say something they can act on. */
    @NotBlank(message = "A reason is required")
    @Size(max = 500)
    private String reason;

    /** Optional: only set when the takedown matches one of the standing policy groups. */
    private ModerationCategory category;
    /**
     * The reason the author is told (E10-S03.6). The console always sends one; older callers
     * get the one the category implies, or OTHER.
     */
    private TakedownReason reasonCode;
}
