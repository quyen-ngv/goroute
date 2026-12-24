package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.CreateAppFeedbackRequest;
import com.ds.goroute.dto.response.AppFeedbackResponse;
import com.ds.goroute.dto.response.AppFeedbackSettingsResponse;
import com.ds.goroute.service.feedback.AppFeedbackService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * In-app feedback and star rating (epic 01 S06). Signed-in users only (the authenticated
 * default of SecurityConfig): a guest's Settings row keeps opening the external form.
 */
@Validated
@RestController
@RequestMapping("/v1/api/app-feedback")
@RequiredArgsConstructor
public class AppFeedbackController extends BaseController {

    private final AppFeedbackService service;

    /** The effective form and prompt switches for this person, and the prompt thresholds. */
    @GetMapping("/settings")
    public ResponseEntity<BaseResponse<AppFeedbackSettingsResponse>> settings(@CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(service.settings(userId)));
    }

    @PostMapping
    public ResponseEntity<BaseResponse<AppFeedbackResponse>> submit(@CurrentUser UUID userId,
                                                                    @Valid @RequestBody CreateAppFeedbackRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ofSucceeded(service.submit(userId, request)));
    }
}
