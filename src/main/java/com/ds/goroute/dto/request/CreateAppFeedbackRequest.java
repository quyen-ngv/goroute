package com.ds.goroute.dto.request;

import com.ds.goroute.type.AppFeedbackSource;
import com.ds.goroute.type.AppFeedbackTag;
import com.ds.goroute.type.AppFeedbackType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * POST /v1/api/app-feedback (epic 01 S06). Private: only operators read it, so the text is not
 * run through the content filter (MODERATION/STRICTNESS_PRIVATE is OFF) and a complaint written
 * in strong words still arrives.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateAppFeedbackRequest {

    @NotNull
    private AppFeedbackType type;

    /** Required for RATING, optional otherwise. */
    @Min(1) @Max(5)
    private Integer rating;

    @Size(max = 14)
    private List<AppFeedbackTag> tags;

    @Size(max = 2000)
    private String message;

    /** Storage URLs from /v1/api/media uploads only; anything else is dropped. */
    @Size(max = 3)
    private List<String> screenshots;

    @Valid
    private AppFeedbackContext context;

    private Boolean contactAllowed;

    /** SETTINGS when missing. */
    private AppFeedbackSource source;
}
