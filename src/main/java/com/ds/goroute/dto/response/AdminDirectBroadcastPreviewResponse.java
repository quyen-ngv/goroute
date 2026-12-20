package com.ds.goroute.dto.response;

import lombok.Builder;
import lombok.Value;

import java.util.UUID;

@Value
@Builder
public class AdminDirectBroadcastPreviewResponse {
    UUID senderId;
    String senderUsername;
    String senderName;
    String senderAvatarUrl;
    int recipientCount;
}
