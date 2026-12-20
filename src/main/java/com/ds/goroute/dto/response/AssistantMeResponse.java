package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Whether the caller may talk to Pengoo. What a question costs is in GET /me/ai-credits. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AssistantMeResponse {
    private boolean available;
    /** Pengoo may optimise trips for the caller (TRIP_OPTIMIZER.ENABLED, or beta). */
    private boolean optimizerAvailable;
    private String tier;
    private UUID botUserId;
    private String name;
    private String username;
    private String avatarUrl;
}
