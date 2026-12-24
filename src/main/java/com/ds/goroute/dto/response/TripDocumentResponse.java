package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One trip document. There is no file URL: the file is read, decrypted, from
 * GET /v1/api/trips/{tripId}/documents/{id}/file with the caller's token.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripDocumentResponse {
    private UUID id;
    private UUID tripId;
    private String type;
    private String title;
    private String note;
    /** yyyy-MM-dd or null. */
    private String documentDate;
    /** HH:mm or null. */
    private String documentTime;
    private UUID activityId;
    private Integer dayNumber;
    private String visibility;
    private boolean code;
    private String contentType;
    private String fileName;
    private long sizeBytes;
    /** Who added it: id, full name and avatar only. */
    private UserResponse owner;
    /** The caller added it, so may change or remove it. */
    private boolean mine;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
