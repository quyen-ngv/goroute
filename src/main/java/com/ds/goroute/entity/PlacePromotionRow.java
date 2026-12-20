package com.ds.goroute.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** A place's promotion (V302): {@code promotedUntil} is null when the place is not promoted now. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PlacePromotionRow {
    private UUID placeId;
    private String name;
    private String address;
    private LocalDateTime promotedUntil;
    private int priority;
}
