package com.ds.goroute.controller;

import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.RemoveSavedPlacesRequest;
import com.ds.goroute.dto.request.SavePlaceRequest;
import com.ds.goroute.dto.request.SavedPlaceNoteRequest;
import com.ds.goroute.dto.response.RecentSavedPlaceResponse;
import com.ds.goroute.dto.response.SavedPlaceResponse;
import com.ds.goroute.dto.response.SavedItemsOverviewResponse;
import com.ds.goroute.service.SavedPlaceService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@Validated
@RequestMapping("/v1/api/saved-places")
@RequiredArgsConstructor
@Slf4j
public class SavedPlaceController {

    /** The app asks for 100 per page. */
    private static final int MAX_PAGE_SIZE = 100;

    private final SavedPlaceService savedPlaceService;

    @GetMapping
    public ResponseEntity<BaseResponse<List<SavedPlaceResponse>>> getSavedPlaces(
            Authentication authentication,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String itemType,
            @RequestParam(defaultValue = "0") @Min(0) Integer page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) Integer size) {
        UUID userId = currentUserId(authentication);
        List<SavedPlaceResponse> places = savedPlaceService.getSavedPlaces(userId, category, itemType, page, size);
        return ResponseEntity.ok(BaseResponse.ofSucceeded(places));
    }

    /**
     * Returns the current user's entire saved state in one request so clients
     * can render favourite controls without issuing a request per card.
     */
    @GetMapping("/overview")
    public ResponseEntity<BaseResponse<SavedItemsOverviewResponse>> getSavedItemsOverview(
            Authentication authentication) {
        UUID userId = currentUserId(authentication);
        return ResponseEntity.ok(BaseResponse.ofSucceeded(
                savedPlaceService.getSavedItemsOverview(userId)));
    }

    /**
     * Returns de-duplicated, place-like saved items for Home and place detail.
     * Categories from manual saves and mapped social-location jobs are retained.
     */
    @GetMapping("/recent")
    public ResponseEntity<BaseResponse<List<RecentSavedPlaceResponse>>> getRecentSavedPlaces(
            Authentication authentication) {
        UUID userId = currentUserId(authentication);
        return ResponseEntity.ok(BaseResponse.ofSucceeded(
                savedPlaceService.getRecentSavedPlaces(userId)));
    }

    @PostMapping
    public ResponseEntity<BaseResponse<SavedPlaceResponse>> savePlace(
            Authentication authentication,
            @Valid @RequestBody SavePlaceRequest request) {
        UUID userId = currentUserId(authentication);
        SavedPlaceResponse saved = savedPlaceService.savePlace(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(BaseResponse.ofSucceeded(saved));
    }

    @DeleteMapping("/{savedPlaceId}")
    public ResponseEntity<BaseResponse<Void>> unsavePlace(
            Authentication authentication,
            @PathVariable UUID savedPlaceId) {
        UUID userId = currentUserId(authentication);
        savedPlaceService.unsavePlace(userId, savedPlaceId);
        return ResponseEntity.ok(BaseResponse.ofSucceeded());
    }

    @PutMapping("/{savedPlaceId}/tags")
    public ResponseEntity<BaseResponse<SavedPlaceResponse>> updateTags(
            Authentication authentication,
            @PathVariable UUID savedPlaceId,
            @RequestBody List<String> tags) {
        UUID userId = currentUserId(authentication);
        SavedPlaceResponse updated = savedPlaceService.updateTags(userId, savedPlaceId, tags);
        return ResponseEntity.ok(BaseResponse.ofSucceeded(updated));
    }

    /**
     * Takes places off the saved list (or out of one category), whatever saves put them there:
     * one save per category, or a video the place was found in.
     */
    @PostMapping("/remove")
    public ResponseEntity<BaseResponse<Void>> removeFromList(
            Authentication authentication,
            @Valid @RequestBody RemoveSavedPlacesRequest request) {
        UUID userId = currentUserId(authentication);
        savedPlaceService.removeFromList(userId, request.getPlaceIds(), request.getCategory());
        return ResponseEntity.ok(BaseResponse.ofSucceeded());
    }

    @PutMapping("/places/{placeId}/visited")
    public ResponseEntity<BaseResponse<Void>> markVisited(
            Authentication authentication,
            @PathVariable @Size(max = 255) String placeId) {
        savedPlaceService.setVisited(currentUserId(authentication), placeId, true);
        return ResponseEntity.ok(BaseResponse.ofSucceeded());
    }

    @DeleteMapping("/places/{placeId}/visited")
    public ResponseEntity<BaseResponse<Void>> unmarkVisited(
            Authentication authentication,
            @PathVariable @Size(max = 255) String placeId) {
        savedPlaceService.setVisited(currentUserId(authentication), placeId, false);
        return ResponseEntity.ok(BaseResponse.ofSucceeded());
    }

    /** The user's own note on a saved place; an empty note takes it off. */
    @PutMapping("/places/{placeId}/note")
    public ResponseEntity<BaseResponse<Void>> setNote(
            Authentication authentication,
            @PathVariable @Size(max = 255) String placeId,
            @Valid @RequestBody SavedPlaceNoteRequest request) {
        savedPlaceService.setNote(currentUserId(authentication), placeId, request.getNote());
        return ResponseEntity.ok(BaseResponse.ofSucceeded());
    }

    private UUID currentUserId(Authentication authentication) {
        if (authentication == null || authentication.getPrincipal() == null) {
            throw new AuthenticationCredentialsNotFoundException("Authentication required");
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof UUID uuid) {
            return uuid;
        }
        return UUID.fromString(principal.toString());
    }
}
