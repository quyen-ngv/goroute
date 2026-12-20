package com.ds.goroute.service.trip;

import com.ds.goroute.entity.Activity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DayOrderRetimerTest {

    private static Activity activity(String start, String end) {
        Activity activity = new Activity();
        activity.setId(UUID.randomUUID());
        activity.setStartTime(start == null ? null : LocalTime.parse(start));
        activity.setEndTime(end == null ? null : LocalTime.parse(end));
        return activity;
    }

    @Test
    @DisplayName("Swapping two stops keeps the day's start, each stop's length and the gap after each position")
    void swapKeepsStartLengthsAndGaps() {
        Activity museum = activity("09:00", "11:00");
        Activity coffee = activity("11:30", "12:00");
        Activity lunch = activity("12:30", "13:30");

        List<DayOrderRetimer.Slot> slots = DayOrderRetimer.retime(List.of(coffee, museum, lunch)).orElseThrow();

        assertThat(slots).extracting(DayOrderRetimer.Slot::activityId)
                .containsExactly(coffee.getId(), museum.getId(), lunch.getId());
        assertThat(slots).extracting(DayOrderRetimer.Slot::startTime).containsExactly(
                LocalTime.of(9, 0), LocalTime.of(10, 0), LocalTime.of(12, 30));
        assertThat(slots).extracting(DayOrderRetimer.Slot::endTime).containsExactly(
                LocalTime.of(9, 30), LocalTime.of(12, 0), LocalTime.of(13, 30));
        assertThat(slots).extracting(DayOrderRetimer.Slot::sortOrder).containsExactly(0, 1, 2);
    }

    @Test
    @DisplayName("Untimed stops keep no time and only take a sort order")
    void untimedStopsTakeOnlyASortOrder() {
        Activity first = activity("08:00", null);
        Activity second = activity("10:00", null);
        Activity untimed = activity(null, null);

        List<DayOrderRetimer.Slot> slots = DayOrderRetimer.retime(List.of(second, first, untimed)).orElseThrow();

        assertThat(slots).extracting(DayOrderRetimer.Slot::startTime)
                .containsExactly(LocalTime.of(8, 0), LocalTime.of(10, 0), null);
        assertThat(slots).extracting(DayOrderRetimer.Slot::endTime).containsOnlyNulls();
    }

    @Test
    @DisplayName("Reordering stops that share a time changes only their sort order")
    void tiesKeepTheirTimes() {
        Activity a = activity("09:00", "10:00");
        Activity b = activity("09:00", "09:30");

        List<DayOrderRetimer.Slot> slots = DayOrderRetimer.retime(List.of(b, a)).orElseThrow();

        assertThat(slots).extracting(DayOrderRetimer.Slot::endTime)
                .containsExactly(LocalTime.of(9, 30), LocalTime.of(10, 0));
        assertThat(slots).extracting(DayOrderRetimer.Slot::sortOrder).containsExactly(0, 1);
    }

    @Test
    @DisplayName("A stop that ends after midnight cannot be retimed")
    void refusesAStopEndingPastMidnight() {
        Activity bar = activity("22:00", "01:00");
        Activity dinner = activity("19:00", "21:00");

        assertThat(DayOrderRetimer.retime(List.of(bar, dinner))).isEmpty();
    }
}
