package com.ds.goroute.type;

/** What a place spot (place_spot_submissions, V313) is: places Google Maps does not have. */
public enum PlaceSpotKind {
    /** Ngõ / hẻm. */
    ALLEY("Ngõ / hẻm"),
    /** Con đường / cung đường. */
    STREET("Con đường"),
    /** Khu vực; the only kind with a radius. */
    AREA("Khu vực"),
    /** Điểm ngắm cảnh. */
    VIEWPOINT("Điểm ngắm cảnh"),
    OTHER("Địa điểm");

    private final String categoryLabel;

    PlaceSpotKind(String categoryLabel) {
        this.categoryLabel = categoryLabel;
    }

    /** Written to places.category of the place an approval creates. */
    public String categoryLabel() {
        return categoryLabel;
    }

    /** Every kind becomes an ATTRACTIONS place unless the operator picks another group. */
    public PlaceGroup defaultGroup() {
        return PlaceGroup.ATTRACTIONS;
    }
}
