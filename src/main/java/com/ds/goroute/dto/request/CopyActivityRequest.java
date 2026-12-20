package com.ds.goroute.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** Copies an activity onto a day of the same trip. */
@Data
public class CopyActivityRequest {
    @NotNull
    @Min(1)
    @Max(400)
    private Integer toDayNumber;
}
