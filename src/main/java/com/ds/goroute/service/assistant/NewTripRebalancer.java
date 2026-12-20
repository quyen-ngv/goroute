package com.ds.goroute.service.assistant;

import com.ds.goroute.dto.request.UpdateActivityRequest;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.service.ActivityService;
import com.ds.goroute.service.BetaAccessService;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.type.BusinessConfigKey;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Runs {@link AssistantTripOptimizer} on a trip the AI just planned, inside the save, one day at a
 * time: stops are re-ordered and re-timed within their day, never moved to another one, so the AI's
 * day themes and meal slots stay where they were. A day only changes when the optimiser finds the
 * gain worth it. No credits: the trip itself was paid for. Straight-line travel only (no Matrix
 * call, nothing billed by a map provider).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NewTripRebalancer {

    private final AssistantTripOptimizer optimizer;
    private final TripRepository trips;
    private final ActivityService activityService;
    private final BusinessConfigService config;
    private final BetaAccessService betaAccess;

    /** TRIP_OPTIMIZER.ON_AI_TRIP, or a beta user. */
    boolean enabled(UUID ownerId) {
        return config.getBoolean(BusinessConfigKey.TRIP_OPTIMIZER_ON_AI_TRIP) || betaAccess.isBetaUser(ownerId);
    }

    /** @return how many stops changed time */
    public int rebalance(UUID tripId, UUID ownerId) {
        if (!enabled(ownerId)) return 0;
        Trip trip = trips.findById(tripId).orElse(null);
        if (trip == null) return 0;
        int changed = 0;
        for (int day = 1; day <= AssistantTripSnapshots.dayCount(trip); day++) {
            AssistantTripOptimizer.Plan plan;
            try {
                plan = optimizer.optimize(trip, day, AssistantTripOptimizer.Options.NONE);
            } catch (RuntimeException e) {
                // The plan is still a good plan without this; never lose the trip over it.
                log.warn("AI trip rebalance skipped day {} of trip {}", day, tripId, e);
                continue;
            }
            if (!plan.worthIt()) continue;
            for (AssistantTripOptimizer.Change change : plan.changes()) {
                if (change.movesDay() || change.addsWish() || change.addsPlace()) continue;
                activityService.updateActivity(tripId, change.activityId(), UpdateActivityRequest.builder()
                        .startTime(change.toStart())
                        .endTime(change.toEnd())
                        .build(), ownerId);
                changed++;
            }
        }
        if (changed > 0) log.info("AI trip rebalance: trip {} re-timed {} stops", tripId, changed);
        return changed;
    }
}
