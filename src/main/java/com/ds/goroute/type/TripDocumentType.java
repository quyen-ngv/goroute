package com.ds.goroute.type;

/** What a trip document is (E02-S09); the app shows an icon and a label for each. */
public enum TripDocumentType {
    FLIGHT,
    TRAIN_BUS,
    HOTEL,
    ATTRACTION_TICKET,
    VISA,
    INSURANCE,
    /** Passport or national ID card copy: always private to the person who added it. */
    ID_DOCUMENT,
    OTHER
}
