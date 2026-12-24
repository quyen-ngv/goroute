package com.ds.goroute.dto.request;

import com.ds.goroute.type.PlaceGroup;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

@Data
public class StartGooglePlaceScanRequest {

    @Min(1)
    @Max(1000)
    private int limit = 100;

    /** Null compares every group. */
    private PlaceGroup placeGroup;
}
