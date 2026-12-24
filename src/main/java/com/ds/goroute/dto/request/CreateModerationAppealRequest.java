package com.ds.goroute.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** An author's one appeal against a takedown (POST /v1/api/moderation/takedowns/{id}/appeal). */
@Data
public class CreateModerationAppealRequest {

    /** Why the author thinks the content should come back. Only moderators read it. */
    @NotBlank(message = "Please say why the content should be restored")
    @Size(max = 1000)
    private String message;
}
