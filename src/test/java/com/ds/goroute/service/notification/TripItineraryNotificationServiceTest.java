package com.ds.goroute.service.notification;

import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.Expense;
import com.ds.goroute.entity.ExpenseSplit;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripMember;
import com.ds.goroute.entity.User;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.ExpenseRepository;
import com.ds.goroute.repository.ExpenseSplitRepository;
import com.ds.goroute.repository.TripMemberRepository;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.TrackSharingService;
import com.ds.goroute.type.MemberStatus;
import com.ds.goroute.type.NotificationType;
import com.ds.goroute.type.TripStatus;
import com.ds.goroute.type.TransportMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TripItineraryNotificationServiceTest {

    @Mock
    private TripRepository tripRepository;
    @Mock
    private TripMemberRepository tripMemberRepository;
    @Mock
    private ActivityRepository activityRepository;
    @Mock
    private ExpenseRepository expenseRepository;
    @Mock
    private ExpenseSplitRepository expenseSplitRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ScheduledNotificationSender sender;
    @Mock
    private TrackSharingService trackSharingService;
    @Mock
    private TripDayWeatherAlerts weatherAlerts;

    private TripItineraryNotificationService service;

    @BeforeEach
    void setUp() {
        service = new TripItineraryNotificationService(
                tripRepository,
                tripMemberRepository,
                activityRepository,
                expenseRepository,
                expenseSplitRepository,
                userRepository,
                sender,
                trackSharingService,
                weatherAlerts
        );
    }

    @Test
    void sendsOneWeekReminderAtTripLocalStartTime() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of());
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());
        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);
        Instant now = ZonedDateTime.of(
                trip.getStartDate().minusDays(7),
                LocalTime.of(9, 1),
                ZoneId.of("Asia/Bangkok")
        ).toInstant();

        int delivered = service.processTrip(trip, now);

        assertThat(delivered).isEqualTo(1);
        verify(sender).sendOnce(
                eq(trip.getOwnerId()),
                eq(trip.getId()),
                eq(NotificationType.TRIP_STARTS_IN_ONE_WEEK),
                any(),
                any(),
                any(Map.class)
        );
    }

    @Test
    void sendsUpcomingNotificationFifteenMinutesBeforeActivity() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        Activity activity = Activity.builder()
                .id(UUID.randomUUID())
                .tripId(trip.getId())
                .dayNumber(1)
                .startTime(LocalTime.of(10, 0))
                .endTime(LocalTime.of(11, 0))
                .name("Wat Arun")
                .placeId("place-1")
                .build();
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of(activity));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());
        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);
        Instant now = ZonedDateTime.of(
                trip.getStartDate(),
                LocalTime.of(9, 46),
                ZoneId.of("Asia/Bangkok")
        ).toInstant();

        int delivered = service.processTrip(trip, now);

        assertThat(delivered).isEqualTo(1);
        verify(sender).sendOnce(
                eq(trip.getOwnerId()),
                eq(trip.getId()),
                eq(NotificationType.ITINERARY_ITEM_UPCOMING),
                any(),
                any(),
                any(Map.class)
        );
    }

    @Test
    void sendsTransportPreparationThirtyMinutesBeforeDeparture() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        Activity transport = Activity.builder()
                .id(UUID.randomUUID())
                .tripId(trip.getId())
                .dayNumber(1)
                .startTime(LocalTime.of(10, 0))
                .endTime(LocalTime.of(10, 45))
                .name("Train to Ayutthaya")
                .category("transport")
                .transportMode(TransportMode.TRAIN)
                .placeId("place-bang-sue")
                .address("Bang Sue Station")
                .endAddress("Ayutthaya Station")
                .build();
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of(transport));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());
        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);
        Instant now = ZonedDateTime.of(
                trip.getStartDate(),
                LocalTime.of(9, 31),
                ZoneId.of("Asia/Bangkok")
        ).toInstant();

        int delivered = service.processTrip(trip, now);

        assertThat(delivered).isEqualTo(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> dataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(sender).sendOnce(
                eq(trip.getOwnerId()),
                eq(trip.getId()),
                eq(NotificationType.ITINERARY_ITEM_PREPARATION),
                any(),
                any(),
                dataCaptor.capture()
        );
        assertThat(dataCaptor.getValue())
                .containsEntry("itemKind", "transport")
                .containsEntry("transportMode", "TRAIN")
                .containsEntry("preparationLeadMinutes", 30L)
                .containsEntry("startAddress", "Bang Sue Station")
                .containsEntry("endAddress", "Ayutthaya Station");
    }

    @Test
    void sendsTransportReminderFifteenMinutesBeforeDepartureWithoutReviewPrompt() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        Activity transport = Activity.builder()
                .id(UUID.randomUUID())
                .tripId(trip.getId())
                .dayNumber(1)
                .startTime(LocalTime.of(10, 0))
                .endTime(LocalTime.of(10, 45))
                .name("Train to Ayutthaya")
                .category("transport")
                .transportMode(TransportMode.TRAIN)
                .placeId("place-bang-sue")
                .build();
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of(transport));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());
        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);
        Instant upcomingAt = ZonedDateTime.of(
                trip.getStartDate(),
                LocalTime.of(9, 46),
                ZoneId.of("Asia/Bangkok")
        ).toInstant();

        assertThat(service.processTrip(trip, upcomingAt)).isEqualTo(1);
        verify(sender).sendOnce(
                eq(trip.getOwnerId()),
                eq(trip.getId()),
                eq(NotificationType.ITINERARY_ITEM_UPCOMING),
                any(),
                any(),
                any(Map.class)
        );

        org.mockito.Mockito.clearInvocations(sender);
        Instant completedAt = ZonedDateTime.of(
                trip.getStartDate(),
                LocalTime.of(10, 46),
                ZoneId.of("Asia/Bangkok")
        ).toInstant();
        assertThat(service.processTrip(trip, completedAt)).isZero();
        org.mockito.Mockito.verifyNoInteractions(sender);
    }

    @Test
    void sendsTourAndTicketPreparationTwoHoursBeforeBooking() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        UUID bookingId = UUID.randomUUID();
        Activity tour = Activity.builder()
                .id(UUID.randomUUID())
                .tripId(trip.getId())
                .dayNumber(1)
                .startTime(LocalTime.of(14, 0))
                .endTime(LocalTime.of(17, 0))
                .name("Grand Palace guided tour")
                .bookingId(bookingId)
                .bookingSource("KLOOK")
                .placeId("place-grand-palace")
                .build();
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of(tour));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());
        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);
        Instant now = ZonedDateTime.of(
                trip.getStartDate(),
                LocalTime.of(12, 1),
                ZoneId.of("Asia/Bangkok")
        ).toInstant();

        int delivered = service.processTrip(trip, now);

        assertThat(delivered).isEqualTo(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> dataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(sender).sendOnce(
                eq(trip.getOwnerId()),
                eq(trip.getId()),
                eq(NotificationType.ITINERARY_ITEM_PREPARATION),
                any(),
                any(),
                dataCaptor.capture()
        );
        assertThat(dataCaptor.getValue())
                .containsEntry("itemKind", "booking")
                .containsEntry("bookingId", bookingId.toString())
                .containsEntry("bookingSource", "KLOOK")
                .containsEntry("preparationLeadMinutes", 120L);
    }

    @Test
    void sendsPersonalizedSummaryToEveryAcceptedMemberAndCountsUnscheduledPlaces() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        trip.setEndDate(trip.getStartDate());
        UUID memberId = UUID.randomUUID();
        Activity unscheduledPlace = Activity.builder()
                .id(UUID.randomUUID())
                .tripId(trip.getId())
                .name("Chatuchak Market")
                .placeId("place-2")
                .build();
        Expense expense = Expense.builder()
                .id(UUID.randomUUID())
                .tripId(trip.getId())
                .amount(new BigDecimal("1000"))
                .amountInTripCurrency(new BigDecimal("1000"))
                .paidBy(trip.getOwnerId())
                .build();
        ExpenseSplit memberSplit = ExpenseSplit.builder()
                .id(UUID.randomUUID())
                .expenseId(expense.getId())
                .userId(memberId)
                .amount(new BigDecimal("400"))
                .isSettled(false)
                .build();
        TripMember member = TripMember.builder()
                .id(UUID.randomUUID())
                .tripId(trip.getId())
                .userId(memberId)
                .status(MemberStatus.ACCEPTED)
                .build();
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of(unscheduledPlace));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of(member));
        when(expenseRepository.findByTripId(trip.getId())).thenReturn(List.of(expense));
        when(expenseSplitRepository.findByExpenseId(expense.getId())).thenReturn(List.of(memberSplit));
        when(userRepository.findById(trip.getOwnerId())).thenReturn(java.util.Optional.of(
                User.builder().id(trip.getOwnerId()).fullName("An").build()
        ));
        when(sender.sendOnce(any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(2) == NotificationType.TRIP_SUMMARY);
        when(trackSharingService.distanceByUser(trip.getId())).thenReturn(Map.of(memberId, 14_100L));
        Instant now = ZonedDateTime.of(
                trip.getEndDate(),
                LocalTime.of(21, 5),
                ZoneId.of("Asia/Bangkok")
        ).toInstant();

        int delivered = service.processTrip(trip, now);

        assertThat(delivered).isEqualTo(2);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> dataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(sender, org.mockito.Mockito.times(2)).sendOnce(
                any(),
                eq(trip.getId()),
                eq(NotificationType.TRIP_SUMMARY),
                any(),
                any(),
                dataCaptor.capture()
        );
        assertThat(dataCaptor.getAllValues())
                .allSatisfy(data -> assertThat(data.get("placesCount")).isEqualTo(1L));
        assertThat(dataCaptor.getAllValues())
                .anySatisfy(data -> {
                    assertThat(data.get("outstandingAmount")).isEqualTo("400");
                    assertThat(data.get("payeeNames")).isEqualTo("An");
                });
        assertThat(dataCaptor.getAllValues())
                .anySatisfy(data -> assertThat(data.get("distanceKm")).isEqualTo("14.1"))
                .anySatisfy(data -> assertThat(data).doesNotContainKey("distanceKm"));
    }

    @Test
    void skipsActivityWithoutPlace() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        Activity freeText = Activity.builder()
                .id(UUID.randomUUID())
                .tripId(trip.getId())
                .dayNumber(1)
                .startTime(LocalTime.of(10, 0))
                .endTime(LocalTime.of(11, 0))
                .name("Rest at the hotel")
                .build();
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of(freeText));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());

        assertThat(service.processTrip(trip, bangkok(trip.getStartDate(), 9, 46))).isZero();
        assertThat(service.processTrip(trip, bangkok(trip.getStartDate(), 21, 1))).isZero();
        org.mockito.Mockito.verifyNoInteractions(sender);
    }

    @Test
    void sendsOneDayWrapUpAtNinePmInsteadOfAPushAfterEveryStop() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        Activity morning = placeActivity(trip, 1, LocalTime.of(10, 0), LocalTime.of(11, 0));
        Activity afternoon = placeActivity(trip, 1, LocalTime.of(14, 0), LocalTime.of(15, 0));
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of(morning, afternoon));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());

        assertThat(service.processTrip(trip, bangkok(trip.getStartDate(), 11, 1))).isZero();
        assertThat(service.processTrip(trip, bangkok(trip.getStartDate(), 15, 1))).isZero();
        org.mockito.Mockito.verifyNoInteractions(sender);

        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);
        assertThat(service.processTrip(trip, bangkok(trip.getStartDate(), 21, 1))).isEqualTo(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> dataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(sender).sendOnce(
                eq(trip.getOwnerId()),
                eq(trip.getId()),
                eq(NotificationType.TRIP_DAY_ENDED),
                eq(trip.getId() + ":TRIP_DAY_ENDED:" + trip.getId() + ":" + trip.getStartDate()),
                any(),
                dataCaptor.capture()
        );
        assertThat(dataCaptor.getValue()).containsEntry("dayNumber", 1L);
    }

    @Test
    void waitsForTheLastStopWhenItEndsAfterNinePm() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        Activity nightMarket = placeActivity(trip, 1, LocalTime.of(20, 0), LocalTime.of(22, 30));
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of(nightMarket));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());

        assertThat(service.processTrip(trip, bangkok(trip.getStartDate(), 21, 1))).isZero();
        org.mockito.Mockito.verifyNoInteractions(sender);

        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);
        assertThat(service.processTrip(trip, bangkok(trip.getStartDate(), 22, 31))).isEqualTo(1);
        verify(sender).sendOnce(
                eq(trip.getOwnerId()),
                eq(trip.getId()),
                eq(NotificationType.TRIP_DAY_ENDED),
                any(),
                any(),
                any(Map.class)
        );
    }

    @Test
    void lastDayGetsTripEndedInsteadOfADayWrapUp() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        Activity lastStop = placeActivity(trip, 3, LocalTime.of(16, 0), LocalTime.of(17, 0));
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of(lastStop));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());
        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);

        assertThat(service.processTrip(trip, bangkok(trip.getEndDate(), 21, 1))).isEqualTo(1);
        verify(sender).sendOnce(
                eq(trip.getOwnerId()),
                eq(trip.getId()),
                eq(NotificationType.TRIP_ENDED),
                any(),
                any(),
                any(Map.class)
        );
        org.mockito.Mockito.verifyNoMoreInteractions(sender);
    }

    @Test
    void sendsTheDaysPlanAtSevenWithTheFirstStopsAndADeepLinkToThatDay() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        LocalDate day = trip.getStartDate().plusDays(1);
        Activity freeText = placeActivity(trip, 2, LocalTime.of(8, 30), null);
        freeText.setPlaceId(null);
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of(
                placeActivity(trip, 2, null, null),
                placeActivity(trip, 2, LocalTime.of(14, 0), null),
                placeActivity(trip, 2, LocalTime.of(9, 0), null),
                freeText,
                placeActivity(trip, 2, LocalTime.of(11, 30), null)));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());
        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);

        assertThat(service.processTrip(trip, bangkok(day, 7, 1))).isEqualTo(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> dataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(sender).sendOnce(
                eq(trip.getOwnerId()),
                eq(trip.getId()),
                eq(NotificationType.TRIP_DAY_PLAN),
                eq(trip.getId() + ":TRIP_DAY_PLAN:" + trip.getId() + ":" + day),
                any(),
                dataCaptor.capture()
        );
        assertThat(dataCaptor.getValue())
                .containsEntry("dayNumber", 2)
                .containsEntry("stopsCount", 4)
                .containsEntry("dayStops", "09:00 Stop 09:00 · 11:30 Stop 11:30 · 14:00 Stop 14:00 · +1")
                .containsEntry("deepLink", "/trip/" + trip.getId() + "?day=2");
    }

    @Test
    void sendsTheDaysPlanAnHourBeforeAnEarlyFirstStop() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        LocalDate day = trip.getStartDate().plusDays(1);
        when(activityRepository.findByTripId(trip.getId()))
                .thenReturn(List.of(placeActivity(trip, 2, LocalTime.of(5, 0), null)));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());

        assertThat(service.processTrip(trip, bangkok(day, 7, 1))).isZero();
        org.mockito.Mockito.verifyNoInteractions(sender);

        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);
        assertThat(service.processTrip(trip, bangkok(day, 4, 1))).isEqualTo(1);
        verify(sender).sendOnce(any(), any(), eq(NotificationType.TRIP_DAY_PLAN), any(), any(), any(Map.class));
    }

    @Test
    void theDaysPlanReplacesTheTwoHourReminderSentAtTheSameMoment() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        when(activityRepository.findByTripId(trip.getId()))
                .thenReturn(List.of(placeActivity(trip, 1, LocalTime.of(9, 0), null)));
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());
        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);

        assertThat(service.processTrip(trip, bangkok(trip.getStartDate(), 7, 1))).isEqualTo(1);
        verify(sender).sendOnce(any(), any(), eq(NotificationType.TRIP_DAY_PLAN), any(), any(), any(Map.class));
    }

    private Activity placeActivity(Trip trip, int dayNumber, LocalTime start, LocalTime end) {
        return Activity.builder()
                .id(UUID.randomUUID())
                .tripId(trip.getId())
                .dayNumber(dayNumber)
                .startTime(start)
                .endTime(end)
                .name("Stop " + start)
                .placeId("place-" + start)
                .build();
    }

    private Instant bangkok(LocalDate date, int hour, int minute) {
        return ZonedDateTime.of(date, LocalTime.of(hour, minute), ZoneId.of("Asia/Bangkok")).toInstant();
    }

    @Test
    void sendsTheWeatherAlertOncePerDayWithADeepLinkToThatDay() {
        Trip trip = trip(LocalDate.of(2026, 8, 20));
        when(activityRepository.findByTripId(trip.getId())).thenReturn(List.of());
        when(tripMemberRepository.findByTripId(trip.getId())).thenReturn(List.of());
        LocalDate day = trip.getStartDate().plusDays(1);
        ZonedDateTime sendAt = ZonedDateTime.of(trip.getStartDate(), LocalTime.of(19, 0), ZoneId.of("Asia/Bangkok"));
        when(weatherAlerts.due(eq(trip), any(), any(), any())).thenReturn(List.of(
                new TripDayWeatherAlerts.DueAlert(day, 2, sendAt, Map.of("weather", "Heavy rain"))));
        when(weatherAlerts.recipients(any())).thenReturn(Set.of(trip.getOwnerId()));
        when(sender.sendOnce(any(), any(), any(), any(), any(), any())).thenReturn(true);

        assertThat(service.processTrip(trip, bangkok(trip.getStartDate(), 19, 1))).isEqualTo(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> dataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(sender).sendOnce(
                eq(trip.getOwnerId()),
                eq(trip.getId()),
                eq(NotificationType.TRIP_DAY_WEATHER_ALERT),
                eq(trip.getId() + ":TRIP_DAY_WEATHER_ALERT:" + trip.getId() + ":" + day),
                eq(sendAt),
                dataCaptor.capture()
        );
        assertThat(dataCaptor.getValue())
                .containsEntry("dayNumber", 2)
                .containsEntry("weather", "Heavy rain")
                .containsEntry("deepLink", "/trip/" + trip.getId() + "?day=2");
    }

    private Trip trip(LocalDate startDate) {
        return Trip.builder()
                .id(UUID.randomUUID())
                .ownerId(UUID.randomUUID())
                .name("Bangkok")
                .startDate(startDate)
                .endDate(startDate.plusDays(2))
                .timezone("Asia/Bangkok")
                .status(TripStatus.PLANNING)
                .shareExpenses(true)
                .currency("THB")
                .build();
    }
}
