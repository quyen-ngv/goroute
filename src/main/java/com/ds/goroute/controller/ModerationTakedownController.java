package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.CreateModerationAppealRequest;
import com.ds.goroute.dto.response.ModerationTakedownResponse;
import com.ds.goroute.service.ModerationAppealService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * The author's side of a takedown (E10-S03.6): what was hidden, why, and the one appeal.
 * The notification "Nội dung của bạn đã bị ẩn" opens this. Hidden images are served unmasked
 * under this path (HiddenImageResponseConfig) because only the author can read it.
 */
@RestController
@RequestMapping("/v1/api/moderation/takedowns")
@RequiredArgsConstructor
public class ModerationTakedownController extends BaseController {

    private final ModerationAppealService appealService;

    @GetMapping("/{takedownId}")
    public ResponseEntity<BaseResponse<ModerationTakedownResponse>> takedown(
            @PathVariable UUID takedownId,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(appealService.takedownForAuthor(userId, takedownId)));
    }

    @PostMapping("/{takedownId}/appeal")
    public ResponseEntity<BaseResponse<ModerationTakedownResponse>> appeal(
            @PathVariable UUID takedownId,
            @Valid @RequestBody CreateModerationAppealRequest request,
            @CurrentUser UUID userId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ofSucceeded(appealService.appeal(userId, takedownId, request)));
    }
}
