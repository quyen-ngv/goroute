package com.ds.goroute.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * What the app attaches to a piece of feedback and shows the person as "Gửi kèm: …". Stored as
 * the {@code app_feedback.context} JSON object; the console reads it back through the same type.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class AppFeedbackContext {

    @Size(max = 32)
    private String appVersion;

    @Size(max = 16)
    private String buildNumber;

    /** {@code android}, {@code ios} or {@code other}. */
    @Size(max = 16)
    private String platform;

    @Size(max = 64)
    private String osVersion;

    @Size(max = 80)
    private String deviceModel;

    @Size(max = 16)
    private String locale;

    /** The route the person was on when the sheet opened ("/profile/settings"). */
    @Size(max = 200)
    private String screen;
}
