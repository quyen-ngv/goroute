package com.ds.goroute.service.assistant;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.CreateActivityRequest;
import com.ds.goroute.dto.request.UpdateActivityRequest;
import com.ds.goroute.dto.response.ActivityResponse;
import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripWishlistItem;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.repository.TripWishlistRepository;
import com.ds.goroute.service.ActivityService;
import com.ds.goroute.service.AiCreditService;
import com.ds.goroute.service.BetaAccessService;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.type.PlaceGroup;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The OPTIMIZE_PLAN card: built from {@link AssistantTripOptimizer} (never from what the model
 * wrote), applied change by change through the normal activity service, and undone from the
 * snapshot applying kept.
 *
 * <p>Payload: {@code dayNumber} (the one day optimised, absent for the whole trip), {@code kmBefore},
 * {@code kmAfter}, {@code tripVersion}, {@code changes} and the run's options ({@code keepActivityIds},
 * {@code keepDays}, {@code fitWishlist}). A change with {@code wishlistItemId} puts that wish on a day
 * as a new activity; one with {@code placeId} adds that catalogue place (Pengoo chose it for a hole). Applying adds {@code appliedIds}, {@code undo} (each changed stop's day and
 * times before, or the activity a wish became) and {@code appliedVersion}.
 */
@Component
@RequiredArgsConstructor
class AssistantTripOptimizations {

    /** How long after applying an optimisation it may still be undone. */
    static final long UNDO_HOURS = 24;

    private final AssistantTripOptimizer optimizer;
    private final ActivityRepository activities;
    private final ActivityService activityService;
    private final BusinessConfigService config;
    private final BetaAccessService betaAccess;
    private final AiCreditService credits;
    private final TripWishlistRepository wishlist;
    private final PlaceRepository places;

    /** TRIP_OPTIMIZER.ENABLED, or a beta user. */
    boolean available(UUID userId) {
        return config.getBoolean(BusinessConfigKey.TRIP_OPTIMIZER_ENABLED) || betaAccess.isBetaUser(userId);
    }

    /** Whether the asker can pay a card now. */
    boolean canPay(UUID userId) {
        return credits.canPayTripOptimization(userId);
    }

    int cost() {
        return credits.tripOptimizeCost();
    }

    /** Charges the asker for a card that was stored. */
    void charge(UUID userId, UUID proposalId) {
        credits.chargeTripOptimization(userId, proposalId);
    }

    /** Fills the payload; false when there is nothing worth proposing. */
    boolean build(Trip trip, Integer dayNumber, AssistantTripOptimizer.Options options, Map<String, Object> payload) {
        AssistantTripOptimizer.Plan plan = plan(trip, dayNumber, options);
        if (plan == null || !plan.worthIt()) return false;
        fill(plan, dayNumber, options, payload);
        return true;
    }

    /** The plan for that day (or the whole trip); null when the day is not one of the trip's. */
    AssistantTripOptimizer.Plan plan(Trip trip, Integer dayNumber, AssistantTripOptimizer.Options options) {
        if (dayNumber != null && (dayNumber < 1 || dayNumber > AssistantTripSnapshots.dayCount(trip))) return null;
        return optimizer.optimize(trip, dayNumber, options);
    }

