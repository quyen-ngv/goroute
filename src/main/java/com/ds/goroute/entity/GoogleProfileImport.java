package com.ds.goroute.entity;

import com.ds.goroute.type.GoogleProfileImportStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** One row of {@code google_profile_imports} (V322): the Google Maps profile of one account. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GoogleProfileImport {
    private UUID id;
    private UUID userId;
    private String profileUrl;
    private String contributorId;
    private String profileName;
    private Integer profileReviewCount;
    private GoogleProfileImportStatus status;
    private String error;
    private Boolean ownerConsent;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // Read with the row, not stored in it.
    private String username;
    private String userFullName;
    private String userAvatarUrl;
    private long itemCount;
    private long usableCount;
    private long queuedCount;
    private long doneCount;
    private long failedCount;
}
