package com.ds.goroute.type;

/** Who sees a trip document (E02-S09). */
public enum TripDocumentVisibility {
    /** Only the person who added it (the default). */
    PRIVATE,
    /** Every accepted member of the trip. */
    TRIP
}
