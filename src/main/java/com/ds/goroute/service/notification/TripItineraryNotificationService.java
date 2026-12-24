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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class TripItineraryNotificationService {

    static final ZoneId DEFAULT_TRIP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    static final LocalTime DEFAULT_TRIP_START_TIME = LocalTime.of(9, 0);
    /** A day's wrap-up (and the trip's end) goes out at 21:00, or after the last stop when that runs later. */
    static final LocalTime DAY_END_TIME = LocalTime.of(21, 0);
    /** The day's plan goes out at 07:00, or {@link #DAY_PLAN_LEAD} before the first stop when that is earlier. */
    static final LocalTime DAY_PLAN_TIME = LocalTime.of(7, 0);
    static final Duration DAY_PLAN_LEAD = Duration.ofHours(1);
    /** Stops named in that notification; the rest are counted. */
    static final int DAY_PLAN_STOPS_NAMED = 3;
    static final Duration DEFAULT_ITEM_DURATION = Duration.ofHours(1);
    static final Duration DELIVERY_GRACE = Duration.ofMinutes(10);
    static final Duration UPCOMING_LEAD = Duration.ofMinutes(15);
    static final Duration TRANSPORT_PREPARATION_LEAD = Duration.ofMinutes(30);
    static final Duration BOOKING_PREPARATION_LEAD = Duration.ofHours(2);
    static final Duration SUMMARY_DELAY = Duration.ofMinutes(5);

    private static final List<TripLeadReminder> LEAD_REMINDERS = List.of(
            new TripLeadReminder(NotificationType.TRIP_STARTS_IN_ONE_WEEK, Duration.ofDays(7)),
            new TripLeadReminder(NotificationType.TRIP_STARTS_IN_THREE_DAYS, Duration.ofDays(3)),
            new TripLeadReminder(NotificationType.TRIP_STARTS_IN_TWO_DAYS, Duration.ofDays(2)),
            new TripLeadReminder(NotificationType.TRIP_STARTS_IN_ONE_DAY, Duration.ofDays(1)),
            new TripLeadReminder(NotificationType.TRIP_STARTS_IN_TWO_HOURS, Duration.ofHours(2))
    );

    private final TripRepository tripRepository;
    private final TripMemberRepository tripMemberRepository;
    private final ActivityRepository activityRepository;
    private final ExpenseRepository expenseRepository;
    private final ExpenseSplitRepository expenseSplitRepository;
    private final UserRepository userRepository;
    private final ScheduledNotificationSender notificationSender;
    private final TrackSharingService trackSharingService;
    private final TripDayWeatherAlerts weatherAlerts;

    public int processDueNotifications(Instant now) {
        LocalDate utcDate = now.atZone(ZoneOffset.UTC).toLocalDate();
        List<Trip> candidates = tripRepository.findNotificationCandidates(
                utcDate.minusDays(2),
                utcDate.plusDays(9)
        );

        int delivered = 0;
        for (Trip trip : candidates) {
            try {
                delivered += processTrip(trip, now);
            } catch (RuntimeException exception) {
                log.error(
                        "Failed to process itinerary notifications for trip {}",
                        trip.getId(),
                        exception
                );
            }
        }
        return delivered;
    }

    int processTrip(Trip trip, Instant now) {
        if (trip.getStatus() == TripStatus.CANCELLED) {
            return 0;
        }

        ZoneId zone = resolveZone(trip.getTimezone());
        List<Activity> activities = activityRepository.findByTripId(trip.getId());
        List<ScheduledItem> items = buildScheduledItems(trip, zone, activities);
        ZonedDateTime tripStart = resolveTripStart(trip, items, zone);
        ZonedDateTime tripEnd = resolveDayEnd(trip.getEndDate(), items, zone);
        Set<UUID> recipients = resolveRecipients(trip);
        if (recipients.isEmpty()) {
            return 0;
        }

        List<DayPlan> dayPlans = buildDayPlans(trip, activities, items, zone);
        int delivered = 0;
        for (TripLeadReminder reminder : LEAD_REMINDERS) {
            ZonedDateTime reminderAt = tripStart.minus(reminder.lead());
            if (reminder.type() == NotificationType.TRIP_STARTS_IN_TWO_HOURS
                    && (hasItemPreparationAt(items, reminderAt) || hasDayPlanAt(dayPlans, reminderAt))) {
                continue;
            }
            delivered += dispatchToRecipients(
                    trip,
                    recipients,
                    reminder.type(),
                    reminderAt,
                    now,
                    startingAt(tripData(trip, "/trip/" + trip.getId()), tripStart),
                    null
            );
        }

        delivered += dispatchToRecipients(
                trip,
                recipients,
                NotificationType.TRIP_STARTED,
                tripStart,
                now,
                tripData(trip, "/trip/" + trip.getId()),
                null
        );

        for (int index = 0; index < items.size(); index++) {
            ScheduledItem item = items.get(index);
            ScheduledItem nextItem = index + 1 < items.size() ? items.get(index + 1) : null;
            Map<String, Object> itemData = itemData(trip, item, nextItem);

            Duration preparationLead = preparationLead(item.activity());
            if (preparationLead != null) {
                itemData.put("preparationLeadMinutes", preparationLead.toMinutes());
                delivered += dispatchToRecipients(
                        trip,
                        recipients,
                        NotificationType.ITINERARY_ITEM_PREPARATION,
                        item.startsAt().minus(preparationLead),
                        now,
                        itemData,
                        item.activity().getId()
                );
            }

            delivered += dispatchToRecipients(
                    trip,
                    recipients,
                    NotificationType.ITINERARY_ITEM_UPCOMING,
                    item.startsAt().minus(UPCOMING_LEAD),
                    now,
                    itemData,
                    item.activity().getId()
            );
        }

        delivered += dispatchDayPlans(trip, recipients, dayPlans, now);
        delivered += dispatchDayEnds(trip, recipients, items, zone, now);
        delivered += dispatchWeatherAlerts(trip, recipients, activities, zone, now);

        delivered += dispatchToRecipients(
                trip,
                recipients,
                NotificationType.TRIP_ENDED,
                tripEnd,
                now,
                tripData(trip, "/trip/" + trip.getId()),
                null
        );

        ZonedDateTime summaryAt = tripEnd.plus(SUMMARY_DELAY);
        if (isDue(summaryAt, now)) {
            TripTotals totals = calculateTripTotals(trip, activities);
            Map<UUID, Long> distanceByUser = trackSharingService.distanceByUser(trip.getId());
            for (UUID recipientId : recipients) {
                Map<String, Object> data = summaryData(trip, recipientId, totals);
                Long distanceM = distanceByUser.get(recipientId);
                if (distanceM != null) {
                    // Travel tracker (P4): only people who recorded get a distance.
                    data.put("distanceKm", String.format(Locale.ROOT, "%.1f", distanceM / 1000d));
                }
                if (sendOnce(
                        trip,
                        recipientId,
                        NotificationType.TRIP_SUMMARY,
                        summaryAt,
                        data,
                        null
                )) {
                    delivered++;
                }
            }
        }

        return delivered;
    }

    private boolean hasItemPreparationAt(List<ScheduledItem> items, ZonedDateTime scheduledAt) {
        Instant target = scheduledAt.toInstant();
        return items.stream().anyMatch(item -> {
            Duration lead = preparationLead(item.activity());
            return lead != null && item.startsAt().minus(lead).toInstant().equals(target);
        });
    }

    private int dispatchToRecipients(Trip trip,
                                     Set<UUID> recipients,
                                     NotificationType type,
                                     ZonedDateTime scheduledAt,
                                     Instant now,
                                     Map<String, Object> data,
                                     UUID activityId) {
        if (!isDue(scheduledAt, now)) {
            return 0;
        }

        int delivered = 0;
        for (UUID recipientId : recipients) {
            if (sendOnce(trip, recipientId, type, scheduledAt, data, activityId)) {
                delivered++;
            }
        }
        return delivered;
    }

    /** One push in the morning of each itinerary day that has stops, opening that day of the trip. */
    private int dispatchDayPlans(Trip trip, Set<UUID> recipients, List<DayPlan> dayPlans, Instant now) {
        int delivered = 0;
        for (DayPlan plan : dayPlans) {
            if (!isDue(plan.sendAt(), now)) {
                continue;
            }
            Map<String, Object> data = tripData(trip, "/trip/" + trip.getId() + "?day=" + plan.dayNumber());
            data.put("dayNumber", plan.dayNumber());
            data.put("stopsCount", plan.stops().size());
            data.put("dayStops", dayStopsText(plan.stops()));
            for (UUID recipientId : recipients) {
                // Keyed by date, not time: moving the day's first stop must not send a second plan.
                if (sendOnce(trip, recipientId, NotificationType.TRIP_DAY_PLAN, plan.sendAt(), data,
                        trip.getId().toString(), plan.day().toString())) {
                    delivered++;
                }
            }
        }
        return delivered;
    }

    /**
     * The days of the trip that have stops picked as a place, timed or not. Bare transport legs
     * and free-text items are left out, as in the other itinerary pushes.
     */
    private List<DayPlan> buildDayPlans(Trip trip,
                                        List<Activity> activities,
                                        List<ScheduledItem> items,
                                        ZoneId zone) {
        if (trip.getStartDate() == null || trip.getEndDate() == null) {
            return List.of();
        }
        Map<Integer, List<Activity>> stopsByDay = new TreeMap<>();
        for (Activity activity : activities) {
            if (activity.getDayNumber() != null
                    && activity.getDayNumber() >= 1
                    && !Boolean.TRUE.equals(activity.getIsStartingPoint())
                    && !isTransport(activity)
                    && activity.getName() != null && !activity.getName().isBlank()
                    && hasPlace(activity)) {
                stopsByDay.computeIfAbsent(activity.getDayNumber(), day -> new ArrayList<>()).add(activity);
            }
        }

        List<DayPlan> plans = new ArrayList<>();
        stopsByDay.forEach((dayNumber, stops) -> {
            LocalDate day = trip.getStartDate().plusDays(dayNumber - 1L);
            if (day.isAfter(trip.getEndDate())) {
                return;
            }
            stops.sort(Comparator
                    .comparing(Activity::getStartTime, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(Activity::getSortOrder, Comparator.nullsLast(Comparator.naturalOrder())));
            plans.add(new DayPlan(day, dayNumber, resolveDayPlanTime(day, items, zone), List.copyOf(stops)));
        });
        return plans;
    }

    /** 07:00, or an hour before the day's first timed item when that is earlier, never the day before. */
    private ZonedDateTime resolveDayPlanTime(LocalDate day, List<ScheduledItem> items, ZoneId zone) {
        ZonedDateTime sendAt = ZonedDateTime.of(day, DAY_PLAN_TIME, zone);
        for (ScheduledItem item : items) {
            if (!item.startsAt().toLocalDate().equals(day)) {
                continue;
            }
            ZonedDateTime beforeItem = item.startsAt().minus(DAY_PLAN_LEAD);
            if (beforeItem.isBefore(sendAt)) {
                sendAt = beforeItem;
            }
        }
        ZonedDateTime midnight = day.atStartOfDay(zone);
        return sendAt.isBefore(midnight) ? midnight : sendAt;
    }

    /** "08:00 Name · 10:30 Name · Name · +2", the same in every language. */
    private static String dayStopsText(List<Activity> stops) {
        List<String> parts = new ArrayList<>();
        for (Activity stop : stops.subList(0, Math.min(DAY_PLAN_STOPS_NAMED, stops.size()))) {
            String name = stop.getName().trim();
            parts.add(stop.getStartTime() == null
                    ? name
                    : String.format(Locale.ROOT, "%02d:%02d %s",
                            stop.getStartTime().getHour(), stop.getStartTime().getMinute(), name));
        }
        if (stops.size() > DAY_PLAN_STOPS_NAMED) {
            parts.add("+" + (stops.size() - DAY_PLAN_STOPS_NAMED));
        }
        return String.join(" · ", parts);
    }

    private boolean hasDayPlanAt(List<DayPlan> dayPlans, ZonedDateTime scheduledAt) {
        Instant target = scheduledAt.toInstant();
        return dayPlans.stream().anyMatch(plan -> plan.sendAt().toInstant().equals(target));
    }

    /**
     * One wrap-up per itinerary day instead of a push after every stop. The last day gets
     * TRIP_ENDED instead, so it never receives two end-of-day pushes.
     */
    private int dispatchDayEnds(Trip trip,
                                Set<UUID> recipients,
                                List<ScheduledItem> items,
                                ZoneId zone,
                                Instant now) {
        Set<LocalDate> days = new TreeSet<>();
        for (ScheduledItem item : items) {
            LocalDate day = item.startsAt().toLocalDate();
            if (!day.isBefore(trip.getStartDate()) && day.isBefore(trip.getEndDate())) {
                days.add(day);
            }
        }

        int delivered = 0;
        for (LocalDate day : days) {
            ZonedDateTime dayEnd = resolveDayEnd(day, items, zone);
            if (!isDue(dayEnd, now)) {
                continue;
            }
            Map<String, Object> data = tripData(trip, "/trip/" + trip.getId());
            data.put("dayNumber", ChronoUnit.DAYS.between(trip.getStartDate(), day) + 1);
            for (UUID recipientId : recipients) {
                // Keyed by date, not time: moving the day's last stop must not send a second wrap-up.
                if (sendOnce(trip, recipientId, NotificationType.TRIP_DAY_ENDED, dayEnd, data,
                        trip.getId().toString(), day.toString())) {
                    delivered++;
                }
            }
        }
        return delivered;
    }

    /**
     * The evening-before weather alert of each trip day whose forecast calls for one (see
     * {@link TripDayWeatherAlerts}). Keyed by the day, so a forecast that keeps saying rain
     * while the job reruns inside the delivery window still sends once.
     */
    private int dispatchWeatherAlerts(Trip trip,
                                      Set<UUID> recipients,
                                      List<Activity> activities,
                                      ZoneId zone,
                                      Instant now) {
        List<TripDayWeatherAlerts.DueAlert> alerts =
                weatherAlerts.due(trip, activities, zone, sendAt -> isDue(sendAt, now));
        if (alerts.isEmpty()) {
            return 0;
        }
        Set<UUID> alertRecipients = weatherAlerts.recipients(recipients);
        int delivered = 0;
        for (TripDayWeatherAlerts.DueAlert alert : alerts) {
            Map<String, Object> data = tripData(
                    trip, "/trip/" + trip.getId() + "?day=" + alert.dayNumber());
            data.put("dayNumber", alert.dayNumber());
            data.putAll(alert.data());
            for (UUID recipientId : alertRecipients) {
                if (sendOnce(trip, recipientId, NotificationType.TRIP_DAY_WEATHER_ALERT, alert.sendAt(),
                        data, trip.getId().toString(), alert.day().toString())) {
                    delivered++;
                }
            }
        }
        return delivered;
    }

    private boolean sendOnce(Trip trip,
                             UUID recipientId,
                             NotificationType type,
                             ZonedDateTime scheduledAt,
                             Map<String, Object> data,
                             UUID activityId) {
        String subject = activityId != null ? activityId.toString() : trip.getId().toString();
        return sendOnce(trip, recipientId, type, scheduledAt, data, subject,
                String.valueOf(scheduledAt.toInstant().getEpochSecond()));
    }

    private boolean sendOnce(Trip trip,
                             UUID recipientId,
                             NotificationType type,
                             ZonedDateTime scheduledAt,
                             Map<String, Object> data,
                             String subject,
                             String occurrence) {
        String eventKey = String.join(
                ":",
                trip.getId().toString(),
                type.name(),
                subject,
                occurrence
        );
        return notificationSender.sendOnce(
                recipientId,
                trip.getId(),
                type,
                eventKey,
                scheduledAt,
                data
        );
    }

    private boolean isDue(ZonedDateTime scheduledAt, Instant now) {
        Instant scheduled = scheduledAt.toInstant();
        return !scheduled.isAfter(now) && !scheduled.isBefore(now.minus(DELIVERY_GRACE));
    }

    private Set<UUID> resolveRecipients(Trip trip) {
        Set<UUID> recipients = new LinkedHashSet<>();
        if (trip.getOwnerId() != null) {
            recipients.add(trip.getOwnerId());
        }
        for (TripMember member : tripMemberRepository.findByTripId(trip.getId())) {
            if (member.getUserId() != null && member.getStatus() == MemberStatus.ACCEPTED) {
                recipients.add(member.getUserId());
            }
        }
        return recipients;
    }

    private List<ScheduledItem> buildScheduledItems(Trip trip,
                                                    ZoneId zone,
                                                    List<Activity> activities) {
        List<ScheduledItem> items = new ArrayList<>();
        for (Activity activity : activities) {
            if (!isNotifiableItineraryItem(activity)) {
                continue;
            }
            ZonedDateTime startsAt = activityStart(trip, activity, zone);
            if (startsAt == null) {
                continue;
            }
            items.add(new ScheduledItem(activity, startsAt, explicitActivityEnd(trip, activity, zone)));
        }
        items.sort(Comparator.comparing(ScheduledItem::startsAt));
        return items;
    }

    private boolean isNotifiableItineraryItem(Activity activity) {
        return activity.getDayNumber() != null
                && activity.getStartTime() != null
                && !Boolean.TRUE.equals(activity.getIsStartingPoint())
                && hasPlace(activity);
    }

    /** Only stops picked as a place notify; free-text items and bare transport legs stay silent. */
    private boolean hasPlace(Activity activity) {
        return (activity.getPlaceId() != null && !activity.getPlaceId().isBlank())
                || activity.getCustomPlaceId() != null
                || activity.getPlaceRefId() != null;
    }

    private Duration preparationLead(Activity activity) {
        if (activity.getBookingId() != null) {
            return BOOKING_PREPARATION_LEAD;
        }
        if (isTransport(activity)) {
            return TRANSPORT_PREPARATION_LEAD;
        }
        return null;
    }

    private boolean isTransport(Activity activity) {
        return "transport".equalsIgnoreCase(activity.getCategory());
    }

    private ZonedDateTime activityStart(Trip trip, Activity activity, ZoneId zone) {
        if (activity.getStartingPointDate() != null) {
            return activity.getStartingPointDate().atZone(zone);
        }
        if (trip.getStartDate() == null || activity.getDayNumber() == null || activity.getStartTime() == null) {
            return null;
        }
        LocalDate date = trip.getStartDate().plusDays(Math.max(0, activity.getDayNumber() - 1L));
        return ZonedDateTime.of(date, activity.getStartTime(), zone);
    }

    private ZonedDateTime explicitActivityEnd(Trip trip, Activity activity, ZoneId zone) {
        if (trip.getStartDate() == null || activity.getEndTime() == null) {
            return null;
        }
        int endDayNumber = activity.getEndDayNumber() != null
                ? activity.getEndDayNumber()
                : activity.getDayNumber();
        LocalDate date = trip.getStartDate().plusDays(Math.max(0, endDayNumber - 1L));
        ZonedDateTime end = ZonedDateTime.of(date, activity.getEndTime(), zone);
        ZonedDateTime start = activityStart(trip, activity, zone);
        if (start != null && !end.isAfter(start) && activity.getEndDayNumber() == null) {
            end = end.plusDays(1);
        }
        return end;
    }

    private ZonedDateTime resolveTripStart(Trip trip, List<ScheduledItem> items, ZoneId zone) {
        if (trip.getStartingPointTime() != null) {
            return trip.getStartingPointTime().atZone(zone);
        }
        if (!items.isEmpty() && items.get(0).startsAt().toLocalDate().equals(trip.getStartDate())) {
            return items.get(0).startsAt();
        }
        return ZonedDateTime.of(trip.getStartDate(), DEFAULT_TRIP_START_TIME, zone);
    }

    /**
     * 21:00 on {@code day}, or the end of that day's last stop when it finishes later. A stop
     * that runs past midnight (an overnight stay) counts from its start, so it cannot push the
     * wrap-up into the next morning.
     */
    private ZonedDateTime resolveDayEnd(LocalDate day, List<ScheduledItem> items, ZoneId zone) {
        ZonedDateTime end = ZonedDateTime.of(day, DAY_END_TIME, zone);
        ZonedDateTime nextMidnight = day.plusDays(1).atStartOfDay(zone);
        for (ScheduledItem item : items) {
            if (!item.startsAt().toLocalDate().equals(day)) {
                continue;
            }
            ZonedDateTime itemEnd = item.explicitEndsAt() != null
                    ? item.explicitEndsAt()
                    : item.startsAt().plus(DEFAULT_ITEM_DURATION);
            if (itemEnd.isAfter(nextMidnight)) {
                itemEnd = item.startsAt();
            }
            if (itemEnd.isAfter(end)) {
                end = itemEnd;
            }
        }
        return end;
    }

    /** Lets the push expire when the thing it reminds of has started; see FirebaseService. */
    private Map<String, Object> startingAt(Map<String, Object> data, ZonedDateTime startsAt) {
        data.put(NotificationDataKeys.STARTS_AT, startsAt.toOffsetDateTime().toString());
        return data;
    }

    private Map<String, Object> tripData(Trip trip, String deepLink) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("tripId", trip.getId().toString());
        data.put("tripName", trip.getName());
        data.put("deepLink", deepLink);
        return data;
    }

    private Map<String, Object> itemData(Trip trip,
                                         ScheduledItem item,
                                         ScheduledItem nextItem) {
        Activity activity = item.activity();
        Map<String, Object> data = tripData(
                trip,
                "/trip/" + trip.getId() + "/activities/" + activity.getId()
        );
        startingAt(data, item.startsAt());
        data.put("activityId", activity.getId().toString());
        data.put("itemName", activity.getName());
        data.put("itemKind", itemKind(activity));
        if (activity.getTransportMode() != null) {
            data.put("transportMode", activity.getTransportMode().name());
        }
        if (activity.getAddress() != null && !activity.getAddress().isBlank()) {
            data.put("startAddress", activity.getAddress());
        }
        if (activity.getEndAddress() != null && !activity.getEndAddress().isBlank()) {
            data.put("endAddress", activity.getEndAddress());
        }
        if (activity.getBookingId() != null) {
            data.put("bookingId", activity.getBookingId().toString());
            if (activity.getBookingSource() != null && !activity.getBookingSource().isBlank()) {
                data.put("bookingSource", activity.getBookingSource());
            }
        }
        if (nextItem != null) {
            data.put("nextItemName", nextItem.activity().getName());
            data.put("nextItemKind", itemKind(nextItem.activity()));
        }
        return data;
    }

    private String itemKind(Activity activity) {
        if (activity.getBookingId() != null) {
            return "booking";
        }
        if (isTransport(activity)) {
            return "transport";
        }
        if (activity.getPlaceId() != null
                || activity.getCustomPlaceId() != null
                || activity.getPlaceRefId() != null
                || (activity.getLat() != null && activity.getLng() != null)) {
            return "place";
        }
        return "activity";
    }

    private TripTotals calculateTripTotals(Trip trip, List<Activity> activities) {
        List<Expense> expenses = expenseRepository.findByTripId(trip.getId());
        BigDecimal totalExpense = expenses.stream()
                .map(this::expenseInTripCurrency)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long placesCount = activities.stream()
                .filter(activity -> !Boolean.TRUE.equals(activity.getIsStartingPoint()))
                .filter(activity -> !"transport".equalsIgnoreCase(activity.getCategory()))
                .filter(activity -> "place".equals(itemKind(activity)) || "booking".equals(itemKind(activity)))
                .count();
        return new TripTotals(expenses, totalExpense, placesCount);
    }

    private Map<String, Object> summaryData(Trip trip,
                                            UUID recipientId,
                                            TripTotals totals) {
        BigDecimal outstanding = BigDecimal.ZERO;
        Set<String> payeeNames = new LinkedHashSet<>();
        for (Expense expense : totals.expenses()) {
            if (isRecipientPayer(expense, recipientId)) {
                continue;
            }
            for (ExpenseSplit split : expenseSplitRepository.findByExpenseId(expense.getId())) {
                if (!recipientId.equals(split.getUserId()) || Boolean.TRUE.equals(split.getIsSettled())) {
                    continue;
                }
                outstanding = outstanding.add(splitInTripCurrency(expense, split));
                payeeNames.add(resolvePayeeName(expense));
            }
        }

        Map<String, Object> data = tripData(trip, "/trip/" + trip.getId() + "/budget");
        data.put("totalExpense", decimalText(totals.totalExpense()));
        data.put("currency", trip.getCurrency() != null ? trip.getCurrency() : "");
        data.put("placesCount", totals.placesCount());
        data.put("outstandingAmount", decimalText(outstanding));
        data.put("hasOutstandingDebt", outstanding.compareTo(BigDecimal.ZERO) > 0);
        data.put("payeeNames", String.join(", ", payeeNames));
        return data;
    }

    private boolean isRecipientPayer(Expense expense, UUID recipientId) {
        return recipientId.equals(expense.getPaidBy());
    }

    private BigDecimal expenseInTripCurrency(Expense expense) {
        if (expense.getAmountInTripCurrency() != null) {
            return expense.getAmountInTripCurrency();
        }
        return expense.getAmount() != null ? expense.getAmount() : BigDecimal.ZERO;
    }

    private BigDecimal splitInTripCurrency(Expense expense, ExpenseSplit split) {
        if (split.getAmount() == null) {
            return BigDecimal.ZERO;
        }
        if (expense.getAmount() == null
                || expense.getAmount().compareTo(BigDecimal.ZERO) == 0
                || expense.getAmountInTripCurrency() == null) {
            return split.getAmount();
        }
        return split.getAmount()
                .multiply(expense.getAmountInTripCurrency())
                .divide(expense.getAmount(), 2, RoundingMode.HALF_UP);
    }

    private String resolvePayeeName(Expense expense) {
        if (expense.getPaidBy() != null) {
            return userRepository.findById(expense.getPaidBy())
                    .map(this::displayName)
                    .orElse("");
        }
        return expense.getPaidByGuestName() != null ? expense.getPaidByGuestName() : "";
    }

    private String displayName(User user) {
        if (user.getFullName() != null && !user.getFullName().isBlank()) {
            return user.getFullName();
        }
        if (user.getUsername() != null && !user.getUsername().isBlank()) {
            return user.getUsername();
        }
        return user.getEmail() != null ? user.getEmail() : "";
    }

    private String decimalText(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private ZoneId resolveZone(String timezone) {
        if (timezone == null || timezone.isBlank()) {
            return DEFAULT_TRIP_ZONE;
        }
        try {
            return ZoneId.of(timezone.trim());
        } catch (DateTimeException exception) {
            log.warn("Invalid timezone '{}' for trip notification; using {}", timezone, DEFAULT_TRIP_ZONE);
            return DEFAULT_TRIP_ZONE;
        }
    }

    record ScheduledItem(Activity activity,
                         ZonedDateTime startsAt,
                         ZonedDateTime explicitEndsAt) {
    }

    /** The stops of one itinerary day and when its morning push goes out. */
    private record DayPlan(LocalDate day, int dayNumber, ZonedDateTime sendAt, List<Activity> stops) {
    }

    private record TripLeadReminder(NotificationType type, Duration lead) {
    }

    private record TripTotals(List<Expense> expenses,
                              BigDecimal totalExpense,
                              long placesCount) {
    }
}
