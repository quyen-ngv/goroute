package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** After a backup took its activity's place: the activity as it is now, and the item holding the former place. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripWishlistPromotionResponse {
    private ActivityResponse activity;
    private TripWishlistItemResponse backup;
}