    /** The holes of a plan as tool rows. */
    static List<Map<String, Object>> holes(AssistantTripOptimizer.Plan plan) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AssistantTripOptimizer.Hole hole : plan.holes()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("day", hole.day());
            row.put("kind", hole.kind());
            putTime(row, "from", hole.start());
            putTime(row, "to", hole.end());
            if (hole.nearActivityId() != null) row.put("nearActivityId", hole.nearActivityId().toString());
            if (hole.nearName() != null) row.put("after", hole.nearName());
            rows.add(row);
        }
        return rows;
    }

    /** Writes a worth-it plan into the card's payload. */
    void fill(AssistantTripOptimizer.Plan plan, Integer dayNumber, AssistantTripOptimizer.Options options,
              Map<String, Object> payload) {
        if (dayNumber != null) payload.put("dayNumber", dayNumber);
        if (!options.keepActivityIds().isEmpty()) {
            payload.put("keepActivityIds", options.keepActivityIds().stream().map(UUID::toString).sorted().toList());
        }
        if (!options.keepDays().isEmpty()) payload.put("keepDays", options.keepDays().stream().sorted().toList());
        if (options.fitWishlist()) payload.put("fitWishlist", true);
        payload.put("kmBefore", plan.kmBefore());
        payload.put("kmAfter", plan.kmAfter());
        payload.put("tripVersion", plan.tripVersion());
        List<Map<String, Object>> changes = new ArrayList<>();
        for (AssistantTripOptimizer.Change change : plan.changes()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", change.activityId().toString());
            row.put("activityName", change.activityName());
            row.put("fromDay", change.fromDay());
            row.put("toDay", change.toDay());
            putTime(row, "fromStart", change.fromStart());
            putTime(row, "toStart", change.toStart());
            putTime(row, "fromEnd", change.fromEnd());
            putTime(row, "toEnd", change.toEnd());
            if (change.addsWish()) row.put("wishlistItemId", change.wishlistItemId().toString());
            if (change.addsPlace()) row.put("placeId", change.placeId().toString());
            changes.add(row);
        }
        payload.put("changes", changes);
    }

    /** Why the card can no longer be applied, or null: the trip changed after it was computed. */
    String stale(Trip trip, Map<String, Object> payload) {
        return Objects.equals(payload.get("tripVersion"), optimizer.currentVersion(trip, options(payload))) ? null
                : "The trip changed after this optimisation was prepared";
    }

    /** The options a run was built with, read back from its payload or from a draft's changes. */
    static AssistantTripOptimizer.Options options(Map<String, Object> source) {
        if (source == null) return AssistantTripOptimizer.Options.NONE;
        Set<UUID> keepIds = new LinkedHashSet<>();
        if (source.get("keepActivityIds") instanceof Collection<?> ids) {
            for (Object id : ids) {
                try {
                    keepIds.add(UUID.fromString(String.valueOf(id).trim()));
                } catch (IllegalArgumentException ignored) {
                    // A made-up id keeps nothing.
                }
            }
        }
        Set<Integer> keepDays = new LinkedHashSet<>();
        if (source.get("keepDays") instanceof Collection<?> days) {
            for (Object day : days) {
                Integer number = integer(day);
                if (number != null) keepDays.add(number);
            }
        }
        boolean fitWishlist = isTrue(source.get("fitWishlist"));
        List<AssistantTripOptimizer.Fill> fills = new ArrayList<>();
        if (source.get("fills") instanceof Collection<?> rows) {
            for (Object item : rows) {
                if (!(item instanceof Map<?, ?> row)) continue;
                Integer day = integer(first(row, "day", "dayNumber"));
                LocalTime start = time(first(row, "startTime", "start_time", "start"));
                UUID placeId = uuid(first(row, "placeId", "place_id"));
                if (day != null && start != null && placeId != null) {
                    fills.add(new AssistantTripOptimizer.Fill(day, start, placeId));
                }
            }
        }
        boolean fillGaps = isTrue(source.get("fillGaps")) || !fills.isEmpty();
        return new AssistantTripOptimizer.Options(keepIds, keepDays, fitWishlist, fillGaps, fills);
    }

    private static boolean isTrue(Object value) {
        return Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
    }

    private static Object first(Map<?, ?> row, String... keys) {
        for (String key : keys) {
            if (row.get(key) != null) return row.get(key);
        }
        return null;
    }

    private static UUID uuid(Object value) {
        if (value == null) return null;
        try {
            return UUID.fromString(value.toString().trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Applies the accepted changes (all when {@code acceptedIds} is null) and returns the payload
     * with the undo snapshot.
     */
    Map<String, Object> apply(Trip trip, Map<String, Object> payload, List<UUID> acceptedIds, UUID viewerId) {
        Set<String> accepted = acceptedIds == null ? null : new LinkedHashSet<>(acceptedIds.stream().map(UUID::toString).toList());
        List<Map<String, Object>> undo = new ArrayList<>();
        List<String> applied = new ArrayList<>();
        for (Map<String, Object> change : changes(payload)) {
            String id = text(change.get("id"));
            if (id == null || (accepted != null && !accepted.contains(id))) continue;
            if (change.get("wishlistItemId") != null) {
                undo.add(addWish(trip, change, viewerId));
                applied.add(id);
                continue;
            }
            if (change.get("placeId") != null) {
                undo.add(addPlace(trip, change, viewerId));
                applied.add(id);
                continue;
            }
            UUID activityId = UUID.fromString(id);
            Activity activity = activities.findById(activityId).filter(a -> trip.getId().equals(a.getTripId()))
                    .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Activity not found"));
            Map<String, Object> before = new LinkedHashMap<>();
            before.put("id", id);
            before.put("dayNumber", activity.getDayNumber());
            putTime(before, "startTime", activity.getStartTime());
            putTime(before, "endTime", activity.getEndTime());
            undo.add(before);
            Integer toDay = integer(change.get("toDay"));
            activityService.updateActivity(trip.getId(), activityId, UpdateActivityRequest.builder()
                    .dayNumber(Objects.equals(toDay, activity.getDayNumber()) ? null : toDay)
                    .startTime(time(change.get("toStart")))
                    .endTime(time(change.get("toEnd")))
                    .build(), viewerId);
            applied.add(id);
        }
        if (applied.isEmpty()) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Pick at least one change to apply");
        }
        Map<String, Object> out = new LinkedHashMap<>(payload);
        out.put("appliedIds", applied);
        out.put("undo", undo);
        out.put("appliedVersion", optimizer.currentVersion(trip, options(payload)));
        return out;
    }

    /** Adds the catalogue place Pengoo chose as a new stop, as Pengoo's ADD does. */
    private Map<String, Object> addPlace(Trip trip, Map<String, Object> change, UUID viewerId) {
        Place place = places.findById(UUID.fromString(text(change.get("placeId"))))
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Place not found"));
        ActivityResponse created = activityService.createActivity(trip.getId(), CreateActivityRequest.builder()
                .name(place.getTitle())
                .placeId(place.getId().toString())
                .address(place.getAddress())
                .lat(place.getLatitude())
                .lng(place.getLongitude())
                .category(place.getPlaceGroup() == PlaceGroup.FOOD_AND_DRINK ? "restaurant" : "attraction")
                .dayNumber(integer(change.get("toDay")))
                .startTime(time(change.get("toStart")))
                .endTime(time(change.get("toEnd")))
                .build(), viewerId);
        Map<String, Object> createdRow = new LinkedHashMap<>();
        createdRow.put("createdActivityId", created.getId().toString());
        return createdRow;
    }

    /** Puts the wish on its day through the normal create path, which also takes it off the list. */
    private Map<String, Object> addWish(Trip trip, Map<String, Object> change, UUID viewerId) {
        UUID wishId = UUID.fromString(text(change.get("wishlistItemId")));
        TripWishlistItem wish = wishlist.findById(trip.getId(), wishId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Wish list place not found"));
        ActivityResponse created = activityService.createActivity(trip.getId(), CreateActivityRequest.builder()
                .placeId(wish.getPlaceId())
                .name(wish.getName())
                .address(wish.getAddress())
                .lat(wish.getLat())
                .lng(wish.getLng())
                .category(wish.getCategory())
                .notes(wish.getNote())
                .dayNumber(integer(change.get("toDay")))
                .startTime(time(change.get("toStart")))
                .endTime(time(change.get("toEnd")))
                .wishlistItemId(wishId)
                .build(), viewerId);
        Map<String, Object> createdRow = new LinkedHashMap<>();
        createdRow.put("createdActivityId", created.getId().toString());
        createdRow.put("wishlistItemId", wishId.toString());
        return createdRow;
    }

    /**
     * Puts the changed stops back. Refused once {@link #UNDO_HOURS} have passed or when the trip
     * changed since applying, so an undo never overwrites someone's later edit.
     */
    void undo(Trip trip, Map<String, Object> payload, LocalDateTime appliedAt, UUID viewerId) {
        if (appliedAt == null || appliedAt.plusHours(UNDO_HOURS).isBefore(LocalDateTime.now())) {
            throw new BusinessException(ErrorConstant.ALREADY_PROCESSED, "This optimisation can no longer be undone");
        }
        if (!Objects.equals(payload.get("appliedVersion"), optimizer.currentVersion(trip, options(payload)))) {
            throw new BusinessException(ErrorConstant.ALREADY_PROCESSED,
                    "The trip changed after the optimisation; undo it by hand");
        }
        for (Map<String, Object> before : changes(payload, "undo")) {
            if (before.get("createdActivityId") != null) {
                activityService.deleteActivity(trip.getId(), UUID.fromString(text(before.get("createdActivityId"))), viewerId);
                if (before.get("wishlistItemId") != null) {
                    wishlist.restore(trip.getId(), UUID.fromString(text(before.get("wishlistItemId"))));
                }
                continue;
            }
            UUID activityId = UUID.fromString(text(before.get("id")));
            activityService.updateActivity(trip.getId(), activityId, UpdateActivityRequest.builder()
                    .dayNumber(integer(before.get("dayNumber")))
                    .startTime(time(before.get("startTime")))
                    .endTime(time(before.get("endTime")))
                    .build(), viewerId);
        }
    }

    /** Whether the viewer could undo now (the trip version is checked when they try). */
    static boolean undoWindowOpen(LocalDateTime appliedAt) {
        return appliedAt != null && !appliedAt.plusHours(UNDO_HOURS).isBefore(LocalDateTime.now());
    }

    /** The card's rows as text, each with {@code applied} once the card was applied. */
    static List<Map<String, String>> view(Map<String, Object> payload) {
        Set<String> applied = new LinkedHashSet<>();
        if (payload.get("appliedIds") instanceof List<?> ids) ids.forEach(id -> applied.add(String.valueOf(id)));
        List<Map<String, String>> rows = new ArrayList<>();
        for (Map<String, Object> change : changes(payload)) {
            Map<String, String> row = new LinkedHashMap<>();
            change.forEach((key, value) -> {
                if (value != null) row.put(key, value.toString());
            });
            if (!applied.isEmpty()) row.put("applied", String.valueOf(applied.contains(text(change.get("id")))));
            rows.add(row);
        }
        return rows;
    }

    private static List<Map<String, Object>> changes(Map<String, Object> payload) {
        return changes(payload, "changes");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> changes(Map<String, Object> payload, String key) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (payload.get(key) instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) out.add((Map<String, Object>) map);
            }
        }
        return out;
    }

    private static void putTime(Map<String, Object> row, String key, LocalTime time) {
        if (time != null) row.put(key, time.withSecond(0).withNano(0).toString());
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static Integer integer(Object value) {
        if (value instanceof Number number) return number.intValue();
        if (value == null) return null;
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalTime time(Object value) {
        if (value == null || value.toString().isBlank()) return null;
        try {
            return LocalTime.parse(value.toString().trim());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
