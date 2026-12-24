package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.CheckPlaceSpotRequest;
import com.ds.goroute.dto.request.CreatePlaceSpotRequest;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.dto.response.PlaceSpotCheckResponse;
import com.ds.goroute.dto.response.PlaceSpotResponse;
import com.ds.goroute.service.place.PlaceSpotService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

/** Place spots from the app (epic 09 S06): places Google Maps does not have. Signed-in users only. */
@Validated
@RestController
@RequestMapping("/v1/api/place-spots")
@RequiredArgsConstructor
public class PlaceSpotController extends BaseController {

    private final PlaceSpotService service;

    @PostMapping("/check")
    public ResponseEntity<BaseResponse<PlaceSpotCheckResponse>> check(@CurrentUser UUID userId,
                                                                      @Valid @RequestBody CheckPlaceSpotRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.check(userId, request)));
    }

    @PostMapping
    public ResponseEntity<BaseResponse<PlaceSpotResponse>> create(@CurrentUser UUID userId,
                                                                  @Valid @RequestBody CreatePlaceSpotRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ofSucceeded(service.create(userId, request)));
    }

    @GetMapping("/me")
    public ResponseEntity<BaseResponse<PageResponse<PlaceSpotResponse>>> mine(
            @CurrentUser UUID userId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(PlaceSpotService.MAX_PAGE_SIZE) int size) {
        return ResponseEntity.ok(ofSucceeded(service.mine(userId, page, size)));
    }

    @DeleteMapping("/{spotId}")
    public ResponseEntity<BaseResponse<Void>> cancel(@CurrentUser UUID userId, @PathVariable UUID spotId) {
        service.cancel(userId, spotId);
        return ResponseEntity.ok(ofSucceeded(null));
    }
}
