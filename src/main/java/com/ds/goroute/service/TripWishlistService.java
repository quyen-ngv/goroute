package com.ds.goroute.service;

import com.ds.goroute.dto.request.CreateTripWishlistItemRequest;
import com.ds.goroute.dto.request.UpdateTripWishlistItemRequest;
import com.ds.goroute.dto.response.TripWishlistItemResponse;
import com.ds.goroute.dto.response.TripWishlistPromotionResponse;

import java.util.List;
import java.util.UUID;

/** A trip's wish list and the backup options of its activities (epic 02, S08). */
public interface TripWishlistService {

    List<TripWishlistItemResponse> list(UUID tripId, UUID userId);

    TripWishlistItemResponse add(UUID tripId, CreateTripWishlistItemRequest request, UUID userId);

    TripWishlistItemResponse update(UUID tripId, UUID itemId, UpdateTripWishlistItemRequest request, UUID userId);

    void delete(UUID tripId, UUID itemId, UUID userId);

    /** The backup takes its activity's place (same day and time); the former place becomes the backup. */
    TripWishlistPromotionResponse promote(UUID tripId, UUID itemId, UUID userId);
}
