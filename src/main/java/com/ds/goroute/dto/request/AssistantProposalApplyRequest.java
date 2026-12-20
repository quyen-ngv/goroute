package com.ds.goroute.dto.request;

import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Optional body of applying a Pengoo proposal. */
@Data
public class AssistantProposalApplyRequest {
    /** NEW_TRIP: the trip's first day as the applier picked it; the plan's length gives the last. */
    @FutureOrPresent
    private LocalDate startDate;
    /** OPTIMIZE_PLAN: the changes (activity ids) kept ticked; absent applies them all. */
    @Size(max = 200)
    private List<UUID> acceptedChangeIds;
}
