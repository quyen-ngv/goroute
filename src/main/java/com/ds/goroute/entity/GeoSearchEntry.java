package com.ds.goroute.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One province or ward as the name search keeps it in memory (GeoMapper.findSearchEntries). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GeoSearchEntry {
    /** PROVINCE or WARD. */
    private String type;
    private String code;
    private String name;
    private String fullName;
    private String provinceName;
    private Double latitude;
    private Double longitude;
    private Double minLng;
    private Double minLat;
    private Double maxLng;
    private Double maxLat;
}
