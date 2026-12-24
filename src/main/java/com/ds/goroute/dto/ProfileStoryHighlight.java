package com.ds.goroute.dto;

import com.ds.goroute.annotations.ModeratedText;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The owner's own name and cover for one profile story highlight. Either may be null: the
 * app then shows the name or cover it derives from the check-ins.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProfileStoryHighlight {
    @ModeratedText(contentType = ModeratedContentType.USER_PROFILE, visibility = ModerationVisibility.PUBLIC)
    private String name;

    /** One of the owner's own check-in photos, as the app picked it; not checked here. */
    private String coverUrl;
}
