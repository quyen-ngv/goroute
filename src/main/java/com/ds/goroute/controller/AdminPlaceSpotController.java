package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.ApprovePlaceSpotRequest;
import com.ds.goroute.dto.request.RejectPlaceSpotRequest;
import com.ds.goroute.dto.response.AdminPlaceSpotResponse;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.service.place.PlaceSpotAdminService;
import com.ds.goroute.type.PlaceSpotKind;
import com.ds.goroute.type.PlaceSpotStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Console review of place spots (epic 09 S06). ROLE_ADMIN by the /v1/api/admin/** rule plus
 * {@code place-spots:get|update}.
 */
@Validated
@RestController
@RequestMapping("/v1/api/admin/place-spots")
@RequiredArgsConstructor
public class AdminPlaceSpotController extends BaseController {

    private final PlaceSpotAdminService service;

    /** PENDING oldest first, any other status (or none) newest first. */
    @GetMapping
    @PreAuthorize("@adminAuthorization.can(authentication,'place-spots','get')")
    public ResponseEntity<BaseResponse<PageResponse<AdminPlaceSpotResponse>>> list(
            @RequestParam(required = false) PlaceSpotStatus status,
            @RequestParam(required = false) PlaceSpotKind kind,
            @RequestParam(required = false) @Size(max = 120) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(PlaceSpotAdminService.MAX_PAGE_SIZE) int size) {
        return ResponseEntity.ok(ofSucceeded(service.list(status, kind, q, page, size)));
    }

    @GetMapping("/{spotId}")
    @PreAuthorize("@adminAuthorization.can(authentication,'place-spots','get')")
    public ResponseEntity<BaseResponse<AdminPlaceSpotResponse>> detail(@PathVariable UUID spotId) {
        return ResponseEntity.ok(ofSucceeded(service.detail(spotId)));
    }

    @PostMapping("/{spotId}/approve")
    @PreAuthorize("@adminAuthorization.can(authentication,'place-spots','update')")
    public ResponseEntity<BaseResponse<AdminPlaceSpotResponse>> approve(
            @CurrentUser UUID operatorId,
            @PathVariable UUID spotId,
            @Valid @RequestBody(required = false) ApprovePlaceSpotRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.approve(operatorId, spotId, request)));
    }

    @PostMapping("/{spotId}/merge")
    @PreAuthorize("@adminAuthorization.can(authentication,'place-spots','update')")
    public ResponseEntity<BaseResponse<AdminPlaceSpotResponse>> merge(
            @CurrentUser UUID operatorId,
            @PathVariable UUID spotId,
            @RequestParam UUID placeId) {
        return ResponseEntity.ok(ofSucceeded(service.merge(operatorId, spotId, placeId)));
    }

    @PostMapping("/{spotId}/reject")
    @PreAuthorize("@adminAuthorization.can(authentication,'place-spots','update')")
    public ResponseEntity<BaseResponse<AdminPlaceSpotResponse>> reject(
            @CurrentUser UUID operatorId,
            @PathVariable UUID spotId,
            @Valid @RequestBody(required = false) RejectPlaceSpotRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.reject(operatorId, spotId,
                request == null ? null : request.getReason())));
    }
}
