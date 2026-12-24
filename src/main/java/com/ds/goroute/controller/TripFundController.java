package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.FundEntryRequest;
import com.ds.goroute.dto.request.TripFundRequest;
import com.ds.goroute.dto.response.SettlementResponse;
import com.ds.goroute.dto.response.TripFundStateResponse;
import com.ds.goroute.service.expense.TripFundService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * A trip's shared fund, "quỹ chung" (epic 05 S02.6). Entries are settlements: delete and restore
 * one through {@code /v1/api/settlements/{id}}.
 */
@RestController
@Validated
@RequestMapping("/v1/api/trips/{tripId}/fund")
@RequiredArgsConstructor
public class TripFundController extends BaseController {

    private final TripFundService fundService;

    /** Whether the fund is open to the viewer, whether they may set it up, and the fund (null when none). */
    @GetMapping
    public ResponseEntity<BaseResponse<TripFundStateResponse>> get(
            @PathVariable UUID tripId,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(fundService.get(tripId, userId)));
    }

    /** Owner or editor. */
    @PostMapping
    public ResponseEntity<BaseResponse<TripFundStateResponse>> create(
            @PathVariable UUID tripId,
            @Valid @RequestBody TripFundRequest request,
            @CurrentUser UUID userId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ofSucceeded(fundService.create(tripId, request, userId)));
    }

    /** Owner or editor: name, holder (hands over what is left) or, while empty, currency. */
    @PutMapping
    public ResponseEntity<BaseResponse<TripFundStateResponse>> update(
            @PathVariable UUID tripId,
            @Valid @RequestBody TripFundRequest request,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(fundService.update(tripId, request, userId)));
    }

    /** Owner or editor; only a fund with no live entries and no expenses. */
    @DeleteMapping
    public ResponseEntity<BaseResponse<Void>> delete(
            @PathVariable UUID tripId,
            @CurrentUser UUID userId) {
        fundService.delete(tripId, userId);
        return ResponseEntity.ok(ofSucceeded(null));
    }

    /** Any member: a contribution into the fund, or a refund out of it. */
    @PostMapping("/entries")
    public ResponseEntity<BaseResponse<SettlementResponse>> addEntry(
            @PathVariable UUID tripId,
            @Valid @RequestBody FundEntryRequest request,
            @CurrentUser UUID userId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ofSucceeded(fundService.addEntry(tripId, request, userId)));
    }

    /** Owner or editor: everyone whose part is above zero gets it back. */
    @PostMapping("/refund-all")
    public ResponseEntity<BaseResponse<List<SettlementResponse>>> refundAll(
            @PathVariable UUID tripId,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(fundService.refundAll(tripId, userId)));
    }
}
