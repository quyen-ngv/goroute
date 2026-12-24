package com.ds.goroute.dto.response;

import com.ds.goroute.type.GoogleProfileImportStatus;
import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;
import java.util.UUID;

@Value
@Builder
public class GoogleProfileImportResponse {
    UUID id;
    UUID userId;
    String username;
    String userFullName;
    String userAvatarUrl;
    String profileUrl;
    String profileName;
    /** Reviews the profile says it has; {@code itemCount} is how many were read. */
    Integer profileReviewCount;
    GoogleProfileImportStatus status;
    String error;
    long itemCount;
    long usableCount;
    long queuedCount;
    long doneCount;
    long failedCount;
    LocalDateTime createdAt;
}
