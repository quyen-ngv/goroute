package com.ds.goroute.dto.response;

import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;

/** Progress of the background comparison; everything is empty before the first one since a restart. */
@Value
@Builder
public class GooglePlaceScanResponse {
    boolean running;
    int total;
    int checked;
    int changed;
    int notFound;
    int blocked;
    LocalDateTime startedAt;
    LocalDateTime finishedAt;
    /** Why it ended early; null when it ran to the end. */
    String stopReason;
}
