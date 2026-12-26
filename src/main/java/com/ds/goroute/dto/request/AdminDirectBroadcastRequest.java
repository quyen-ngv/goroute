package com.ds.goroute.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class AdminDirectBroadcastRequest extends AdminDirectBroadcastPreviewRequest {

    @NotBlank
    @Size(max = 4000)
    private String content;
}
