package com.ds.goroute.service.trip;

import com.ds.goroute.entity.Activity;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

class ActivityTimeShifterTest {

    private static Activity activity(String start, String end, Integer endDay) {
        return Activity.builder().dayNumber(2).endDayNumber(endDay)
                .startTime(start == null ? null : LocalTime.parse(start))
                .endTime(end == null ? null : LocalTime.parse(end)).build();
    }

    @Test
    void movesStartAndEndTogether() {
        assertThat(ActivityTimeShifter.shift(activity("14:00", "15:30", null), 45))
                .contains(new ActivityTimeShifter.Times(LocalTime.of(14, 45), LocalTime.of(16, 15)));
        assertThat(ActivityTimeShifter.shift(activity("14:00", null, 2), -30))
                .contains(new ActivityTimeShifter.Times(LocalTime.of(13, 30), null));
    }

    @Test
    void theEndMayPassMidnightButTheStartMayNot() {
        assertThat(ActivityTimeShifter.shift(activity("22:30", "23:30", null), 60))
                .contains(new ActivityTimeShifter.Times(LocalTime.of(23, 30), LocalTime.of(0, 30)));
        assertThat(ActivityTimeShifter.shift(activity("23:30", "23:50", null), 30)).isEmpty();
        assertThat(ActivityTimeShifter.shift(activity("00:10", null, null), -30)).isEmpty();
    }

    @Test
    void aStayOverSeveralDaysKeepsItsCheckOutAndAnUntimedActivityIsLeftAlone() {
        assertThat(ActivityTimeShifter.shift(activity("14:00", "11:00", 4), 60))
                .contains(new ActivityTimeShifter.Times(LocalTime.of(15, 0), LocalTime.of(11, 0)));
        assertThat(ActivityTimeShifter.shift(activity(null, null, null), 60))
                .contains(new ActivityTimeShifter.Times(null, null));
    }
}
