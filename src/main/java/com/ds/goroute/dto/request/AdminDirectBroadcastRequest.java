package com.ds.goroute.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AdminDirectBroadcastRequest {

    /** Account the message is sent from, as it appears in the recipients' inbox. */
    @NotBlank
    @Size(max = 100)
    private String senderUsername;

    @NotBlank
    @Size(max = 4000)
    private String content;
}
