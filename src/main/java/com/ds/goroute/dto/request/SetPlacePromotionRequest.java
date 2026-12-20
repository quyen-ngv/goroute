package com.ds.goroute.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Promotes a place in its area's trending list, counted from the moment of the call. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SetPlacePromotionRequest {

    @NotNull(message = "days is required")
    @Min(1)
    @Max(365)
    private Integer days;

    /** Order among the promoted places of one area, highest first; 0 when not sent. */
    @Min(0)
    @Max(100)
    private Integer priority;
}
