package com.ds.goroute.dto.request;

import com.ds.goroute.annotations.ModeratedText;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.ds.goroute.dto.ProfileStoryHighlight;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateProfileRequest {
    @Size(max = 255)
    @ModeratedText(contentType = ModeratedContentType.USER_PROFILE, visibility = ModerationVisibility.PUBLIC)
    private String fullName;

    @Size(max = 50)
    private String username;

    @Size(max = 280)
    @ModeratedText(contentType = ModeratedContentType.USER_PROFILE, visibility = ModerationVisibility.PUBLIC)
    private String bio;

    private Map<String, String> socialLinks;

    /**
     * The whole set of renamed/re-covered story highlights, keyed by highlight key;
     * replaces what was stored. An entry with neither field set is dropped.
     */
    private Map<String, ProfileStoryHighlight> storyHighlights;

    private Boolean completeOnboarding;
}
