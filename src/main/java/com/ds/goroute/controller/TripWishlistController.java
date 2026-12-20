package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.request.CreateTripWishlistItemRequest;
import com.ds.goroute.dto.request.UpdateTripWishlistItemRequest;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.response.TripWishlistItemResponse;
import com.ds.goroute.dto.response.TripWishlistPromotionResponse;
import com.ds.goroute.service.TripWishlistService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** A trip's wish list and the backup options of its activities (epic 02, S08). */
@RestController
@RequestMapping("/v1/api/trips/{tripId}/wishlist")
@RequiredArgsConstructor
public class TripWishlistController extends BaseController {

    private final TripWishlistService tripWishlistService;

    @GetMapping
    public ResponseEntity<BaseResponse<List<TripWishlistItemResponse>>> list(
            @PathVariable UUID tripId,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(tripWishlistService.list(tripId, userId)));
    }

    @PostMapping
    public ResponseEntity<BaseResponse<TripWishlistItemResponse>> add(
            @PathVariable UUID tripId,
            @Valid @RequestBody CreateTripWishlistItemRequest request,
            @CurrentUser UUID userId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ofSucceeded(tripWishlistService.add(tripId, request, userId)));
    }

    @PatchMapping("/{itemId}")
    public ResponseEntity<BaseResponse<TripWishlistItemResponse>> update(
            @PathVariable UUID tripId,
            @PathVariable UUID itemId,
            @Valid @RequestBody UpdateTripWishlistItemRequest request,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(tripWishlistService.update(tripId, itemId, request, userId)));
    }

    @DeleteMapping("/{itemId}")
    public ResponseEntity<BaseResponse<Void>> delete(
            @PathVariable UUID tripId,
            @PathVariable UUID itemId,
            @CurrentUser UUID userId) {
        tripWishlistService.delete(tripId, itemId, userId);
        return ResponseEntity.ok(ofSucceeded(null));
    }

    /** The backup takes its activity's place; the former place becomes the backup. */
    @PostMapping("/{itemId}/promote")
    public ResponseEntity<BaseResponse<TripWishlistPromotionResponse>> promote(
            @PathVariable UUID tripId,
            @PathVariable UUID itemId,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(tripWishlistService.promote(tripId, itemId, userId)));
    }
}
