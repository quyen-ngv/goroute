package com.ds.goroute.dto.response;

import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;

/** Progress of the current (or last) admin announcement; held in memory only. */
@Value
@Builder
public class AdminNotificationBroadcastStatusResponse {
    boolean running;
    String title;
    int total;
    /** Reached at least one device. */
    int sent;
    /** Has the notification in the app, but no device to push to. */
    int noDevice;
    int failed;
    LocalDateTime startedAt;
    LocalDateTime finishedAt;
    String lastError;
}
