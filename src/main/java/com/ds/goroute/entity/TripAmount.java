package com.ds.goroute.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

/** Projection for one "total per trip" row of a grouped query, the money twin of {@link TripCount}. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TripAmount {
    private UUID tripId;
    private BigDecimal total;
}
