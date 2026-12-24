package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.AddGoogleProfileAnswerRequest;
import com.ds.goroute.dto.request.RunGoogleProfileImportRequest;
import com.ds.goroute.dto.request.StartGoogleProfileImportRequest;
import com.ds.goroute.dto.response.GoogleProfileImportItemResponse;
import com.ds.goroute.dto.response.GoogleProfileImportResponse;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.service.google.GoogleProfileImportService;
import com.ds.goroute.type.GoogleProfileItemKind;
import com.ds.goroute.type.GoogleProfileItemStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Console page "Nhập review Google Maps" (epic 09): a Google profile's reviews as check-ins of one account. */
@Validated
@RestController
@RequestMapping("/v1/api/admin/google-profile-imports")
@RequiredArgsConstructor
public class AdminGoogleProfileImportController extends BaseController {

    private final GoogleProfileImportService service;

    @GetMapping
    @PreAuthorize("@adminAuthorization.can(authentication,'google-profile-imports','get')")
    public ResponseEntity<BaseResponse<PageResponse<GoogleProfileImportResponse>>> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(GoogleProfileImportService.MAX_PAGE_SIZE) int size) {
        return ResponseEntity.ok(ofSucceeded(service.list(page, size)));
    }

    /** Opens (or reopens) the account's import; with a link the profile is read in the background. */
    @PostMapping
    @PreAuthorize("@adminAuthorization.can(authentication,'google-profile-imports','create')")
    public ResponseEntity<BaseResponse<GoogleProfileImportResponse>> start(
            @CurrentUser UUID adminId, @Valid @RequestBody StartGoogleProfileImportRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.start(adminId, request)));
    }

    @GetMapping("/{importId}")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-profile-imports','get')")
    public ResponseEntity<BaseResponse<GoogleProfileImportResponse>> detail(@PathVariable UUID importId) {
        return ResponseEntity.ok(ofSucceeded(service.detail(importId)));
    }

    @DeleteMapping("/{importId}")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-profile-imports','delete')")
    public ResponseEntity<BaseResponse<Void>> delete(@PathVariable UUID importId) {
        service.delete(importId);
        return ResponseEntity.ok(ofSucceeded(null));
    }

    @PostMapping("/{importId}/answers")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-profile-imports','create')")
    public ResponseEntity<BaseResponse<GoogleProfileImportResponse>> addAnswer(
            @PathVariable UUID importId, @Valid @RequestBody AddGoogleProfileAnswerRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.addAnswer(importId, request.getAnswer())));
    }

    /** @param usable true hides the reviews the rules left out, false shows only those */
    @GetMapping("/{importId}/items")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-profile-imports','get')")
    public ResponseEntity<BaseResponse<PageResponse<GoogleProfileImportItemResponse>>> items(
            @PathVariable UUID importId,
            @RequestParam(required = false) GoogleProfileItemKind kind,
            @RequestParam(required = false) GoogleProfileItemStatus status,
            @RequestParam(required = false) Boolean usable,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "100") @Min(1) @Max(GoogleProfileImportService.MAX_PAGE_SIZE) int size) {
        return ResponseEntity.ok(ofSucceeded(service.items(importId, kind, status, usable, page, size)));
    }

    @PostMapping("/{importId}/run")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-profile-imports','create')")
    public ResponseEntity<BaseResponse<GoogleProfileImportResponse>> run(
            @CurrentUser UUID adminId, @PathVariable UUID importId,
            @Valid @RequestBody RunGoogleProfileImportRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.run(adminId, importId, request.getItemIds())));
    }

    @PostMapping("/{importId}/stop")
    @PreAuthorize("@adminAuthorization.can(authentication,'google-profile-imports','create')")
    public ResponseEntity<BaseResponse<GoogleProfileImportResponse>> stop(@PathVariable UUID importId) {
        return ResponseEntity.ok(ofSucceeded(service.stop(importId)));
    }
}
