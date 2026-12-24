package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * A person tagged on a check-in as having been there with the author ("Đi cùng", V315), or one
 * the author may tag (GET /v1/api/checkins/companion-candidates).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CheckinCompanionResponse {

    private UUID userId;
    private String fullName;
    private String username;
    private String avatarUrl;

    /** Candidates only: a member of the trip the check-in is filed under. Null on a post. */
    private Boolean tripMember;
}
