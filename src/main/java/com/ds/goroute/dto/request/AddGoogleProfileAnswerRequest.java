package com.ds.goroute.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** One review-list answer taken out of the operator's HAR file, as Google sent it. */
@Data
public class AddGoogleProfileAnswerRequest {

    @NotBlank
    @Size(max = 10_000_000)
    private String answer;
}
