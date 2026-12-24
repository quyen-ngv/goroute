package com.ds.goroute.dto.request;

import com.ds.goroute.type.PlaceGroup;
import com.ds.goroute.type.PlaceSpotKind;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Operator corrections applied when a spot becomes a place; every field is optional. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApprovePlaceSpotRequest {

    @Size(min = 2, max = 120)
    private String name;

    private PlaceSpotKind kind;

    /** Default: the kind's group (ATTRACTIONS for every kind). */
    private PlaceGroup group;

    @DecimalMin("-90") @DecimalMax("90")
    private Double latitude;

    @DecimalMin("-180") @DecimalMax("180")
    private Double longitude;

    @Size(max = 500)
    private String address;
}
