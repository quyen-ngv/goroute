package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.ApplyGooglePlaceChecksRequest;
import com.ds.goroute.dto.request.StartGooglePlaceScanRequest;
import com.ds.goroute.dto.response.GooglePlaceApplyResponse;
import com.ds.goroute.dto.response.GooglePlaceCheckResponse;
import com.ds.goroute.dto.response.GooglePlaceScanResponse;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.service.google.GooglePlaceCheckService;
import com.ds.goroute.type.GooglePlaceCheckStatus;
import com.ds.goroute.type.PlaceEditField;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

/** Console page "Đồng bộ Google Maps" (epic 09): compare places with Google, accept field by field. */
@Validated
@RestController
@RequestMapping("/v1/api/admin/google-place-checks")
@RequiredArgsConstructor
public class AdminGooglePlaceCheckController extends BaseController {

    private final GooglePlaceCheckService service;

    @GetMapping
    @PreAuthorize("@adminAuthorization.can(authentication,'google-place-checks','get')")
    public ResponseEntity<BaseResponse<PageResponse<GooglePlaceCheckResponse>>> list(
            @RequestParam(required = false) GooglePlaceCheckStatus status,
            @RequestParam(required = false) PlaceEditField field,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(GooglePlaceCheckService.MAX_PAGE_SIZE) int size) {
        return ResponseEntity.ok(ofSucceeded(service.list(status, field, page, size)));
    }

    /** Asks Google now; changes nothing on the place. */
    @PostMapping("/{placeId}/check")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-place-checks','update')")
    public ResponseEntity<BaseResponse<GooglePlaceCheckResponse>> check(@PathVariable UUID placeId) {
        return ResponseEntity.ok(ofSucceeded(service.check(placeId)));
    }

    @PostMapping("/{placeId}/ignore")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-place-checks','update')")
    public ResponseEntity<BaseResponse<Void>> ignore(@PathVariable UUID placeId) {
        service.ignore(placeId);
        return ResponseEntity.ok(ofSucceeded(null));
    }

    @PostMapping("/apply")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-place-checks','update')")
    public ResponseEntity<BaseResponse<GooglePlaceApplyResponse>> apply(
            @CurrentUser UUID adminId, @Valid @RequestBody ApplyGooglePlaceChecksRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.apply(adminId, request)));
    }

    @GetMapping("/scan")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-place-checks','get')")
    public ResponseEntity<BaseResponse<GooglePlaceScanResponse>> scanStatus() {
        return ResponseEntity.ok(ofSucceeded(service.scanStatus()));
    }

    @PostMapping("/scan")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-place-checks','update')")
    public ResponseEntity<BaseResponse<GooglePlaceScanResponse>> startScan(
            @CurrentUser UUID adminId, @Valid @RequestBody StartGooglePlaceScanRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.startScan(adminId, request)));
    }

    @PostMapping("/scan/stop")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-place-checks','update')")
    public ResponseEntity<BaseResponse<GooglePlaceScanResponse>> stopScan() {
        return ResponseEntity.ok(ofSucceeded(service.stopScan()));
    }
}
