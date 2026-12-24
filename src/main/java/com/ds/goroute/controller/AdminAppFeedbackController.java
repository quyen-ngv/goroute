package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.UpdateAppFeedbackRequest;
import com.ds.goroute.dto.response.AdminAppFeedbackResponse;
import com.ds.goroute.dto.response.AppFeedbackSummaryResponse;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.service.feedback.AppFeedbackAdminService;
import com.ds.goroute.type.AppFeedbackStatus;
import com.ds.goroute.type.AppFeedbackTag;
import com.ds.goroute.type.AppFeedbackType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Console page "Góp ý người dùng" (epic 01 S06). ROLE_ADMIN by the /v1/api/admin/** rule plus
 * {@code app-feedback:get|update}.
 */
@Validated
@RestController
@RequestMapping("/v1/api/admin/app-feedback")
@RequiredArgsConstructor
public class AdminAppFeedbackController extends BaseController {

    private final AppFeedbackAdminService service;

    /** Newest first; {@code from}/{@code to} are ISO dates, both days included. */
    @GetMapping
    @PreAuthorize("@adminAuthorization.can(authentication,'app-feedback','get')")
    public ResponseEntity<BaseResponse<PageResponse<AdminAppFeedbackResponse>>> list(
            @RequestParam(required = false) AppFeedbackType type,
            @RequestParam(required = false) @Min(1) @Max(5) Integer rating,
            @RequestParam(required = false) AppFeedbackTag tag,
            @RequestParam(required = false) AppFeedbackStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(AppFeedbackAdminService.MAX_PAGE_SIZE) int size) {
        return ResponseEntity.ok(ofSucceeded(service.list(type, rating, tag, status, from, to, page, size)));
    }

    @GetMapping("/summary")
    @PreAuthorize("@adminAuthorization.can(authentication,'app-feedback','get')")
    public ResponseEntity<BaseResponse<AppFeedbackSummaryResponse>> summary(
            @RequestParam(defaultValue = "30") @Min(1) @Max(AppFeedbackAdminService.MAX_SUMMARY_DAYS) int days) {
        return ResponseEntity.ok(ofSucceeded(service.summary(days)));
    }

    @GetMapping("/{feedbackId}")
    @PreAuthorize("@adminAuthorization.can(authentication,'app-feedback','get')")
    public ResponseEntity<BaseResponse<AdminAppFeedbackResponse>> detail(@PathVariable UUID feedbackId) {
        return ResponseEntity.ok(ofSucceeded(service.detail(feedbackId)));
    }

    @PatchMapping("/{feedbackId}")
    @PreAuthorize("@adminAuthorization.can(authentication,'app-feedback','update')")
    public ResponseEntity<BaseResponse<AdminAppFeedbackResponse>> update(
            @CurrentUser UUID operatorId,
            @PathVariable UUID feedbackId,
            @Valid @RequestBody UpdateAppFeedbackRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.update(feedbackId, request, operatorId)));
    }
}
