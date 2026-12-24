package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.response.PublicPage;
import com.ds.goroute.dto.response.TripInviteAcceptedResponse;
import com.ds.goroute.dto.response.TripInviteLinkResponse;
import com.ds.goroute.dto.response.TripInvitePreviewResponse;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.service.PublicPageService;
import com.ds.goroute.service.TripInviteLinkService;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The invite link of a trip: the owner's side, the preview, joining, and the web page it opens. */
@RestController
@Validated
@RequiredArgsConstructor
public class TripInviteLinkController extends BaseController {

    static final int MAX_TOKEN_LENGTH = 64;

    private final TripInviteLinkService inviteLinks;
    private final PublicPageService publicPages;

    @PostMapping("/v1/api/trips/{tripId}/invite-link")
    public ResponseEntity<BaseResponse<TripInviteLinkResponse>> getOrCreate(
            @PathVariable UUID tripId,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(inviteLinks.getOrCreate(tripId, userId)));
    }

    @DeleteMapping("/v1/api/trips/{tripId}/invite-link")
    public ResponseEntity<BaseResponse<Void>> revoke(
            @PathVariable UUID tripId,
            @CurrentUser UUID userId) {
        inviteLinks.revoke(tripId, userId);
        return ResponseEntity.ok(ofSucceeded(null));
    }

    @GetMapping("/v1/api/public/trip-invites/{token}")
    public ResponseEntity<BaseResponse<TripInvitePreviewResponse>> preview(
            @PathVariable @Size(min = 1, max = MAX_TOKEN_LENGTH) String token,
            @CurrentUser(required = false) UUID viewerId) {
        return ResponseEntity.ok(ofSucceeded(inviteLinks.preview(token, viewerId)
                .orElseThrow(() -> new BusinessException(
                        ErrorConstant.NOT_FOUND, "This invite link is no longer valid"))));
    }

    @PostMapping("/v1/api/trip-invites/{token}/accept")
    public ResponseEntity<BaseResponse<TripInviteAcceptedResponse>> accept(
            @PathVariable @Size(min = 1, max = MAX_TOKEN_LENGTH) String token,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(inviteLinks.accept(token, userId)));
    }

    /** What a browser shows when the app is not installed. A dead link still gets a page, with 404. */
    @GetMapping(value = "/j/{token}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> page(
            @PathVariable @Size(min = 1, max = MAX_TOKEN_LENGTH) String token,
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        PublicPage page = publicPages.tripInvitePage(token, PublicProfileController.prefersVietnamese(acceptLanguage));
        return ResponseEntity.status(page.found() ? HttpStatus.OK : HttpStatus.NOT_FOUND)
                .contentType(MediaType.TEXT_HTML)
                .body(page.html());
    }
}
