package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.AdminDirectBroadcastPreviewRequest;
import com.ds.goroute.dto.request.AdminDirectBroadcastRequest;
import com.ds.goroute.dto.response.AdminDirectBroadcastPreviewResponse;
import com.ds.goroute.dto.response.AdminDirectBroadcastStatusResponse;
import com.ds.goroute.service.AdminDirectBroadcastService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Console "Nhắn tin hàng loạt": one direct message from an account to a chosen group. */
@RestController
@RequestMapping("/v1/api/admin/direct-broadcasts")
@RequiredArgsConstructor
public class AdminDirectBroadcastController extends BaseController {

    private final AdminDirectBroadcastService service;

    @PostMapping("/preview")
    @PreAuthorize("@adminAuthorization.can(authentication,'notifications','get')")
    public ResponseEntity<BaseResponse<AdminDirectBroadcastPreviewResponse>> preview(
            @Valid @RequestBody AdminDirectBroadcastPreviewRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.preview(request)));
    }

    @PostMapping
    @PreAuthorize("@adminAuthorization.can(authentication,'notifications','create')")
    public ResponseEntity<BaseResponse<AdminDirectBroadcastStatusResponse>> start(
            @CurrentUser UUID adminUserId, @Valid @RequestBody AdminDirectBroadcastRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.start(adminUserId, request)));
    }

    @GetMapping("/status")
    @PreAuthorize("@adminAuthorization.can(authentication,'notifications','get')")
    public ResponseEntity<BaseResponse<AdminDirectBroadcastStatusResponse>> status() {
        return ResponseEntity.ok(ofSucceeded(service.status()));
    }
}
