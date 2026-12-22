package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserProfileResponse {
    private UUID id;
    private String fullName;
    private String email;
    private String username;
    private String avatarUrl;
    private String bio;
    private Map<String, String> socialLinks;
    private Map<String, com.ds.goroute.dto.ProfileStoryHighlight> storyHighlights;
    private String defaultCurrency;
    private String defaultTravelMode;
    private String locationTracking;
    private LocalDateTime lastLoginAt;
    private String language;
    private String theme;
    private Boolean onboardingCompleted;
    private int tripCount;
    private int reviewCount;
    private int likeCount;
    private int cloneCount;
    private int contributionCount;
    private int hiddenGemContributionCount;
    private int followersCount;
    private int followingCount;
    /** Every check-in GET /checkins/users/{me} can list for the owner, private ones included. */
    private long checkinCount;
    private UserRankProgressResponse rank;

    /** True when an operator has vouched for this account as a VietdeGuide. */
    private boolean guide;

    /** What the guide badge says, when the guide has a speciality worth naming. */
    private String guideTitle;
}
