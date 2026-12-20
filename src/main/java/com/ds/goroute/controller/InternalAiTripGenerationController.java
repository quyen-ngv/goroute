package com.ds.goroute.controller;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.AiApiCallLogRequest;
import com.ds.goroute.dto.request.AiTripCandidateQueryRequest;
import com.ds.goroute.dto.request.AiTripCandidateResolutionRequest;
import com.ds.goroute.dto.request.AiTripCommitRequest;
import com.ds.goroute.dto.request.AiTripJobEventRequest;
import com.ds.goroute.dto.response.AiCreditStatus;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.service.AiCallLogService;
import com.ds.goroute.service.AiTripGenerationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/v1/api/internal/ai-trip-generations")
@RequiredArgsConstructor
public class InternalAiTripGenerationController extends BaseController {

    private final AiTripGenerationService service;
    private final AiCallLogService aiCallLogService;

    @PostMapping("/{jobId}/events")
    public ResponseEntity<BaseResponse<Void>> event(
            @PathVariable UUID jobId,
            @Valid @RequestBody AiTripJobEventRequest request) {
        service.acceptEvent(jobId, request);
        return ResponseEntity.ok(ofSucceeded(null));
    }

    @PostMapping("/{jobId}/candidates")
    public ResponseEntity<BaseResponse<List<Map<String, Object>>>> candidates(
            @PathVariable UUID jobId,
            @RequestHeader("X-Attempt-Id") String attemptId,
            @Valid @RequestBody AiTripCandidateQueryRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.candidates(jobId, attemptId, request)));
    }

    /** The destination's places travellers used most in the last 7 and 30 days, with the counts. */
    @PostMapping("/{jobId}/trending")
    public ResponseEntity<BaseResponse<List<Map<String, Object>>>> trending(
            @PathVariable UUID jobId,
            @RequestHeader("X-Attempt-Id") String attemptId,
            @Valid @RequestBody AiTripCandidateQueryRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.trending(jobId, attemptId, request)));
    }

    /** The travel regions of a destination picked as a whole country; empty for any other destination. */
    @GetMapping("/{jobId}/country-regions")
    public ResponseEntity<BaseResponse<List<Map<String, Object>>>> countryRegions(
            @PathVariable UUID jobId,
            @RequestHeader("X-Attempt-Id") String attemptId,
            @RequestParam UUID locationImageId) {
        return ResponseEntity.ok(ofSucceeded(service.countryRegions(jobId, attemptId, locationImageId)));
    }

    @PostMapping("/{jobId}/resolve-candidates")
    public ResponseEntity<BaseResponse<List<Map<String, Object>>>> resolveCandidates(
            @PathVariable UUID jobId,
            @RequestHeader("X-Attempt-Id") String attemptId,
            @Valid @RequestBody AiTripCandidateResolutionRequest request) {
        return ResponseEntity.ok(ofSucceeded(service.resolveCandidates(jobId, attemptId, request)));
    }

    /** One AI provider call made by the worker for this job (prompt, response, usage). */
    @PostMapping("/{jobId}/ai-calls")
    public ResponseEntity<BaseResponse<AiCreditStatus>> aiCall(
            @PathVariable UUID jobId,
            @Valid @RequestBody AiApiCallLogRequest request) {
        if (request.getTraceId() == null) request.setTraceId(jobId.toString());
        return ResponseEntity.ok(ofSucceeded(aiCallLogService.record(request, service.jobUserId(jobId))));
    }

    @GetMapping("/{jobId}/config")
    public ResponseEntity<BaseResponse<Map<String, String>>> config(
            @PathVariable UUID jobId,
            @RequestHeader("X-Attempt-Id") String attemptId) {
        return ResponseEntity.ok(ofSucceeded(service.promptConfig(jobId, attemptId)));
    }

    /**
     * The commit is refused when the user ran out of trip creation slots while the generation was
     * running -- rare, because {@code create} checks both allowances up front, but possible when a
     * slot is spent elsewhere in between.
     *
     * <p>Failing the job has to happen out here rather than inside {@code commit}: that method is
     * transactional and the refusal rolls it back, so a status written alongside it would be rolled
     * back too. Without this, the job would sit RUNNING until the 20-minute watchdog swept it and
     * the user would be told it timed out, which is not what happened.
     */
    @PostMapping("/{jobId}/commit")
    public ResponseEntity<BaseResponse<Map<String, UUID>>> commit(
            @PathVariable UUID jobId,
            @Valid @RequestBody AiTripCommitRequest request) {
        try {
            return ResponseEntity.ok(ofSucceeded(Map.of("tripId", service.commit(jobId, request))));
        } catch (BusinessException error) {
            // LEGACY-STAR-QUOTA: commit overdraws credits since V262, so this no longer fires; it goes
            // with ErrorConstant.TRIP_CREATION_QUOTA_EXHAUSTED.
            if (error.getError() != null
                    && error.getError().getCode() == ErrorConstant.TRIP_CREATION_QUOTA_EXHAUSTED) {
                service.fail(jobId, "TRIP_CREATION_QUOTA_EXHAUSTED");
            }
            throw error;
        }
    }
}
