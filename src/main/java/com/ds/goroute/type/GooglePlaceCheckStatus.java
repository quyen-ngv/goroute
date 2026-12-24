package com.ds.goroute.type;

/** Outcome of comparing a place with Google ({@code google_place_checks.status}, V322). */
public enum GooglePlaceCheckStatus {
    CHANGED,
    SAME,
    /** Google no longer answers for the stored id. */
    NOT_FOUND,
    /** An operator keeps the place as it is until Google's record changes again. */
    IGNORED
}
