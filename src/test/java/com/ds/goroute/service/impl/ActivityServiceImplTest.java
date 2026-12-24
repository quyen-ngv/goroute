package com.ds.goroute.service.impl;

import com.ds.goroute.dto.request.BulkActivityRequest;
import com.ds.goroute.dto.request.ReorderActivitiesRequest;
import com.ds.goroute.dto.response.ActivityResponse;
import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.CheckinRepository;
import com.ds.goroute.repository.ExpenseRepository;
import com.ds.goroute.repository.ExpenseSplitRepository;
import com.ds.goroute.repository.MediaAssetRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.repository.TripMemberRepository;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.ImageStorageCleanupService;
import com.ds.goroute.service.TripAccessGuard;
import com.ds.goroute.service.TripRealtimePublisher;
import com.ds.goroute.service.notification.NotificationHelper;
import com.ds.goroute.service.redis.RedisService;
import com.ds.goroute.type.ActivityStatus;
import com.ds.goroute.type.TripRealtimeEventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

@ExtendWith(MockitoExtension.class)
class ActivityServiceImplTest {

    @Mock private ActivityRepository activityRepository;
    @Mock private TripRepository tripRepository;
    @Mock private TripMemberRepository tripMemberRepository;
    @Mock private CheckinRepository checkinRepository;
    @Mock private RedisService redisService;
    @Mock private ExpenseRepository expenseRepository;
    @Mock private UserRepository userRepository;
    @Mock private ExpenseSplitRepository expenseSplitRepository;
    @Mock private MediaAssetRepository mediaAssetRepository;
    @Mock private PlaceRepository placeRepository;
    @Mock private NotificationHelper notificationHelper;
    @Mock private ImageStorageCleanupService imageStorageCleanupService;
    @Mock private TripAccessGuard tripAccessGuard;
    @Mock private TripRealtimePublisher tripRealtimePublisher;

    @InjectMocks private ActivityServiceImpl service;

    @Test
    void getActivitiesBatchEnrichesPlaceThumbnailAddressAndSummary() {
        UUID tripId = UUID.randomUUID();
        UUID activityId = UUID.randomUUID();
        UUID placeId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Activity activity = Activity.builder()
                .id(activityId)
                .tripId(tripId)
                .dayNumber(1)
                .placeRefId(placeId)
                .name("Museum visit")
                .address("Old address")
                .photoUrl("https://example.com/old.jpg")
                .status(ActivityStatus.CONFIRMED)
                .isAccommodation(false)
                .isStartingPoint(false)
                .build();
        Place place = Place.builder()
                .id(placeId)
                .placeId("google-place-id")
                .title("Museum")
                .address("Current place address")
                .latitude(new BigDecimal("16.0544"))
                .longitude(new BigDecimal("108.2022"))
                .reviewRating(new BigDecimal("4.8"))
                .thumbnail("https://example.com/place.jpg")
                .openHours("{\"Monday\":[\"9 AM-5 PM\"]}")
                .build();

        // Access control now lives in TripAccessGuard, which has its own test.
        when(tripAccessGuard.requireAccess(tripId, userId))
                .thenReturn(Trip.builder().id(tripId).ownerId(userId).build());
        when(activityRepository.findByTripId(tripId)).thenReturn(List.of(activity));
        when(placeRepository.findByIds(List.of(placeId))).thenReturn(List.of(place));
        when(placeRepository.findByPlaceIds(List.of())).thenReturn(List.of());
        when(checkinRepository.findByActivityId(activityId)).thenReturn(List.of());
        when(expenseRepository.findByActivityId(activityId)).thenReturn(List.of());
        when(mediaAssetRepository.findByEntityIds("EXPENSE", List.of())).thenReturn(List.of());

        List<ActivityResponse> result = service.getActivities(tripId, null, userId);

        assertThat(result).hasSize(1);
        ActivityResponse response = result.getFirst();
        assertThat(response.getAddress()).isEqualTo("Current place address");
        assertThat(response.getOpenHours()).containsEntry("Monday", List.of("9 AM-5 PM"));
        assertThat(response.getPhotoUrl()).isEqualTo("https://example.com/place.jpg");
        assertThat(response.getLat()).isEqualByComparingTo("16.0544");
        assertThat(response.getLng()).isEqualByComparingTo("108.2022");
        assertThat(response.getRating()).isEqualByComparingTo("4.8");
        assertThat(response.getPlace()).isNotNull();
        assertThat(response.getPlace().getId()).isEqualTo(placeId);
        assertThat(response.getPlace().getAddress()).isEqualTo("Current place address");
        assertThat(response.getPlace().getThumbnail()).isEqualTo("https://example.com/place.jpg");
        verify(placeRepository).findByIds(List.of(placeId));
        verify(placeRepository, never()).findById(any());
    }

