package com.ds.goroute.service.assistant;

import com.ds.goroute.dto.request.UpdateActivityRequest;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.service.ActivityService;
import com.ds.goroute.service.BetaAccessService;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.type.BusinessConfigKey;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NewTripRebalancerTest {

    private final AssistantTripOptimizer optimizer = mock(AssistantTripOptimizer.class);
    private final TripRepository trips = mock(TripRepository.class);
    private final ActivityService activities = mock(ActivityService.class);
    private final BusinessConfigService config = mock(BusinessConfigService.class);
    private final BetaAccessService beta = mock(BetaAccessService.class);
    private final NewTripRebalancer rebalancer = new NewTripRebalancer(optimizer, trips, activities, config, beta);

    private final UUID owner = UUID.randomUUID();
    private final Trip trip = Trip.builder().id(UUID.randomUUID())
            .startDate(LocalDate.now().plusDays(5)).endDate(LocalDate.now().plusDays(5)).build();

    @Test
    void aWorthwhileDayIsReTimedButNoStopLeavesItsDay() {
        when(config.getBoolean(BusinessConfigKey.TRIP_OPTIMIZER_ON_AI_TRIP)).thenReturn(true);
        when(trips.findById(trip.getId())).thenReturn(Optional.of(trip));
        UUID stays = UUID.randomUUID();
        UUID leaves = UUID.randomUUID();
        when(optimizer.optimize(eq(trip), eq(1), any())).thenReturn(new AssistantTripOptimizer.Plan(List.of(
                new AssistantTripOptimizer.Change(stays, "A", 1, 1, LocalTime.of(9, 0), LocalTime.of(11, 0),
                        LocalTime.of(10, 0), LocalTime.of(12, 0), null, null),
                new AssistantTripOptimizer.Change(leaves, "B", 1, 2, LocalTime.of(13, 0), LocalTime.of(9, 0),
                        null, null, null, null)), 20, 10, "v", List.of(1), true, List.of()));

        assertThat(rebalancer.rebalance(trip.getId(), owner)).isEqualTo(1);

        ArgumentCaptor<UpdateActivityRequest> request = ArgumentCaptor.forClass(UpdateActivityRequest.class);
        verify(activities).updateActivity(eq(trip.getId()), eq(stays), request.capture(), eq(owner));
        assertThat(request.getValue().getDayNumber()).isNull();
        assertThat(request.getValue().getStartTime()).isEqualTo(LocalTime.of(11, 0));
        verify(activities, never()).updateActivity(any(), eq(leaves), any(), any());
    }

    @Test
    void offForEveryoneButBetaUsers() {
        assertThat(rebalancer.rebalance(trip.getId(), owner)).isZero();
        verifyNoInteractions(optimizer, activities);
    }
}
