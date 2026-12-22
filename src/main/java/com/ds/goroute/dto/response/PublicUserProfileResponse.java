package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PublicUserProfileResponse {
    private UUID id;
    private String fullName;
    private String username;
    private String avatarUrl;
    private String bio;
    private Map<String, String> socialLinks;
    private Map<String, com.ds.goroute.dto.ProfileStoryHighlight> storyHighlights;
    private int tripCount;
    private int reviewCount;
    private int likeCount;
    private int cloneCount;
    private int contributionCount;
    private int hiddenGemContributionCount;
    private int followersCount;
    private int followingCount;
    /**
     * The check-ins GET /checkins/users/{userId} can list for this viewer: public, live and
     * not taken down for anyone else; every live one when the viewer is the profile's owner.
     */
    private long checkinCount;
    private UserRankProgressResponse rank;

    /** True when an operator has vouched for this account as a VietdeGuide. */
    private boolean guide;

    /** What the guide badge says, when the guide has a speciality worth naming. */
    private String guideTitle;

    /**
     * True while an operator runs this account (users.managed_by_admin). Nobody reads its
     * messages and it has no trips or contributions of its own, so the app leaves those out.
     */
    private boolean managedAccount;
    private boolean isFollowing;
    private boolean isFollowedBy;
}