    /** Order is derived from times; the deprecated reorder call persists nothing to announce. */
    @Test
    void reorderingPublishesNothingBecauseNothingChanged() {
        UUID tripId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        service.reorderActivities(tripId, new ReorderActivitiesRequest(), userId);

        verify(tripAccessGuard).requireEditAccess(tripId, userId);
        verifyNoInteractions(tripRealtimePublisher);
    }

    @Test
    void bulkMoveMovesEveryActivityToTheDayAndPublishesOnce() {
        UUID tripId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Activity first = Activity.builder().id(UUID.randomUUID()).tripId(tripId).dayNumber(1).build();
        Activity multiDay = Activity.builder().id(UUID.randomUUID()).tripId(tripId).dayNumber(1).endDayNumber(2).build();
        Activity other = Activity.builder().id(UUID.randomUUID()).tripId(tripId).dayNumber(1).build();
        when(tripAccessGuard.requireEditAccess(tripId, userId)).thenReturn(Trip.builder().id(tripId)
                .startDate(LocalDate.of(2027, 1, 1)).endDate(LocalDate.of(2027, 1, 4)).build());
        when(activityRepository.findByTripId(tripId)).thenReturn(List.of(first, multiDay, other));

        var result = service.bulkUpdate(tripId, BulkActivityRequest.builder().action(BulkActivityRequest.Action.MOVE)
                .activityIds(List.of(first.getId(), multiDay.getId())).toDayNumber(3).build(), userId);

        assertThat(result.getChanged()).isEqualTo(2);
        assertThat(first.getDayNumber()).isEqualTo(3);
        assertThat(multiDay.getDayNumber()).isEqualTo(3);
        assertThat(multiDay.getEndDayNumber()).isEqualTo(4);
        assertThat(other.getDayNumber()).isEqualTo(1);
        verify(activityRepository).updateById(first);
        verify(activityRepository).updateById(multiDay);
        verify(tripRealtimePublisher).publishAfterCommit(TripRealtimeEventType.ACTIVITY_REORDERED, tripId, null, userId);
    }

    @Test
    void bulkShiftMovesTheListedTimesAndRefusesAllWhenOneWouldLeaveTheDay() {
        UUID tripId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Activity lunch = Activity.builder().id(UUID.randomUUID()).tripId(tripId).dayNumber(1)
                .startTime(LocalTime.of(12, 0)).endTime(LocalTime.of(13, 0)).build();
        Activity bar = Activity.builder().id(UUID.randomUUID()).tripId(tripId).dayNumber(1)
                .startTime(LocalTime.of(23, 0)).build();
        when(tripAccessGuard.requireEditAccess(tripId, userId)).thenReturn(Trip.builder().id(tripId).build());
        when(activityRepository.findByTripId(tripId)).thenReturn(List.of(lunch, bar));

        service.bulkUpdate(tripId, BulkActivityRequest.builder().action(BulkActivityRequest.Action.SHIFT)
                .activityIds(List.of(lunch.getId())).shiftMinutes(30).build(), userId);

        assertThat(lunch.getStartTime()).isEqualTo(LocalTime.of(12, 30));
        assertThat(lunch.getEndTime()).isEqualTo(LocalTime.of(13, 30));
        assertThat(bar.getStartTime()).isEqualTo(LocalTime.of(23, 0));

        assertThatThrownBy(() -> service.bulkUpdate(tripId, BulkActivityRequest.builder()
                .action(BulkActivityRequest.Action.SHIFT).activityIds(List.of(bar.getId()))
                .shiftMinutes(60).build(), userId)).isInstanceOf(BusinessException.class);
        verify(activityRepository, never()).updateById(bar);
    }

    @Test
    void bulkRefusesAnIdOfAnotherTripAndADayOutsideTheTrip() {
        UUID tripId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Activity mine = Activity.builder().id(UUID.randomUUID()).tripId(tripId).dayNumber(1).build();
        when(tripAccessGuard.requireEditAccess(tripId, userId)).thenReturn(Trip.builder().id(tripId)
                .startDate(LocalDate.of(2027, 1, 1)).endDate(LocalDate.of(2027, 1, 2)).build());
        when(activityRepository.findByTripId(tripId)).thenReturn(List.of(mine));

        assertThatThrownBy(() -> service.bulkUpdate(tripId, BulkActivityRequest.builder()
                .action(BulkActivityRequest.Action.DELETE).activityIds(List.of(mine.getId(), UUID.randomUUID())).build(), userId))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.bulkUpdate(tripId, BulkActivityRequest.builder()
                .action(BulkActivityRequest.Action.MOVE).activityIds(List.of(mine.getId())).toDayNumber(3).build(), userId))
                .isInstanceOf(BusinessException.class);
        verify(activityRepository, never()).deleteById(any());
        verify(activityRepository, never()).updateById(any());
        verifyNoInteractions(tripRealtimePublisher);
    }
}
