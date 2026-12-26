package com.ds.goroute.service.assistant;

import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripWishlistItem;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.repository.TripWishlistRepository;
import com.ds.goroute.utils.GeoDistance;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Re-orders a trip's stops so each day travels less: Pengoo's "tối ưu lịch trình". Deterministic,
 * so the tool's preview and the proposal built from it are the same plan, and the model can never
 * invent a change.
 *
 * <p>Only stops that are safe to move move: a timed stop with coordinates that is not a transport
 * leg, a stay, the starting point, a booking, an event, a backup option, a multi-day stop or one
 * already ticked done, a meal, or a stop planned for the evening or before 07:00 (a night market, a
 * sunrise). Everything else is a fixed point that keeps its day and time; stops are
 * re-ordered only between two fixed points, so a flight or a booked tour never moves. Days that are
 * already over are left alone.
 *
 * <p>Within a stretch the order is nearest-neighbour from where the day starts (the stay, the trip's
 * starting point) improved by 2-opt; the stops are then re-timed from the stretch's first start,
 * each keeping its own length, with an estimated ride between them. A stretch whose new times would
 * run into the next fixed point, or put a stop outside its place's opening hours, keeps its order. Over the whole trip a stop may also move to another
 * day whose stops are much closer to it, when that day is not already the busier one.
 *
 * <p>A stop an editor pinned ("Giữ cố định") never moves, and one run may keep more stops or whole
 * days as they are. When asked, the trip's wish list is fitted in too: each wish goes after the last
 * stop of the day whose stops are closest to it, when that day is in the same area, not full and the
 * wish still ends by {@link #LATEST_WISH_END}.
 *
 * <p>For filling, the run reports the day's holes: a free window of at least {@link #MIN_GAP_MINUTES}, an
 * empty day, a lunch or dinner with no place to eat. Pengoo picks catalogue places for them and runs
 * again with those places at set times; each goes in only when its hour is free, it ends by
 * {@link #LATEST_WISH_END}, it is in the day's area (when the day has one) and not already in the trip.
 */
@Component
@RequiredArgsConstructor
public class AssistantTripOptimizer {

    /** A plan is worth proposing only when it saves at least this share of the distance... */
    static final double MIN_GAIN_SHARE = 0.10;
    /** ...and at least this many kilometres. */
    static final double MIN_GAIN_KM = 2.0;
    /** A day's new order replaces the old one only when it saves this much. */
    static final double MIN_DAY_GAIN_KM = 0.5;
    /** A stop moves to another day only when that day's stops are this much closer, in km... */
    static final double MIN_MOVE_GAIN_KM = 3.0;
    /** ...and this share closer. */
    static final double MIN_MOVE_GAIN_SHARE = 0.4;
    /** Days further apart than this are different places, never rebalanced. */
    static final double SAME_AREA_KM = 30.0;
    static final int DEFAULT_STOP_MINUTES = 60;
    /** A day gets no wish once it has this many stops. */
    static final int MAX_STOPS_PER_DAY = 8;
    /** Where a wish starts on a day with no timed stop. */
    static final LocalTime FIRST_WISH_START = LocalTime.of(9, 0);
    /** A wish that would end after this does not fit the day. */
    static final LocalTime LATEST_WISH_END = LocalTime.of(22, 0);
    /** At most this many wishes are read. */
    static final int MAX_WISHES = 100;
    /** A free window this long between stops is a hole worth filling. */
    static final int MIN_GAP_MINUTES = 90;
    /** At most this many holes are reported, and this many new places taken, per run. */
    static final int MAX_HOLES = 12;
    static final LocalTime LUNCH_FROM = LocalTime.of(11, 0);
    static final LocalTime LUNCH_TO = LocalTime.of(14, 0);
    static final LocalTime DINNER_FROM = LocalTime.of(18, 0);
    static final LocalTime DINNER_TO = LocalTime.of(20, 30);
    /** Categories that count as a place to eat. */
    static final Set<String> FOOD_CATEGORIES = Set.of("restaurant", "cafe", "coffee", "food", "bar");
    /** A stop from this hour on, or before {@link #MORNING_FROM}, was planned for that light. */
    static final LocalTime EVENING_FROM = LocalTime.of(17, 0);
    static final LocalTime MORNING_FROM = LocalTime.of(7, 0);
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int MINUTE_STEP = 5;

    private final ActivityRepository activities;
    private final TripWishlistRepository wishlist;
    private final PlaceRepository places;

    /**
     * One stop that changes: its new day and times. {@code toEnd} is null when it had no end time.
     * A wish put on a day has {@code wishlistItemId} (= {@code activityId}), {@code fromDay} 0 and no
     * old times.
     */
    public record Change(UUID activityId, String activityName, int fromDay, int toDay,
                         LocalTime fromStart, LocalTime toStart, LocalTime fromEnd, LocalTime toEnd,
                         UUID wishlistItemId, UUID placeId) {
        public boolean movesDay() {
            return fromDay != toDay;
        }

        public boolean addsWish() {
            return wishlistItemId != null;
        }

        /** A catalogue place Pengoo chose for a hole, added as a new stop ({@code activityId} = the place). */
        public boolean addsPlace() {
            return placeId != null;
        }
    }

    /** A place Pengoo asks to put on a day at a time. */
    public record Fill(int day, LocalTime start, UUID placeId) {
    }

    /** A {@link Fill} with its catalogue place read. */
    record NewStop(UUID placeId, String name, double lat, double lng, boolean food, int day, LocalTime start) {
    }

    /**
     * A time worth filling: {@code kind} GAP, EMPTY_DAY, LUNCH or DINNER, with the stop just before it
     * (or after, or none) to search around.
     */
    public record Hole(int day, LocalTime start, LocalTime end, String kind, UUID nearActivityId, String nearName) {
    }

    /**
     * What one run must leave alone, whether it fits the wish list in, whether it reports holes, and
     * the places to put in them.
     */
    public record Options(Set<UUID> keepActivityIds, Set<Integer> keepDays, boolean fitWishlist,
                          boolean fillGaps, List<Fill> fills) {
        public static final Options NONE = new Options(Set.of(), Set.of(), false);

        public Options {
            keepActivityIds = keepActivityIds == null ? Set.of() : Set.copyOf(keepActivityIds);
            keepDays = keepDays == null ? Set.of() : Set.copyOf(keepDays);
            fills = fills == null ? List.of() : List.copyOf(fills);
        }

        public Options(Set<UUID> keepActivityIds, Set<Integer> keepDays, boolean fitWishlist) {
            this(keepActivityIds, keepDays, fitWishlist, false, List.of());
        }
    }

    /** The result: changes, distances in km before/after, and the version of the trip it was computed on. */
    public record Plan(List<Change> changes, double kmBefore, double kmAfter, String tripVersion,
                       List<Integer> days, boolean worthIt, List<Hole> holes) {
        public double kmSaved() {
            return Math.max(0, kmBefore - kmAfter);
        }
    }

    /** @param dayNumber only this day (no stop then changes day); null for the whole trip */
    public Plan optimize(Trip trip, Integer dayNumber, Options options) {
        List<Activity> all = activities.findByTripId(trip.getId());
        return optimize(trip, all, wishes(trip, options), newStops(options), dayNumber, today(trip), options);
    }

    /** The active catalogue places of the run's fills, with coordinates; others are dropped. */
    private List<NewStop> newStops(Options options) {
        if (options.fills().isEmpty() || places == null) return List.of();
        List<Fill> fills = options.fills().stream().limit(MAX_HOLES).toList();
        Map<UUID, Place> byId = new LinkedHashMap<>();
        for (Place place : places.findByIds(fills.stream().map(Fill::placeId).distinct().toList())) {
            byId.put(place.getId(), place);
        }
        List<NewStop> out = new ArrayList<>();
        for (Fill fill : fills) {
            Place place = byId.get(fill.placeId());
            if (place == null || place.getLatitude() == null || place.getLongitude() == null
                    || (place.getVisibilityStatus() != null
                    && place.getVisibilityStatus() != com.ds.goroute.type.PlaceVisibilityStatus.ACTIVE)) {
                continue;
            }
            boolean food = place.getPlaceGroup() == com.ds.goroute.type.PlaceGroup.FOOD_AND_DRINK;
            out.add(new NewStop(place.getId(), place.getTitle(), place.getLatitude().doubleValue(),
                    place.getLongitude().doubleValue(), food, fill.day(), fill.start()));
        }
        return out;
    }

    /** Opening hours of the trip's catalogue places, by place id. */
    private Map<UUID, Map<String, List<String>>> openHours(List<Activity> all) {
        List<UUID> ids = all.stream().map(Activity::getPlaceRefId).filter(Objects::nonNull).distinct().toList();
        Map<UUID, Map<String, List<String>>> out = new HashMap<>();
        if (ids.isEmpty() || places == null) return out;
        for (Place place : places.findByIds(ids)) out.put(place.getId(), PlaceDayHours.parse(place.getOpenHours()));
        return out;
    }

    /** The version the plan was computed on; a different one at apply time means the trip changed. */
    public String currentVersion(Trip trip, Options options) {
        return version(activities.findByTripId(trip.getId()), wishes(trip, options));
    }

    /** The plain wishes with coordinates (no backups), read only when the run fits them in. */
    private List<TripWishlistItem> wishes(Trip trip, Options options) {
        if (!options.fitWishlist() || wishlist == null) return List.of();
        return wishlist.findByTripId(trip.getId(), MAX_WISHES).stream()
                .filter(wish -> wish.getBackupForActivityId() == null && wish.getLat() != null && wish.getLng() != null)
                .toList();
    }

    Plan optimize(Trip trip, List<Activity> all, List<TripWishlistItem> wishes, List<NewStop> newStops,
                  Integer dayNumber, LocalDate today, Options options) {
        int dayCount = AssistantTripSnapshots.dayCount(trip);
        List<Integer> days = new ArrayList<>();
        for (int day = 1; day <= dayCount; day++) {
            if (dayNumber != null && day != dayNumber) continue;
            if (options.keepDays().contains(day)) continue;
            LocalDate date = AssistantTripSnapshots.dateOfDay(trip, day).orElse(null);
            if (date != null && date.isBefore(today)) continue;
            days.add(day);
        }
        Map<UUID, Map<String, List<String>>> hours = openHours(all);
        Map<Integer, DayOfWeek> weekdays = new HashMap<>();
        for (int day : days) {
            AssistantTripSnapshots.dateOfDay(trip, day).ifPresent(date -> weekdays.put(day, date.getDayOfWeek()));
        }
        Map<Integer, List<Stop>> byDay = new LinkedHashMap<>();
        for (int day : days) byDay.put(day, new ArrayList<>());
        for (Activity activity : all) {
            Integer day = activity.getDayNumber();
            if (day != null && byDay.containsKey(day)) {
                boolean movable = isMovable(activity) && !options.keepActivityIds().contains(activity.getId());
                byDay.get(day).add(new Stop(activity, movable, hours.getOrDefault(activity.getPlaceRefId(), Map.of())));
            }
        }
        byDay.values().forEach(list -> list.sort(ORDER));
        Map<Integer, List<Stop>> originalByDay = new LinkedHashMap<>();
        byDay.forEach((day, list) -> originalByDay.put(day, new ArrayList<>(list)));

        double before = 0;
        for (Map.Entry<Integer, List<Stop>> entry : byDay.entrySet()) {
            before += pathKm(dayStart(trip, all, entry.getKey()), entry.getValue());
        }
        if (dayNumber == null) rebalance(byDay, weekdays);

        double after = 0;
        for (Map.Entry<Integer, List<Stop>> entry : byDay.entrySet()) {
            int day = entry.getKey();
            Point start = dayStart(trip, all, day);
            List<Stop> original = new ArrayList<>(entry.getValue());
            original.sort(ORDER);
            List<Stop> improved = reorderDay(start, original, weekdays.get(day));
            boolean dayGainsStops = original.stream().anyMatch(stop -> stop.day() != day);
            if (!dayGainsStops && pathKm(start, original) - pathKm(start, improved) < MIN_DAY_GAIN_KM) {
                improved = keepTimes(original);
            }
            entry.setValue(improved);
            after += pathKm(start, improved);
        }

        List<Change> changes = new ArrayList<>();
        for (Map.Entry<Integer, List<Stop>> entry : byDay.entrySet()) {
            for (Stop stop : entry.getValue()) {
                Activity activity = stop.activity;
                boolean dayChanged = activity.getDayNumber() != entry.getKey();
                boolean startChanged = !Objects.equals(activity.getStartTime(), stop.start);
                boolean endChanged = activity.getEndTime() != null && !Objects.equals(activity.getEndTime(), stop.end);
                if (!dayChanged && !startChanged && !endChanged) continue;
                changes.add(new Change(activity.getId(), activity.getName(), activity.getDayNumber(), entry.getKey(),
                        activity.getStartTime(), stop.start, activity.getEndTime(),
                        activity.getEndTime() == null ? null : stop.end, null, null));
            }
        }
        double saved = before - after;
        boolean movesWorthIt = !changes.isEmpty() && saved >= MIN_GAIN_KM && saved >= before * MIN_GAIN_SHARE;
        if (!movesWorthIt) {
            changes.clear();
            after = before;
            originalByDay.forEach((day, list) -> byDay.put(day, keepTimes(list)));
        }
        changes.addAll(fitWishes(trip, all, byDay, wishes));
        changes.addAll(fitNewStops(trip, all, byDay, changes, newStops));
        changes.sort(Comparator.comparingInt(Change::toDay).thenComparing(Change::toStart,
                Comparator.nullsLast(Comparator.naturalOrder())));
        boolean worthIt = !changes.isEmpty();
        List<Hole> holes = options.fillGaps() ? holes(byDay, changes, newStops) : List.of();
        return new Plan(changes, round(before), round(after), version(all, wishes), days, worthIt, holes);
    }

    /** One busy stretch of a day once the plan is applied; {@code activity} null for an added place or wish. */
    private record Busy(LocalTime start, LocalTime end, Activity activity, String name, boolean food) {
    }

    /** The day's timed stops after the plan (old ones at their new times, wishes and places added). */
    private static Map<Integer, List<Busy>> busy(Map<Integer, List<Stop>> byDay, List<Change> added,
                                                List<NewStop> newStops) {
        Map<Integer, List<Busy>> out = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<Stop>> entry : byDay.entrySet()) {
            List<Busy> list = new ArrayList<>();
            for (Stop stop : entry.getValue()) {
                if (stop.start == null || stop.end == null || !stop.end.isAfter(stop.start)) continue;
                list.add(new Busy(stop.start, stop.end, stop.activity, stop.activity.getName(), isFood(stop.activity)));
            }
            out.put(entry.getKey(), list);
        }
        Set<UUID> foodPlaces = new HashSet<>();
        newStops.stream().filter(NewStop::food).forEach(stop -> foodPlaces.add(stop.placeId()));
        for (Change change : added) {
            if (!change.addsWish() && !change.addsPlace()) continue;
            List<Busy> list = out.get(change.toDay());
            if (list == null || change.toStart() == null || change.toEnd() == null) continue;
            list.add(new Busy(change.toStart(), change.toEnd(), null, change.activityName(),
                    change.addsPlace() && foodPlaces.contains(change.placeId())));
        }
        out.values().forEach(list -> list.sort(Comparator.comparing(Busy::start)));
        return out;
    }

    /**
     * Puts each place Pengoo chose on its day and hour, when that hour is free, it ends by
     * {@link #LATEST_WISH_END}, the place is within {@link #SAME_AREA_KM} of the day's stops and not
     * already in the trip.
     */
    private static List<Change> fitNewStops(Trip trip, List<Activity> all, Map<Integer, List<Stop>> byDay,
                                            List<Change> soFar, List<NewStop> newStops) {
        if (newStops.isEmpty()) return List.of();
        Map<Integer, List<Busy>> busy = busy(byDay, soFar, List.of());
        Set<String> inTrip = new HashSet<>();
        for (Activity activity : all) {
            if (activity.getPlaceRefId() != null) inTrip.add(activity.getPlaceRefId().toString());
            if (activity.getPlaceId() != null) inTrip.add(activity.getPlaceId());
        }
        List<Change> placed = new ArrayList<>();
        for (NewStop stop : newStops) {
            List<Busy> day = busy.get(stop.day());
            if (day == null || stop.start() == null || !inTrip.add(stop.placeId().toString())) continue;
            LocalTime end = stop.start().plusMinutes(DEFAULT_STOP_MINUTES);
            if (!end.isAfter(stop.start()) || end.isAfter(LATEST_WISH_END)) continue;
            if (day.stream().anyMatch(b -> stop.start().isBefore(b.end()) && b.start().isBefore(end))) continue;
            Point point = new Point(stop.lat(), stop.lng());
            Point centre = dayCentre(trip, all, stop.day(), byDay.get(stop.day()));
            // An empty day with no stay has no area to check; Pengoo searched it by the day or the city.
            if (centre != null && centre.km(point) > SAME_AREA_KM) continue;
            day.add(new Busy(stop.start(), end, null, stop.name(), stop.food()));
            day.sort(Comparator.comparing(Busy::start));
            placed.add(new Change(stop.placeId(), stop.name(), 0, stop.day(), null, stop.start(), null, end,
                    null, stop.placeId()));
        }
        return placed;
    }

    /** The centre of the day's stops with coordinates and of where the day starts; null when none is known. */
    private static Point dayCentre(Trip trip, List<Activity> all, int day, List<Stop> stops) {
        DayTail tail = new DayTail(dayStart(trip, all, day), 0);
        if (stops != null) stops.stream().filter(stop -> stop.point != null).forEach(stop -> tail.add(stop.point));
        return tail.centre();
    }

    /** The holes of each day of the run; see the class comment. */
    private static List<Hole> holes(Map<Integer, List<Stop>> byDay, List<Change> changes, List<NewStop> newStops) {
        Map<Integer, List<Busy>> busy = busy(byDay, changes, newStops);
        List<Hole> holes = new ArrayList<>();
        for (Map.Entry<Integer, List<Busy>> entry : busy.entrySet()) {
            int day = entry.getKey();
            List<Busy> list = entry.getValue();
            if (list.isEmpty()) {
                holes.add(new Hole(day, FIRST_WISH_START, LocalTime.of(18, 0), "EMPTY_DAY", null, null));
                continue;
            }
            Busy first = list.getFirst();
            if (!first.start().isBefore(LocalTime.of(11, 0))) {
                holes.add(hole(day, LocalTime.of(8, 30), first.start(), "GAP", first));
            }
            LocalTime lastEnd = first.end();
            Busy last = first;
            for (Busy next : list.subList(1, list.size())) {
                if (ChronoUnit.MINUTES.between(lastEnd, next.start()) >= MIN_GAP_MINUTES) {
                    holes.add(hole(day, lastEnd, next.start(), "GAP", last));
                }
                if (next.end().isAfter(lastEnd)) {
                    lastEnd = next.end();
                    last = next;
                }
            }
            if (!lastEnd.isAfter(LocalTime.of(16, 0))) {
                holes.add(hole(day, lastEnd, LocalTime.of(18, 0), "GAP", last));
            }
            meal(day, list, LUNCH_FROM, LUNCH_TO, "LUNCH").ifPresent(holes::add);
            meal(day, list, DINNER_FROM, DINNER_TO, "DINNER").ifPresent(holes::add);
        }
        holes.sort(Comparator.comparingInt(Hole::day).thenComparing(Hole::start));
        return holes.stream().limit(MAX_HOLES).toList();
    }

    private static Hole hole(int day, LocalTime start, LocalTime end, String kind, Busy near) {
        return new Hole(day, start, end, kind, near.activity() == null ? null : near.activity().getId(), near.name());
    }

    /** A free hour for a meal in the window, when no place to eat overlaps it. */
    private static java.util.Optional<Hole> meal(int day, List<Busy> list, LocalTime from, LocalTime to, String kind) {
        if (list.stream().anyMatch(b -> b.food() && b.start().isBefore(to) && from.isBefore(b.end()))) {
            return java.util.Optional.empty();
        }
        for (LocalTime start = from; !start.plusMinutes(DEFAULT_STOP_MINUTES).isAfter(to); start = start.plusMinutes(15)) {
            LocalTime slotStart = start;
            LocalTime slotEnd = start.plusMinutes(DEFAULT_STOP_MINUTES);
            if (list.stream().noneMatch(b -> slotStart.isBefore(b.end()) && b.start().isBefore(slotEnd))) {
                Busy near = list.stream().filter(b -> !b.end().isAfter(slotStart)).reduce((a, b) -> b)
                        .orElse(list.getFirst());
                return java.util.Optional.of(hole(day, slotStart, slotEnd, kind, near));
            }
        }
        return java.util.Optional.empty();
    }

    /**
     * Puts each wish after the last stop of the day whose stops (and start) are closest to it; see
     * the class comment for the limits. Wishes that fit nowhere stay on the list.
     */
    private static List<Change> fitWishes(Trip trip, List<Activity> all, Map<Integer, List<Stop>> byDay,
                                          List<TripWishlistItem> wishes) {
        if (wishes.isEmpty()) return List.of();
        Map<Integer, DayTail> tails = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<Stop>> entry : byDay.entrySet()) {
            Point start = dayStart(trip, all, entry.getKey());
            DayTail tail = new DayTail(start, entry.getValue().size());
            for (Stop stop : entry.getValue()) {
                if (stop.point != null) tail.add(stop.point);
                if (stop.end != null && (tail.lastEnd == null || stop.end.isAfter(tail.lastEnd))) tail.lastEnd = stop.end;
            }
            tails.put(entry.getKey(), tail);
        }
        List<Change> placed = new ArrayList<>();
        for (TripWishlistItem wish : wishes) {
            Point point = new Point(wish.getLat().doubleValue(), wish.getLng().doubleValue());
            int bestDay = -1;
            double bestKm = Double.MAX_VALUE;
            LocalTime bestStart = null;
            for (Map.Entry<Integer, DayTail> entry : tails.entrySet()) {
                DayTail tail = entry.getValue();
                Point centre = tail.centre();
                if (centre == null || tail.count >= MAX_STOPS_PER_DAY) continue;
                double km = centre.km(point);
                if (km > SAME_AREA_KM) continue;
                LocalTime start = tail.lastEnd == null ? FIRST_WISH_START
                        : roundUp(tail.lastEnd.plusMinutes(travelMinutes(tail.last, point)));
                LocalTime end = start.plusMinutes(DEFAULT_STOP_MINUTES);
                if (start.isBefore(tail.lastEnd == null ? LocalTime.MIN : tail.lastEnd)
                        || end.isBefore(start) || end.isAfter(LATEST_WISH_END)) continue;
                if (km < bestKm - 1e-6 || (Math.abs(km - bestKm) <= 1e-6 && tail.count < tails.get(bestDay).count)) {
                    bestKm = km;
                    bestDay = entry.getKey();
                    bestStart = start;
                }
            }
            if (bestDay < 0) continue;
            LocalTime end = bestStart.plusMinutes(DEFAULT_STOP_MINUTES);
            DayTail tail = tails.get(bestDay);
            tail.add(point);
            tail.count++;
            tail.lastEnd = end;
            placed.add(new Change(wish.getId(), wish.getName(), 0, bestDay, null, bestStart, null, end, wish.getId(),
                    null));
        }
        return placed;
    }

    /** Where a day ends while wishes are fitted: its last stop, its end time, the centre of its stops. */
    private static final class DayTail {
        Point last;
        LocalTime lastEnd;
        int count;
        private double latSum;
        private double lngSum;
        private int points;

        DayTail(Point start, int count) {
            this.count = count;
            if (start != null) add(start);
        }

        void add(Point point) {
            last = point;
            latSum += point.lat;
            lngSum += point.lng;
            points++;
        }

        Point centre() {
            return points == 0 ? null : new Point(latSum / points, lngSum / points);
        }
    }

    // ------------------------------------------------------------------ rules

    /** A stop that may change place in the day: see the class comment. */
    static boolean isMovable(Activity activity) {
        return activity.getLat() != null && activity.getLng() != null
                && activity.getStartTime() != null
                && !"transport".equalsIgnoreCase(activity.getCategory())
                && !isFood(activity)
                && activity.getStartTime().isBefore(EVENING_FROM) && !activity.getStartTime().isBefore(MORNING_FROM)
                && activity.getTransportMode() == null
                && !Boolean.TRUE.equals(activity.getIsAccommodation())
                && !Boolean.TRUE.equals(activity.getIsStartingPoint())
                && activity.getBookingId() == null
                && activity.getLocalEventId() == null
                && activity.getOptionGroupId() == null
                && !Boolean.TRUE.equals(activity.getIsPinned())
                && (activity.getEndDayNumber() == null || activity.getEndDayNumber().equals(activity.getDayNumber()))
                && (activity.getEndTime() == null || activity.getEndTime().isAfter(activity.getStartTime()));
    }

    private static boolean isFood(Activity activity) {
        return activity.getCategory() != null
                && FOOD_CATEGORIES.contains(activity.getCategory().trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Where a day begins: a stay or the starting point on that day, else the trip's starting point
     * on day 1, else the last stay of the day before (where the night was spent). Null when unknown.
     */
    private static Point dayStart(Trip trip, List<Activity> all, int day) {
        for (Activity activity : all) {
            if (Objects.equals(activity.getDayNumber(), day) && activity.getLat() != null && activity.getLng() != null
                    && (Boolean.TRUE.equals(activity.getIsStartingPoint())
                    || Boolean.TRUE.equals(activity.getIsAccommodation()))) {
                return Point.of(activity);
            }
        }
        if (day == 1 && trip.getStartingPointLat() != null && trip.getStartingPointLng() != null) {
            return new Point(trip.getStartingPointLat().doubleValue(), trip.getStartingPointLng().doubleValue());
        }
        Activity lastStay = null;
        for (Activity activity : all) {
            if (Objects.equals(activity.getDayNumber(), day - 1) && Boolean.TRUE.equals(activity.getIsAccommodation())
                    && activity.getLat() != null && activity.getLng() != null) {
                lastStay = activity;
            }
        }
        return lastStay == null ? null : Point.of(lastStay);
    }

    /**
     * Moves a stop to a closer day, once per stop. The other day must be in the same area and
     * not end up busier than the day the stop leaves, and the place must be open at the stop's hour.
     */
    private static void rebalance(Map<Integer, List<Stop>> byDay, Map<Integer, DayOfWeek> weekdays) {
        if (byDay.size() < 2) return;
        List<Stop> candidates = new ArrayList<>();
        byDay.values().forEach(list -> list.stream().filter(stop -> stop.movable).forEach(candidates::add));
        for (Stop stop : candidates) {
            int ownDay = currentDay(byDay, stop);
            Point own = centroid(byDay.get(ownDay), stop);
            if (own == null) continue;
            double ownKm = own.km(stop.point);
            int bestDay = -1;
            double bestKm = ownKm;
            for (Map.Entry<Integer, List<Stop>> entry : byDay.entrySet()) {
                if (entry.getKey() == ownDay) continue;
                Point other = centroid(entry.getValue(), null);
                if (other == null || other.km(own) > SAME_AREA_KM) continue;
                if (!stop.mayVisit(weekdays.get(entry.getKey()), stop.start, stop.end)) continue;
                if (movableCount(entry.getValue()) + 1 > movableCount(byDay.get(ownDay))) continue;
                double km = other.km(stop.point);
                if (km < bestKm) {
                    bestKm = km;
                    bestDay = entry.getKey();
                }
            }
            if (bestDay > 0 && ownKm - bestKm >= MIN_MOVE_GAIN_KM && bestKm <= ownKm * (1 - MIN_MOVE_GAIN_SHARE)) {
                byDay.get(ownDay).remove(stop);
                byDay.get(bestDay).add(stop);
                stop.movedIn = true;
            }
        }
    }

    /**
     * The day's stops in their new order with new times. Fixed stops keep their place; the movable
     * stops between two fixed ones are re-ordered and re-timed as one stretch. Stops moved in from
     * another day join the stretch their time falls into.
     */
    private static List<Stop> reorderDay(Point dayStart, List<Stop> stops, DayOfWeek weekday) {
        List<Stop> result = new ArrayList<>();
        List<Stop> stretch = new ArrayList<>();
        Point from = dayStart;
        LocalTime notBefore = null;
        for (Stop stop : stops) {
            if (stop.movable) {
                stretch.add(stop);
                continue;
            }
            result.addAll(planStretch(from, notBefore, stretch, stop, weekday));
            stretch.clear();
            stop.keep();
            result.add(stop);
            if (stop.point != null) from = stop.point;
            if (stop.end != null) notBefore = stop.end;
        }
        result.addAll(planStretch(from, notBefore, stretch, null, weekday));
        return result;
    }

    /**
     * @param notBefore the end of the fixed stop before the stretch; a stop moved in from another day
     *                  starts after it and the ride from it
     */
    private static List<Stop> planStretch(Point from, LocalTime notBefore, List<Stop> stretch, Stop next,
                                          DayOfWeek weekday) {
        if (stretch.isEmpty()) return List.of();
        List<Stop> original = keepTimes(stretch);
        boolean movedIn = stretch.stream().anyMatch(stop -> stop.movedIn);
        if (stretch.size() == 1 && !movedIn) return original;
        List<Stop> order = twoOpt(from, nearestNeighbour(from, stretch), next == null ? null : next.point);
        LocalTime clock = stretch.stream().map(stop -> stop.activity.getStartTime())
                .min(Comparator.naturalOrder()).orElseThrow();
        Point at = from;
        for (int index = 0; index < order.size(); index++) {
            Stop stop = order.get(index);
            if (index > 0) {
                clock = roundUp(clock.plusMinutes(travelMinutes(at, stop.point)));
            } else if (movedIn && notBefore != null) {
                LocalTime earliest = roundUp(notBefore.plusMinutes(travelMinutes(at, stop.point)));
                if (earliest.isAfter(clock) && !earliest.isBefore(notBefore)) clock = earliest;
            }
            int length = stop.lengthMinutes();
            LocalTime end = clock.plusMinutes(length);
            if (end.isBefore(clock) || (next != null && next.activity.getStartTime() != null
                    && end.isAfter(next.activity.getStartTime())) || !stop.mayVisit(weekday, clock, end)) {
                return keepTimes(original);
            }
            stop.start = clock;
            stop.end = end;
            clock = end;
            at = stop.point;
        }
        return order;
    }

    private static List<Stop> keepTimes(List<Stop> stops) {
        stops.forEach(Stop::keep);
        return new ArrayList<>(stops);
    }

    private static List<Stop> nearestNeighbour(Point from, List<Stop> stops) {
        List<Stop> left = new ArrayList<>(stops);
        List<Stop> order = new ArrayList<>();
        Point at = from != null ? from : left.stream().min(ORDER).map(stop -> stop.point).orElse(null);
        while (!left.isEmpty()) {
            Point here = at;
            Stop nearest = left.stream().min(Comparator.comparingDouble((Stop stop) -> here.km(stop.point))
                    .thenComparing(ORDER)).orElseThrow();
            order.add(nearest);
            left.remove(nearest);
            at = nearest.point;
        }
        return order;
    }

    /** Reverses sub-paths while that shortens the path from {@code from} through the stops to {@code to}. */
    private static List<Stop> twoOpt(Point from, List<Stop> order, Point to) {
        List<Stop> best = new ArrayList<>(order);
        boolean improved = true;
        int rounds = 0;
        while (improved && rounds++ < 50) {
            improved = false;
            for (int i = 0; i < best.size() - 1; i++) {
                for (int j = i + 1; j < best.size(); j++) {
                    List<Stop> candidate = new ArrayList<>(best);
                    java.util.Collections.reverse(candidate.subList(i, j + 1));
                    if (stretchKm(from, candidate, to) + 1e-6 < stretchKm(from, best, to)) {
                        best = candidate;
                        improved = true;
                    }
                }
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ distance and time

    private static double stretchKm(Point from, List<Stop> order, Point to) {
        double km = 0;
        Point at = from;
        for (Stop stop : order) {
            if (at != null) km += at.km(stop.point);
            at = stop.point;
        }
        if (to != null && at != null) km += at.km(to);
        return km;
    }

    /** The day's straight-line path through every stop with coordinates, in order. */
    private static double pathKm(Point start, List<Stop> stops) {
        double km = 0;
        Point at = start;
        for (Stop stop : stops) {
            if (stop.point == null) continue;
            if (at != null) km += at.km(stop.point);
            at = stop.point;
        }
        return km;
    }

    /** The same estimate the {@code travel_time} tool gives: walking under 0.8 km, else a ride. */
    static int travelMinutes(Point from, Point to) {
        if (from == null || to == null) return 0;
        double km = from.km(to);
        if (km < 0.8) return (int) Math.round(km / 4.0 * 60);
        return (int) Math.round(km / 20.0 * 60) + 7;
    }

    private static LocalTime roundUp(LocalTime time) {
        int over = time.getMinute() % MINUTE_STEP;
        return over == 0 ? time.withSecond(0).withNano(0)
                : time.plusMinutes(MINUTE_STEP - over).withSecond(0).withNano(0);
    }

    private static Point centroid(List<Stop> stops, Stop without) {
        double lat = 0;
        double lng = 0;
        int count = 0;
        for (Stop stop : stops) {
            if (stop == without || stop.point == null) continue;
            lat += stop.point.lat;
            lng += stop.point.lng;
            count++;
        }
        return count == 0 ? null : new Point(lat / count, lng / count);
    }

    private static int movableCount(List<Stop> stops) {
        return (int) stops.stream().filter(stop -> stop.movable).count();
    }

    private static int currentDay(Map<Integer, List<Stop>> byDay, Stop stop) {
        for (Map.Entry<Integer, List<Stop>> entry : byDay.entrySet()) {
            if (entry.getValue().contains(stop)) return entry.getKey();
        }
        return stop.day();
    }

    private static double round(double km) {
        return Math.round(km * 10) / 10.0;
    }

    private static LocalDate today(Trip trip) {
        ZoneId zone = DEFAULT_ZONE;
        if (trip.getTimezone() != null && !trip.getTimezone().isBlank()) {
            try {
                zone = ZoneId.of(trip.getTimezone().trim());
            } catch (DateTimeException ignored) {
                // An unreadable zone name falls back to Vietnam time, like the rest of the assistant.
            }
        }
        return LocalDate.now(zone);
    }

    /** A short hash of every stop's day, times, coordinates and pin, and of the wishes read. */
    static String version(List<Activity> all, List<TripWishlistItem> wishes) {
        StringBuilder text = new StringBuilder();
        all.stream().sorted(Comparator.comparing(a -> a.getId().toString())).forEach(a -> text.append(a.getId())
                .append('|').append(a.getDayNumber()).append('|').append(a.getStartTime()).append('|')
                .append(a.getEndTime()).append('|').append(a.getLat()).append('|').append(a.getLng())
                .append('|').append(Boolean.TRUE.equals(a.getIsPinned()))
                .append(';'));
        wishes.stream().map(wish -> wish.getId().toString()).sorted().forEach(id -> text.append('w').append(id).append(';'));
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final Comparator<Stop> ORDER = Comparator
            .comparing((Stop stop) -> stop.activity.getStartTime(), Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(stop -> stop.activity.getSortOrder(), Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(stop -> stop.activity.getId().toString());

    record Point(double lat, double lng) {
        static Point of(Activity activity) {
            return new Point(activity.getLat().doubleValue(), activity.getLng().doubleValue());
        }

        double km(Point other) {
            return other == null ? 0 : GeoDistance.kilometres(lat, lng, other.lat, other.lng);
        }
    }

    /** One activity while the plan is being built: its new times, filled in by the planner. */
    private static final class Stop {
        final Activity activity;
        final boolean movable;
        final Point point;
        final Map<String, List<String>> hours;
        /** Rebalancing put it on another day than its own. */
        boolean movedIn;
        LocalTime start;
        LocalTime end;

        Stop(Activity activity, boolean movable, Map<String, List<String>> hours) {
            this.hours = hours;
            this.activity = activity;
            this.movable = movable;
            this.point = activity.getLat() == null || activity.getLng() == null ? null : Point.of(activity);
            keep();
        }

        boolean mayVisit(DayOfWeek weekday, LocalTime from, LocalTime to) {
            return PlaceDayHours.mayVisit(hours, weekday, from, to);
        }

        int day() {
            return activity.getDayNumber();
        }

        void keep() {
            start = activity.getStartTime();
            end = activity.getEndTime() != null ? activity.getEndTime()
                    : start == null ? null : start.plusMinutes(DEFAULT_STOP_MINUTES);
        }

        int lengthMinutes() {
            if (activity.getStartTime() == null || activity.getEndTime() == null) return DEFAULT_STOP_MINUTES;
            return (int) ChronoUnit.MINUTES.between(activity.getStartTime(), activity.getEndTime());
        }
    }
}
