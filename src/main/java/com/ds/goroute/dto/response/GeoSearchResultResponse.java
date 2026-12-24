package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** GET /v1/api/public/geo/search: a province or ward matched by name. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GeoSearchResultResponse {
    /** PROVINCE or WARD. */
    private String type;
    private String code;
    private String name;
    /** "Phường Hoàn Kiếm, Hà Nội" for a ward; the province's full name for a province. */
    private String fullName;
    private String provinceName;
    private Double latitude;
    private Double longitude;
    /** [minLng, minLat, maxLng, maxLat]. */
    private List<Double> bbox;
}
