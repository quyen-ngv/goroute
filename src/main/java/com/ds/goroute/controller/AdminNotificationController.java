package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.AdminBroadcastNotificationRequest;
import com.ds.goroute.dto.request.AdminNotificationAudienceRequest;
import com.ds.goroute.dto.response.AdminNotificationAudienceResponse;
import com.ds.goroute.dto.response.AdminNotificationBroadcastStatusResponse;
import com.ds.goroute.dto.response.AdminNotificationHistoryResponse;
import com.ds.goroute.dto.response.AdminNotificationRecipientResponse;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.service.AdminNotificationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Admin announcements from the console.
 *
 * <p>Preview and send take the same audience payload on purpose: the number the operator
 * approved is produced by the same query that later resolves the recipients.
 */
@RestController
@RequestMapping("/v1/api/admin/notifications")
@RequiredArgsConstructor
@Validated
@Slf4j
public class AdminNotificationController extends BaseController {

    private static final int MAX_PAGE_SIZE = 100;

    private final AdminNotificationService adminNotificationService;

    @PostMapping("/audience/preview")
    @PreAuthorize("@adminAuthorization.can(authentication,'notifications','get')")
    public ResponseEntity<BaseResponse<AdminNotificationAudienceResponse>> previewAudience(
            @Valid @RequestBody AdminNotificationAudienceRequest request,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int sampleSize) {
        return ResponseEntity.ok(ofSucceeded(adminNotificationService.previewAudience(request, sampleSize)));
    }

    @PostMapping("/broadcast")
    @PreAuthorize("@adminAuthorization.can(authentication,'notifications','create')")
    public ResponseEntity<BaseResponse<AdminNotificationBroadcastStatusResponse>> broadcast(
            @CurrentUser UUID adminUserId,
            @Valid @RequestBody AdminBroadcastNotificationRequest request) {
        log.info("Admin {} sending announcement '{}' to audience {}",
                adminUserId, request.getTitle(), request.getAudience().getAudience());
        return ResponseEntity.ok(ofSucceeded(adminNotificationService.broadcast(request)));
    }

    @GetMapping("/broadcast/status")
    @PreAuthorize("@adminAuthorization.can(authentication,'notifications','get')")
    public ResponseEntity<BaseResponse<AdminNotificationBroadcastStatusResponse>> broadcastStatus() {
        return ResponseEntity.ok(ofSucceeded(adminNotificationService.broadcastStatus()));
    }

    @GetMapping("/recipients")
    @PreAuthorize("@adminAuthorization.can(authentication,'notifications','get')")
    public ResponseEntity<BaseResponse<PageResponse<AdminNotificationRecipientResponse>>> recipients(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return ResponseEntity.ok(ofSucceeded(adminNotificationService.searchRecipients(search, page, size)));
    }

    /** Columns a sent-history row may be ordered by; anything else falls back to newest batch first. */
    private static final java.util.Set<String> HISTORY_SORT_FIELDS =
            java.util.Set.of("title", "sentAt", "recipientCount", "readCount");

    @GetMapping("/history")
    @PreAuthorize("@adminAuthorization.can(authentication,'notifications','get')")
    public ResponseEntity<BaseResponse<PageResponse<AdminNotificationHistoryResponse>>> history(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return ResponseEntity.ok(ofSucceeded(adminNotificationService.history(search,
                com.ds.goroute.utils.AdminListSort.field(sort, HISTORY_SORT_FIELDS),
                com.ds.goroute.utils.AdminListSort.descending(direction), page, size)));
    }
}
