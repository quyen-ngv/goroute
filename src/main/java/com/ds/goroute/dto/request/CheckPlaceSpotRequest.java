package com.ds.goroute.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** POST /v1/api/place-spots/check: what is already around a pin before a spot is sent. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CheckPlaceSpotRequest {

    @NotNull
    @DecimalMin("-90") @DecimalMax("90")
    private Double latitude;

    @NotNull
    @DecimalMin("-180") @DecimalMax("180")
    private Double longitude;

    /** Optional; nearby places whose name looks like it are listed first. */
    @Size(max = 120)
    private String name;
}
