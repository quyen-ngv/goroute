package com.ds.goroute.dto.response;

import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;

/** Progress of the current (or last) admin direct-message broadcast; held in memory only. */
@Value
@Builder
public class AdminDirectBroadcastStatusResponse {
    boolean running;
    String senderUsername;
    String senderName;
    String content;
    int total;
    int sent;
    int failed;
    LocalDateTime startedAt;
    LocalDateTime finishedAt;
    String lastError;
}
