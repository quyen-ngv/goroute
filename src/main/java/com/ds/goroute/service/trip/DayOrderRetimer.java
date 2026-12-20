package com.ds.goroute.service.trip;

import com.ds.goroute.entity.Activity;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * New times for a day whose activities a user dragged into a new order (E02-S02.6b). The
 * timeline orders a day by start time, so a new order is new times: the day still starts at
 * its earliest start, each activity keeps its own length, and the gap after each position in
 * the old schedule (the time to get somewhere) stays at that position. Activities with no
 * time take their order from {@code sort_order} only.
 */
public final class DayOrderRetimer {

    /** The times and sort order one activity gets; {@code endTime} stays null when it had none. */
    public record Slot(UUID activityId, LocalTime startTime, LocalTime endTime, int sortOrder) {
    }

    private DayOrderRetimer() {
    }

    /**
     * @param ordered the day's activities in the order the user wants
     * @return one slot per activity, in that order. The day ends when it ended before: the start,
     *         the lengths and the gaps add up to the same. Empty when an activity ends before it
     *         starts (past midnight), whose length cannot be kept
     */
    public static Optional<List<Slot>> retime(List<Activity> ordered) {
        boolean endsBeforeStart = ordered.stream().anyMatch(activity -> activity.getStartTime() != null
                && activity.getEndTime() != null && activity.getEndTime().isBefore(activity.getStartTime()));
        if (endsBeforeStart) return Optional.empty();
        List<Activity> before = ordered.stream()
                .filter(activity -> activity.getStartTime() != null)
                .sorted(Comparator.comparing(Activity::getStartTime))
                .toList();
        List<Activity> after = ordered.stream().filter(activity -> activity.getStartTime() != null).toList();

        List<Slot> slots = new ArrayList<>(ordered.size());
        int clock = before.isEmpty() ? 0 : minutes(before.get(0).getStartTime());
        int timedIndex = 0;
        for (int index = 0; index < ordered.size(); index++) {
            Activity activity = ordered.get(index);
            if (activity.getStartTime() == null) {
                slots.add(new Slot(activity.getId(), null, null, index));
                continue;
            }
            if (timedIndex > 0) clock += gapBefore(before, timedIndex);
            int start = clock;
            Integer end = activity.getEndTime() == null ? null : start + lengthMinutes(activity);
            slots.add(new Slot(activity.getId(), time(start), end == null ? null : time(end), index));
            clock = end == null ? start : end;
            timedIndex++;
        }
        // Times unchanged when the timed activities kept their order: only ties re-sort.
        if (after.equals(before)) {
            List<Slot> kept = new ArrayList<>(slots.size());
            for (int index = 0; index < ordered.size(); index++) {
                Activity activity = ordered.get(index);
                kept.add(new Slot(activity.getId(), activity.getStartTime(), activity.getEndTime(), index));
            }
            return Optional.of(kept);
        }
        return Optional.of(slots);
    }

    /** Minutes between the end of the activity at {@code position - 1} and the start of the next, in the old schedule. */
    private static int gapBefore(List<Activity> before, int position) {
        Activity previous = before.get(position - 1);
        int previousEnd = minutes(previous.getStartTime())
                + (previous.getEndTime() == null ? 0 : lengthMinutes(previous));
        return Math.max(0, minutes(before.get(position).getStartTime()) - previousEnd);
    }

    private static int lengthMinutes(Activity activity) {
        return minutes(activity.getEndTime()) - minutes(activity.getStartTime());
    }

    private static int minutes(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }

    private static LocalTime time(int minutes) {
        return LocalTime.of(minutes / 60, minutes % 60);
    }
}
