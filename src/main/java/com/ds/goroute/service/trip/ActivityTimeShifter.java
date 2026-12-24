package com.ds.goroute.service.trip;

import com.ds.goroute.entity.Activity;

import java.time.LocalTime;
import java.util.Optional;

/**
 * New times for an activity when a day runs late or early (E02-S02.6c). The activity stays on its
 * day, so its start may not leave it; its end may pass midnight, as an evening activity's can.
 */
public final class ActivityTimeShifter {

    private static final int MINUTES_PER_DAY = 24 * 60;

    public record Times(LocalTime start, LocalTime end) {
    }

    private ActivityTimeShifter() {
    }

    /**
     * @return the shifted times; an activity with no start time keeps what it has. Empty when the
     *         start would fall on another day
     */
    public static Optional<Times> shift(Activity activity, int minutes) {
        if (activity.getStartTime() == null) {
            return Optional.of(new Times(null, activity.getEndTime()));
        }
        int start = minutesOf(activity.getStartTime()) + minutes;
        if (start < 0 || start >= MINUTES_PER_DAY) return Optional.empty();
        // The end of a stay over several days is a check-out on another day: a late afternoon
        // today does not move it.
        boolean endsOnAnotherDay = activity.getEndDayNumber() != null
                && !activity.getEndDayNumber().equals(activity.getDayNumber());
        LocalTime end = activity.getEndTime() == null || endsOnAnotherDay
                ? activity.getEndTime()
                : timeOf(Math.floorMod(minutesOf(activity.getEndTime()) + minutes, MINUTES_PER_DAY));
        return Optional.of(new Times(timeOf(start), end));
    }

    private static int minutesOf(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }

    private static LocalTime timeOf(int minutes) {
        return LocalTime.of(minutes / 60, minutes % 60);
    }
}
