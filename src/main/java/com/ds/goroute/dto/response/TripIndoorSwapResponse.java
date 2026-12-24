package com.ds.goroute.dto.response;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** One outdoor stop of a trip day with the indoor places near it that could take its slot. */
public record TripIndoorSwapResponse(UUID activityId,
                                     String activityName,
                                     LocalTime startTime,
                                     List<IndoorPlace> places) {

    /** What a suggestion card shows; {@code distanceKm} is from the outdoor stop. */
    public record IndoorPlace(UUID id,
                              String name,
                              String address,
                              String photoUrl,
                              BigDecimal rating,
                              Integer reviewCount,
                              Double distanceKm,
                              List<String> subTypes) {
    }
}
