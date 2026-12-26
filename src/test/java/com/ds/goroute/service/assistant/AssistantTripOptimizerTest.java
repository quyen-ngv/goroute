package com.ds.goroute.service.assistant;

import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripWishlistItem;
import com.ds.goroute.repository.PlaceRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AssistantTripOptimizerTest {

    private static final LocalDate START = LocalDate.of(2027, 1, 10);
    private final AssistantTripOptimizer optimizer = new AssistantTripOptimizer(null, null, null);

    @Test
    void reordersAZigzagDayAndKeepsFixedStops() {
        Trip trip = trip(1);
        // A line west to east: 0 km, 10 km, 5 km, 15 km. Visiting 0 → 10 → 5 → 15 doubles back.
        Activity hotel = stop("Hotel", 1, 0.0, "07:00", "07:30");
        hotel.setIsAccommodation(true);
        Activity a = stop("A", 1, 0.045, "08:00", "09:00");
        Activity far = stop("Far", 1, 0.090, "10:00", "11:00");
        Activity mid = stop("Mid", 1, 0.0675, "12:00", "13:00");
        Activity flight = stop("Flight", 1, 0.2, "18:00", "19:00");
        flight.setCategory("transport");

        AssistantTripOptimizer.Plan plan = optimizer.optimize(trip, List.of(hotel, a, far, mid, flight), List.of(), List.of(), null, START, AssistantTripOptimizer.Options.NONE);

        assertThat(plan.worthIt()).isTrue();
        assertThat(plan.kmAfter()).isLessThan(plan.kmBefore());
        assertThat(plan.changes()).extracting(AssistantTripOptimizer.Change::activityName)
                .contains("Mid", "Far").doesNotContain("Hotel", "Flight");
        AssistantTripOptimizer.Change midChange = change(plan, "Mid");
        AssistantTripOptimizer.Change farChange = change(plan, "Far");
        assertThat(midChange.toStart()).isBefore(farChange.toStart());
        assertThat(farChange.toEnd()).isBeforeOrEqualTo(LocalTime.of(18, 0));
    }

    @Test
    void mealsAndEveningStopsKeepTheirHours() {
        // Prod 2026-12-26: a dinner planned for 18:00 and a walking street that opens at 19:00 were
        // packed into the morning because they were the nearest stops.
        Trip trip = trip(1);
        Activity breakfast = stop("Breakfast", 1, 0.0, "08:00", "08:45");
        breakfast.setCategory("restaurant");
        Activity far = stop("Far", 1, 0.090, "09:15", "10:00");
        Activity mid = stop("Mid", 1, 0.045, "10:30", "11:15");
        Activity farther = stop("Farther", 1, 0.095, "11:40", "12:10");
        Activity dinner = stop("Dinner", 1, 0.001, "18:00", "19:00");
        dinner.setCategory("restaurant");
        Activity night = stop("Night street", 1, 0.002, "19:30", "20:30");

        AssistantTripOptimizer.Plan plan = optimizer.optimize(trip, List.of(breakfast, far, mid, farther, dinner, night),
                List.of(), List.of(), null, START, AssistantTripOptimizer.Options.NONE);

        assertThat(plan.worthIt()).isTrue();
        assertThat(plan.changes()).extracting(AssistantTripOptimizer.Change::activityName)
                .contains("Mid").doesNotContain("Breakfast", "Dinner", "Night street");
    }

    @Test
    void neverMovesAStopOutsideItsOpeningHours() {
        Trip trip = trip(1);
        Activity a = stop("A", 1, 0.0, "08:00", "09:00");
        Activity far = stop("Far", 1, 0.090, "09:30", "10:30");
        far.setPlaceRefId(UUID.randomUUID());
        Activity mid = stop("Mid", 1, 0.045, "11:00", "12:00");
        PlaceRepository places = mock(PlaceRepository.class);
        // The day is a Sunday; the reordered day would put Far at about 10:30.
        when(places.findByIds(any())).thenReturn(List.of(Place.builder().id(far.getPlaceRefId())
                .openHours("{\"Sunday\":[\"7:30\u2009–\u200910:30\u202FAM\"]}").build()));

        AssistantTripOptimizer.Plan plan = new AssistantTripOptimizer(null, null, places).optimize(trip,
                List.of(a, far, mid), List.of(), List.of(), null, START, AssistantTripOptimizer.Options.NONE);

        assertThat(plan.changes()).isEmpty();
    }

    @Test
    void readsGoogleHours() {
        assertThat(visit("6 - 9:30 PM", "18:00", "19:00")).isTrue();
        assertThat(visit("6 - 9:30 PM", "08:00", "09:00")).isFalse();
        assertThat(visit("7 AM to 5 PM", "16:30", "17:30")).isFalse();
        assertThat(visit("11 AM–2 AM", "23:00", "23:50")).isTrue();
        assertThat(visit("08:00 - 17:00", "09:00", "10:00")).isTrue();
        assertThat(visit("Open 24 hours", "03:00", "04:00")).isTrue();
        assertThat(visit("Closed", "09:00", "10:00")).isFalse();
        assertThat(visit("by appointment", "09:00", "10:00")).isTrue();
        assertThat(visit("", "09:00", "10:00")).isTrue();
    }

    private static boolean visit(String hours, String start, String end) {
        return PlaceDayHours.mayVisit(Map.of("Sunday", List.of(hours)), DayOfWeek.SUNDAY, LocalTime.parse(start),
                LocalTime.parse(end));
    }

    @Test
    void leavesAGoodDayAlone() {
        Trip trip = trip(1);
        Activity a = stop("A", 1, 0.0, "08:00", "09:00");
        Activity b = stop("B", 1, 0.01, "09:30", "10:30");
        Activity c = stop("C", 1, 0.02, "11:00", "12:00");

        AssistantTripOptimizer.Plan plan = optimizer.optimize(trip, List.of(a, b, c), List.of(), List.of(), null, START, AssistantTripOptimizer.Options.NONE);

        assertThat(plan.worthIt()).isFalse();
        assertThat(plan.changes()).isEmpty();
    }

    @Test
    void skipsDaysThatAreOver() {
        Trip trip = trip(2);
        Activity a = stop("A", 1, 0.0, "08:00", "09:00");
        Activity far = stop("Far", 1, 0.090, "10:00", "11:00");
        Activity mid = stop("Mid", 1, 0.045, "12:00", "13:00");

        AssistantTripOptimizer.Plan plan = optimizer.optimize(trip, List.of(a, far, mid), List.of(), List.of(), null, START.plusDays(1), AssistantTripOptimizer.Options.NONE);

        assertThat(plan.days()).containsExactly(2);
        assertThat(plan.changes()).isEmpty();
    }

    @Test
    void neverMovesAPinnedStopOrAKeptOne() {
        Trip trip = trip(1);
        Activity a = stop("A", 1, 0.0, "08:00", "09:00");
        Activity far = stop("Far", 1, 0.090, "10:00", "11:00");
        far.setIsPinned(true);
        Activity mid = stop("Mid", 1, 0.045, "12:00", "13:00");
        Activity end = stop("End", 1, 0.0, "14:00", "15:00");
        List<Activity> all = List.of(a, far, mid, end);

        AssistantTripOptimizer.Plan pinned = optimizer.optimize(trip, all, List.of(), List.of(), null, START,
                AssistantTripOptimizer.Options.NONE);
        assertThat(pinned.changes()).extracting(AssistantTripOptimizer.Change::activityName).doesNotContain("Far");

        AssistantTripOptimizer.Plan kept = optimizer.optimize(trip, all, List.of(), List.of(), null, START,
                new AssistantTripOptimizer.Options(Set.of(mid.getId()), Set.of(), false));
        assertThat(kept.changes()).extracting(AssistantTripOptimizer.Change::activityName).doesNotContain("Far", "Mid");
    }

    @Test
    void skipsKeptDays() {
        Trip trip = trip(2);
        Activity a = stop("A", 1, 0.0, "08:00", "09:00");
        Activity far = stop("Far", 1, 0.090, "10:00", "11:00");
        Activity mid = stop("Mid", 1, 0.045, "12:00", "13:00");

        AssistantTripOptimizer.Plan plan = optimizer.optimize(trip, List.of(a, far, mid), List.of(), List.of(), null, START,
                new AssistantTripOptimizer.Options(Set.of(), Set.of(1), false));

        assertThat(plan.days()).containsExactly(2);
        assertThat(plan.changes()).isEmpty();
    }

    @Test
    void fitsAWishAfterTheClosestDaysLastStop() {
        Trip trip = trip(2);
        Activity a = stop("A", 1, 0.0, "08:00", "09:00");
        Activity b = stop("B", 1, 0.01, "09:30", "10:30");
        Activity c = stop("C", 2, 0.2, "08:00", "09:00");
        TripWishlistItem nearDayOne = wish("Wish", 0.005);
        TripWishlistItem farAway = wish("Hà Nội", 3.0);

        AssistantTripOptimizer.Plan plan = optimizer.optimize(trip, List.of(a, b, c), List.of(nearDayOne, farAway),
                List.of(), null, START, new AssistantTripOptimizer.Options(Set.of(), Set.of(), true));

        assertThat(plan.worthIt()).isTrue();
        assertThat(plan.changes()).singleElement().satisfies(change -> {
            assertThat(change.addsWish()).isTrue();
            assertThat(change.wishlistItemId()).isEqualTo(nearDayOne.getId());
            assertThat(change.toDay()).isEqualTo(1);
            assertThat(change.fromDay()).isZero();
            assertThat(change.toStart()).isAfterOrEqualTo(LocalTime.of(10, 30));
            assertThat(change.toEnd()).isEqualTo(change.toStart().plusMinutes(60));
        });
    }

    @Test
    void reportsGapsMissingMealsAndEmptyDays() {
        Trip trip = trip(2);
        Activity morning = stop("Morning", 1, 0.0, "08:00", "10:00");
        Activity evening = stop("Evening", 1, 0.01, "15:00", "17:00");

        AssistantTripOptimizer.Plan plan = optimizer.optimize(trip, List.of(morning, evening), List.of(), List.of(),
                null, START, new AssistantTripOptimizer.Options(Set.of(), Set.of(), false, true, List.of()));

        assertThat(plan.holes()).extracting(AssistantTripOptimizer.Hole::day, AssistantTripOptimizer.Hole::kind)
                .contains(org.assertj.core.groups.Tuple.tuple(1, "GAP"), org.assertj.core.groups.Tuple.tuple(1, "LUNCH"),
                        org.assertj.core.groups.Tuple.tuple(1, "DINNER"), org.assertj.core.groups.Tuple.tuple(2, "EMPTY_DAY"));
        AssistantTripOptimizer.Hole gap = plan.holes().stream().filter(h -> h.kind().equals("GAP")).findFirst().orElseThrow();
        assertThat(gap.start()).isEqualTo(LocalTime.of(10, 0));
        assertThat(gap.end()).isEqualTo(LocalTime.of(15, 0));
        assertThat(gap.nearActivityId()).isEqualTo(morning.getId());
    }

    @Test
    void putsAChosenPlaceInAFreeHourOnly() {
        Trip trip = trip(1);
        Activity morning = stop("Morning", 1, 0.0, "08:00", "10:00");
        Activity evening = stop("Evening", 1, 0.01, "15:00", "17:00");
        AssistantTripOptimizer.NewStop lunch = new AssistantTripOptimizer.NewStop(UUID.randomUUID(), "Bún chả", 16.0,
                108.005, true, 1, LocalTime.of(12, 0));
        AssistantTripOptimizer.NewStop clash = new AssistantTripOptimizer.NewStop(UUID.randomUUID(), "Clash", 16.0,
                108.005, false, 1, LocalTime.of(9, 30));
        AssistantTripOptimizer.NewStop far = new AssistantTripOptimizer.NewStop(UUID.randomUUID(), "Far", 21.0,
                105.8, false, 1, LocalTime.of(13, 30));

        AssistantTripOptimizer.Plan plan = optimizer.optimize(trip, List.of(morning, evening), List.of(),
                List.of(lunch, clash, far), null, START,
                new AssistantTripOptimizer.Options(Set.of(), Set.of(), false, true, List.of()));

        assertThat(plan.worthIt()).isTrue();
        assertThat(plan.changes()).singleElement().satisfies(change -> {
            assertThat(change.addsPlace()).isTrue();
            assertThat(change.placeId()).isEqualTo(lunch.placeId());
            assertThat(change.toStart()).isEqualTo(LocalTime.of(12, 0));
            assertThat(change.toEnd()).isEqualTo(LocalTime.of(13, 0));
        });
        assertThat(plan.holes()).extracting(AssistantTripOptimizer.Hole::kind).doesNotContain("LUNCH");
    }

    @Test
    void versionChangesWhenAStopMoves() {
        Activity a = stop("A", 1, 0.0, "08:00", "09:00");
        String before = AssistantTripOptimizer.version(List.of(a), List.of());
        a.setStartTime(LocalTime.of(8, 30));
        assertThat(AssistantTripOptimizer.version(List.of(a), List.of())).isNotEqualTo(before);
    }

    private static AssistantTripOptimizer.Change change(AssistantTripOptimizer.Plan plan, String name) {
        return plan.changes().stream().filter(c -> c.activityName().equals(name)).findFirst().orElseThrow();
    }

    private static Trip trip(int days) {
        Trip trip = new Trip();
        trip.setId(UUID.randomUUID());
        trip.setStartDate(START);
        trip.setEndDate(START.plusDays(days - 1L));
        return trip;
    }

    private static TripWishlistItem wish(String name, double lng) {
        TripWishlistItem wish = new TripWishlistItem();
        wish.setId(UUID.randomUUID());
        wish.setName(name);
        wish.setLat(BigDecimal.valueOf(16.0));
        wish.setLng(BigDecimal.valueOf(108.0 + lng));
        return wish;
    }

    private static Activity stop(String name, int day, double lng, String start, String end) {
        Activity activity = new Activity();
        activity.setId(UUID.randomUUID());
        activity.setName(name);
        activity.setDayNumber(day);
        activity.setLat(BigDecimal.valueOf(16.0));
        activity.setLng(BigDecimal.valueOf(108.0 + lng));
        activity.setStartTime(LocalTime.parse(start));
        activity.setEndTime(LocalTime.parse(end));
        activity.setCategory("attraction");
        return activity;
    }
}
