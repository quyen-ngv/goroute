package com.ds.goroute.type;

/** Lifecycle of a place spot. Only PENDING moves; every other value is final. */
public enum PlaceSpotStatus {
    PENDING,
    /** An operator approved it and a new place was created (place_id "goroute:spot:{id}"). */
    APPROVED,
    /** Attached to a place already in the catalogue. */
    MERGED,
    /** Refused; {@code rejection_reason} says why. */
    REJECTED,
    /** Withdrawn by its submitter while still pending. */
    CANCELLED
}
