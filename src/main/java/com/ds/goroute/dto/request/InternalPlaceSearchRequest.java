package com.ds.goroute.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** Scrape worker request: find a place by free text in the catalogue, then on Google Maps, then through Mapbox. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InternalPlaceSearchRequest {

    @NotBlank
    @Size(max = 300)
    private String query;

    /** The place's own name, without the area hints in {@code query}; matched against the catalogue. */
    @Size(max = 300)
    private String name;

    @NotNull
    @Min(1)
    @Max(10)
    private Integer limit;

    /**
     * The city and region the source places the spot in ("Đà Lạt", "Lâm Đồng"). With them, a
     * catalogue place counts only when its address is in one of them: a chain's branch in
     * another city is not the place meant.
     */
    @Size(max = 5)
    private List<@Size(max = 120) String> areaHints;

    /**
     * The street address the source shows for the spot ("27/44 Yersin"). A found place on another
     * street is not the place meant; one at the same house number is, under a slightly other name.
     */
    @Size(max = 300)
    private String address;

    /** Other names the source uses for the spot; a found place may carry any of them. */
    @Size(max = 5)
    private List<@Size(max = 300) String> aliases;

    /** Asks the map provider straight away: a retry after the catalogue's answer did not convince. */
    private Boolean skipCatalog;
}
