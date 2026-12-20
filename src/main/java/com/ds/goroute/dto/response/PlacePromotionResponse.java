package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** A place's promotion as the console reads it; {@code promoted} is false once it has ended. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlacePromotionResponse {
    private UUID placeId;
    private String name;
    private String address;
    private boolean promoted;
    /** Server time (UTC), null when not promoted. */
    private LocalDateTime promotedUntil;
    private int priority;
}
