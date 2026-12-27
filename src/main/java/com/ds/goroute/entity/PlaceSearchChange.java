package com.ds.goroute.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** One row of {@code place_search_changes}: this place changed and the search index has not read it yet. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PlaceSearchChange {
    private Long id;
    private UUID placeId;
}
