package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.response.TripIndoorSwapResponse;
import com.ds.goroute.service.TripIndoorSwapService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Indoor places for the outdoor stops of a rainy trip day (epic 02, S08). */
@RestController
@RequestMapping("/v1/api/trips/{tripId}/days/{dayNumber}/indoor-swaps")
@RequiredArgsConstructor
public class TripIndoorSwapController extends BaseController {

    private final TripIndoorSwapService tripIndoorSwapService;

    @GetMapping
    public ResponseEntity<BaseResponse<List<TripIndoorSwapResponse>>> list(
            @PathVariable UUID tripId,
            @PathVariable int dayNumber,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(tripIndoorSwapService.suggest(tripId, dayNumber, userId)));
    }
}
