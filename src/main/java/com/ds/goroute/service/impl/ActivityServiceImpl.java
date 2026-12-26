package com.ds.goroute.service.impl;

import com.ds.goroute.config.filter.AcceptLanguageFilter;
import com.ds.goroute.service.PlaceTranslationService;
import com.ds.goroute.service.trip.ActivityTimeShifter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ds.goroute.service.trip.DayOrderRetimer;
import com.ds.goroute.service.TripAccessGuard;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.BulkActivityRequest;
import com.ds.goroute.dto.response.BulkActivityResponse;
import com.ds.goroute.dto.request.CreateActivityRequest;
import com.ds.goroute.dto.request.ReorderActivitiesRequest;
import com.ds.goroute.dto.request.UpdateActivityRequest;
import com.ds.goroute.dto.response.ActivityPlaceSummaryResponse;
import com.ds.goroute.dto.response.ActivityResponse;
import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.PlaceTranslation;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.CheckinRepository;
import com.ds.goroute.repository.ExpenseRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.repository.TripMemberRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.repository.ExpenseSplitRepository;
import com.ds.goroute.entity.Expense;
import com.ds.goroute.entity.User;
import com.ds.goroute.entity.ExpenseSplit;
import com.ds.goroute.entity.MediaAsset;
import com.ds.goroute.dto.response.ExpenseResponse;
import com.ds.goroute.dto.response.UserResponse;
import com.ds.goroute.dto.response.ExpenseSplitResponse;
import com.ds.goroute.service.ActivityService;
import com.ds.goroute.service.ImageStorageCleanupService;
import com.ds.goroute.service.TripRealtimePublisher;
import com.ds.goroute.repository.MediaAssetRepository;
import com.ds.goroute.dto.response.MemoryImageResponse;
import com.ds.goroute.utils.MediaAssetResponseMapper;
import com.ds.goroute.utils.PlaceDisplayRating;
import com.ds.goroute.service.redis.RedisService;
import com.ds.goroute.service.notification.NotificationHelper;
import com.ds.goroute.type.ActivityStatus;
import com.ds.goroute.type.MemberStatus;
import com.ds.goroute.type.TripRealtimeEventType;
import com.ds.goroute.type.TransportMode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Set;
import java.util.Objects;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class ActivityServiceImpl implements ActivityService {

    private static final ObjectMapper OPEN_HOURS_MAPPER = new ObjectMapper();

    private final ActivityRepository activityRepository;
    private final TripAccessGuard tripAccessGuard;
    private final TripRepository tripRepository;
    private final TripMemberRepository tripMemberRepository;
    private final CheckinRepository checkinRepository;
    private final RedisService redisService;
    private final ExpenseRepository expenseRepository;
    private final UserRepository userRepository;
    private final ExpenseSplitRepository expenseSplitRepository;
    private final PlaceRepository placeRepository;
    private final NotificationHelper notificationHelper;
    private final ImageStorageCleanupService imageStorageCleanupService;
    private final MediaAssetRepository mediaAssetRepository;
    private final TripRealtimePublisher tripRealtimePublisher;
    private final com.ds.goroute.localevent.persistence.LocalEventRepository localEventRepository;
    private final com.ds.goroute.localevent.service.LocalEventResponses localEventResponses;
    /** Field-injected and optional so the hand-built service in unit tests keeps its constructor. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ds.goroute.repository.TripWishlistRepository tripWishlistRepository;

    @Override
    @Transactional
    public ActivityResponse createActivity(UUID tripId, CreateActivityRequest request, UUID userId) {
        tripAccessGuard.requireEditAccess(tripId, userId);

        // A stop that is a local event: only a published one can be added.
        com.ds.goroute.localevent.domain.LocalEvent localEvent = request.getLocalEventId() == null ? null
                : localEventRepository.findPublishedById(request.getLocalEventId())
                        .orElseThrow(() -> new BusinessException(ErrorConstant.LOCAL_EVENT_NOT_FOUND, "Event not found"));

        Activity activity = Activity.builder()
                .id(UUID.randomUUID())
                .tripId(tripId)
                .dayNumber(request.getDayNumber())
                .placeId(request.getPlaceId())
                .customPlaceId(request.getCustomPlaceId())
                .name(request.getName())
                .address(request.getAddress())
                .lat(request.getLat())
                .lng(request.getLng())
                .endLat(request.getEndLat())
                .endLng(request.getEndLng())
                .endAddress(request.getEndAddress())
                .startTime(request.getStartTime())
                .endTime(request.getEndTime())
                .endDayNumber(request.getEndDayNumber())
                .estimatedCost(request.getEstimatedCost())
                .costCurrency(request.getCostCurrency())
                .category(request.getCategory())
                .transportMode(request.getTransportMode() != null ? TransportMode.valueOf(request.getTransportMode()) : null)
                .notes(request.getNotes())
                .description(request.getDescription())
                .status(ActivityStatus.CONFIRMED)
                .isAccommodation(request.getIsAccommodation() != null ? request.getIsAccommodation() : false)
                .isStartingPoint(request.getIsStartingPoint() != null ? request.getIsStartingPoint() : false)
                .startingPointDate(request.getStartingPointDate())
                .bookingId(request.getBookingId())
                .bookingSource(request.getBookingSource())
                .addedBy(userId)
                .build();
        if (localEvent != null) {
            activity.setLocalEventId(localEvent.getId());
            // The venue's catalogue place, unless the request already names one.
            if (!isNonBlank(activity.getPlaceId()) && localEvent.getPlaceId() != null) {
                activity.setPlaceRefId(localEvent.getPlaceId());
            }
            activity.setPhotoUrl(localEvent.getCoverUrl());
        }

        activityRepository.insert(activity);
        log.info("Activity created: {} in trip: {}", activity.getId(), tripId);

        notificationHelper.emitActivityCreated(activity, userId);
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.ACTIVITY_CREATED, tripId, activity.getId(), userId);
        // A wish put on a day leaves the wish list in the same transaction.
        if (request.getWishlistItemId() != null && tripWishlistRepository != null
                && tripWishlistRepository.softDelete(tripId, request.getWishlistItemId()) > 0) {
            tripRealtimePublisher.publishAfterCommit(
                    TripRealtimeEventType.WISHLIST_UPDATED, tripId, request.getWishlistItemId(), userId);
        }

        return mapToActivityResponse(activity, findLinkedPlace(activity));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ActivityResponse> getActivities(UUID tripId, Integer dayNumber, UUID userId) {
        requireTripAccess(tripId, userId);
        List<Activity> activities;
        if (dayNumber != null) {
            activities = activityRepository.findByTripIdAndDayNumber(tripId, dayNumber);
        } else {
            activities = activityRepository.findByTripId(tripId);
        }

        Map<UUID, Place> placesById = placeRepository.findByIds(
                        activities.stream()
                                .map(this::linkedInternalPlaceId)
                                .filter(java.util.Objects::nonNull)
                                .distinct()
                                .toList())
                .stream()
                .collect(Collectors.toMap(Place::getId, place -> place, (left, right) -> left));

        Map<String, Place> placesByExternalId = placeRepository.findByPlaceIds(
                        activities.stream()
                                .map(Activity::getPlaceId)
                                .filter(this::isNonBlank)
                                .filter(placeId -> parseUuid(placeId) == null)
                                .distinct()
                                .toList())
                .stream()
                .filter(place -> isNonBlank(place.getPlaceId()))
                .collect(Collectors.toMap(Place::getPlaceId, place -> place, (left, right) -> left));

        // The linked places' names in the reader's language, one query for the trip.
        List<UUID> linkedPlaceIds = java.util.stream.Stream.concat(
                        placesById.keySet().stream(), placesByExternalId.values().stream().map(Place::getId))
                .distinct()
                .toList();
        Map<UUID, List<PlaceTranslation>> placeTranslations =
                placeRepository.findTranslationsByPlaceIds(linkedPlaceIds);

        // The events behind the stops that are one, one query for the trip.
        List<UUID> localEventIds = activities.stream()
                .map(Activity::getLocalEventId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        Map<UUID, com.ds.goroute.localevent.domain.LocalEvent> localEvents = localEventIds.isEmpty()
                ? Map.of()
                : localEventRepository.findLiveSummariesByIds(localEventIds);

        return activities.stream()
                .map(activity -> {
                    Place place = resolveLinkedPlace(activity, placesById, placesByExternalId);
                    return mapToActivityResponse(activity, place,
                            place == null ? null : placeTranslations.get(place.getId()),
                            activity.getLocalEventId() == null ? null : localEvents.get(activity.getLocalEventId()));
                })
                .collect(Collectors.toList());
    }

    private Trip requireTripAccess(UUID tripId, UUID userId) {
        return tripAccessGuard.requireAccess(tripId, userId);
    }

    @Override
    @Transactional
    public ActivityResponse updateActivity(UUID tripId, UUID activityId, UpdateActivityRequest request, UUID userId) {
        Activity activity = activityRepository.findById(activityId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Activity not found"));

        if (!activity.getTripId().equals(tripId)) {
            throw new BusinessException(ErrorConstant.NOT_FOUND, "Activity not found");
        }

        tripAccessGuard.requireEditAccess(tripId, userId);

        if (request.getPlaceId() != null) activity.setPlaceId(request.getPlaceId());
        if (request.getCustomPlaceId() != null) activity.setCustomPlaceId(request.getCustomPlaceId());
        if (request.getName() != null) activity.setName(request.getName());
        if (request.getAddress() != null) activity.setAddress(request.getAddress());
        if (request.getLat() != null) activity.setLat(request.getLat());
        if (request.getLng() != null) activity.setLng(request.getLng());
        if (request.getEndLat() != null) activity.setEndLat(request.getEndLat());
        if (request.getEndLng() != null) activity.setEndLng(request.getEndLng());
        if (request.getEndAddress() != null) activity.setEndAddress(request.getEndAddress());
        if (request.getDayNumber() != null) activity.setDayNumber(request.getDayNumber());
        if (request.getStartTime() != null) activity.setStartTime(request.getStartTime());
        if (request.getEndTime() != null) activity.setEndTime(request.getEndTime());
        if (request.getEndDayNumber() != null) activity.setEndDayNumber(request.getEndDayNumber());
        if (request.getEstimatedCost() != null) activity.setEstimatedCost(request.getEstimatedCost());
        if (request.getCostCurrency() != null) activity.setCostCurrency(request.getCostCurrency());
        if (request.getCategory() != null) activity.setCategory(request.getCategory());
        if (request.getTransportMode() != null) activity.setTransportMode(TransportMode.valueOf(request.getTransportMode()));
        if (request.getDistanceToNext() != null) activity.setDistanceToNext(request.getDistanceToNext());
        if (request.getDurationToNext() != null) activity.setDurationToNext(request.getDurationToNext());
        if (request.getDistanceValueToNext() != null) activity.setDistanceValueToNext(request.getDistanceValueToNext());
        if (request.getDurationValueToNext() != null) activity.setDurationValueToNext(request.getDurationValueToNext());
        if (request.getNotes() != null) activity.setNotes(request.getNotes());
        if (request.getDescription() != null) activity.setDescription(request.getDescription());
        if (request.getIsAccommodation() != null) activity.setIsAccommodation(request.getIsAccommodation());
        if (request.getIsStartingPoint() != null) activity.setIsStartingPoint(request.getIsStartingPoint());
        if (request.getIsPinned() != null) activity.setIsPinned(request.getIsPinned());
        if (request.getStartingPointDate() != null) activity.setStartingPointDate(request.getStartingPointDate());

        activityRepository.updateById(activity);
        // An edit may give a dismissed activity something to link, so it goes back to the admin queue.
        activityRepository.restorePlaceReview(activityId);

        String cacheKey = "activities:" + tripId;
        redisService.delete(cacheKey);

        log.info("Activity updated: {}", activityId);

        notificationHelper.emitActivityUpdated(activity, userId);
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.ACTIVITY_UPDATED, tripId, activityId, userId);

        return mapToActivityResponse(activity, findLinkedPlace(activity));
    }

    @Override
    @Transactional
    public void deleteActivity(UUID tripId, UUID activityId, UUID userId) {
        Activity activity = activityRepository.findById(activityId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Activity not found"));

        if (!activity.getTripId().equals(tripId)) {
            throw new BusinessException(ErrorConstant.NOT_FOUND, "Activity not found");
        }

        tripAccessGuard.requireEditAccess(tripId, userId);

        imageStorageCleanupService.deleteImagesForEntityRecord("ACTIVITY", activityId);
        activityRepository.deleteById(activityId);

        String cacheKey = "activities:" + tripId;
        redisService.delete(cacheKey);

        log.info("Activity deleted: {}", activityId);

        notificationHelper.emitActivityDeleted(activity, userId);
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.ACTIVITY_DELETED, tripId, activityId, userId);
    }

    @Override
    @Transactional
    public BulkActivityResponse bulkUpdate(UUID tripId, BulkActivityRequest request, UUID userId) {
        Trip trip = tripAccessGuard.requireEditAccess(tripId, userId);
        Set<UUID> ids = new LinkedHashSet<>(request.getActivityIds());
        List<Activity> targets = activityRepository.findByTripId(tripId).stream()
                .filter(activity -> ids.contains(activity.getId()))
                .toList();
        // An id of another trip, or one already gone, refuses the whole batch.
        if (targets.size() != ids.size()) {
            throw new BusinessException(ErrorConstant.NOT_FOUND, "Activity not found");
        }
        if (request.getAction() == BulkActivityRequest.Action.REORDER) {
            reorderDay(trip, request.getToDayNumber(), request.getActivityIds(), targets);
        } else if (request.getAction() == BulkActivityRequest.Action.SHIFT) {
            shiftTimes(request.getShiftMinutes(), targets);
        } else if (request.getAction() == BulkActivityRequest.Action.MOVE) {
            Integer toDay = request.getToDayNumber();
            if (toDay == null || toDay > tripDayCount(trip)) {
                throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "toDayNumber is not a day of the trip");
            }
            for (Activity activity : targets) {
                if (Objects.equals(activity.getDayNumber(), toDay)) continue;
                // A stop over several days keeps its length.
                if (activity.getEndDayNumber() != null && activity.getDayNumber() != null) {
                    activity.setEndDayNumber(activity.getEndDayNumber() + toDay - activity.getDayNumber());
                }
                activity.setDayNumber(toDay);
                activityRepository.updateById(activity);
            }
        } else {
            for (Activity activity : targets) {
                imageStorageCleanupService.deleteImagesForEntityRecord("ACTIVITY", activity.getId());
                activityRepository.deleteById(activity.getId());
            }
        }
        redisService.delete("activities:" + tripId);
        log.info("Activities {} in bulk: {} in trip: {}", request.getAction(), targets.size(), tripId);
        // One list-wide event: every member refetches the itinerary once.
        tripRealtimePublisher.publishAfterCommit(TripRealtimeEventType.ACTIVITY_REORDERED, tripId, null, userId);
        // One "trip updated" for the batch: a push per stop would bury the other members.
        if (!targets.isEmpty()) notificationHelper.emitTripUpdated(trip, userId);
        return BulkActivityResponse.builder().changed(targets.size()).build();
    }

    /**
     * Gives the day's activities the times their new order means ({@link DayOrderRetimer}). The
     * list must hold every activity that starts and ends on the day, except the starting point,
     * so an order made on a stale copy of the day is refused rather than half applied.
     */
    private void reorderDay(Trip trip, Integer day, List<UUID> orderedIds, List<Activity> targets) {
        if (day == null || day > tripDayCount(trip)) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "toDayNumber is not a day of the trip");
        }
        Set<UUID> dayIds = activityRepository.findByTripId(trip.getId()).stream()
                .filter(activity -> isReorderable(activity, day))
                .map(Activity::getId)
                .collect(Collectors.toSet());
        if (!dayIds.equals(new java.util.HashSet<>(orderedIds)) || orderedIds.size() != dayIds.size()) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS,
                    "activityIds must list every activity of the day once");
        }
        Map<UUID, Activity> byId = targets.stream().collect(Collectors.toMap(Activity::getId, activity -> activity));
        List<Activity> ordered = orderedIds.stream().map(byId::get).toList();
        List<DayOrderRetimer.Slot> slots = DayOrderRetimer.retime(ordered).orElseThrow(() -> new BusinessException(
                ErrorConstant.INVALID_PARAMETERS, "An activity of the day ends after midnight"));
        for (DayOrderRetimer.Slot slot : slots) {
            Activity activity = byId.get(slot.activityId());
            if (Objects.equals(activity.getStartTime(), slot.startTime())
                    && Objects.equals(activity.getEndTime(), slot.endTime())
                    && Objects.equals(activity.getSortOrder(), slot.sortOrder())) {
                continue;
            }
            activity.setStartTime(slot.startTime());
            activity.setEndTime(slot.endTime());
            activity.setSortOrder(slot.sortOrder());
            activityRepository.updateById(activity);
        }
    }

    /** Moves the activities by the same minutes, all or none ({@link ActivityTimeShifter}). */
    private void shiftTimes(Integer minutes, List<Activity> targets) {
        if (minutes == null || minutes == 0) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "shiftMinutes is required");
        }
        for (Activity activity : targets) {
            ActivityTimeShifter.Times times = ActivityTimeShifter.shift(activity, minutes)
                    .orElseThrow(() -> new BusinessException(ErrorConstant.INVALID_PARAMETERS,
                            "An activity would start on another day"));
            activity.setStartTime(times.start());
            activity.setEndTime(times.end());
            activityRepository.updateById(activity);
        }
    }

    private static boolean isReorderable(Activity activity, int day) {
        return Objects.equals(activity.getDayNumber(), day)
                && (activity.getEndDayNumber() == null || activity.getEndDayNumber().equals(day))
                && !Boolean.TRUE.equals(activity.getIsStartingPoint());
    }

    private static int tripDayCount(Trip trip) {
        if (trip.getStartDate() == null || trip.getEndDate() == null) return 1;
        return (int) Math.max(1, java.time.temporal.ChronoUnit.DAYS.between(trip.getStartDate(), trip.getEndDate()) + 1);
    }

    @Override
    @Transactional
    public void reorderActivities(UUID tripId, ReorderActivitiesRequest request, UUID userId) {
        tripAccessGuard.requireEditAccess(tripId, userId);

        // Order is derived from activity times, so this endpoint is deprecated and kept only for
        // backward compatibility. It persists nothing, so it publishes nothing: an
        // activity.reordered here made every other member refetch an unchanged itinerary.
        log.info("Activities reorder requested in trip: {} (deprecated - order by time)", tripId);
    }

    /** For one activity: its linked place's translations are read here. */
    private ActivityResponse mapToActivityResponse(Activity activity, Place place) {
        return mapToActivityResponse(activity, place, place == null ? null
                : placeRepository.findTranslationsByPlaceIds(List.of(place.getId())).get(place.getId()),
                activity.getLocalEventId() == null ? null
                        : localEventRepository.findLiveSummariesByIds(List.of(activity.getLocalEventId()))
                                .get(activity.getLocalEventId()));
    }

    private ActivityResponse mapToActivityResponse(Activity activity, Place place,
                                                   List<PlaceTranslation> placeTranslations,
                                                   com.ds.goroute.localevent.domain.LocalEvent localEvent) {
        String language = AcceptLanguageFilter.currentCode();
        // The name was copied from the place when the activity was added: it is returned in
        // the reader's language while it is still one of the place's names, in the field every
        // client already shows. A name somebody wrote by hand is returned as written.
        String localizedName = place == null ? null : PlaceTranslationService.localizedCopy(
                activity.getName(), place.getTitle(), placeTranslations, language);
        int checkedInCount = checkinRepository.findByActivityId(activity.getId()).size();

        // Calculate actual spent from expenses
        List<Expense> expenses = expenseRepository.findByActivityId(activity.getId());
        BigDecimal actualSpent = expenses.stream()
                .map(Expense::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<UUID, List<MediaAsset>> assetsByExpense = mediaAssetRepository
                .findByEntityIds("EXPENSE", expenses.stream().map(Expense::getId).toList())
                .stream()
                .filter(asset -> asset.getAssetRole() == null
                        || "PHOTO".equalsIgnoreCase(asset.getAssetRole()))
                .collect(Collectors.groupingBy(MediaAsset::getEntityId));

        // Map expenses to response
        List<ExpenseResponse> expenseResponses = expenses.stream()
                .map(expense -> mapToExpenseResponse(
                        expense, assetsByExpense.getOrDefault(expense.getId(), List.of())))
                .collect(Collectors.toList());

        String address = firstNonBlank(place != null ? place.getAddress() : null, activity.getAddress());
        BigDecimal latitude = place != null && place.getLatitude() != null
                ? place.getLatitude()
                : activity.getLat();
        BigDecimal longitude = place != null && place.getLongitude() != null
                ? place.getLongitude()
                : activity.getLng();
        BigDecimal rating = placeRating(place, activity.getRating());
        // An event stop shows the event's own cover, not the photo of the venue it happens at.
        String photoUrl = localEvent != null && isNonBlank(localEvent.getCoverUrl())
                ? localEvent.getCoverUrl()
                : firstNonBlank(place != null ? place.getThumbnail() : null, activity.getPhotoUrl());

        return ActivityResponse.builder()
                .id(activity.getId())
                .tripId(activity.getTripId())
                .dayNumber(activity.getDayNumber())
                .placeId(activity.getPlaceId())
                .customPlaceId(activity.getCustomPlaceId())
                .placeRefId(activity.getPlaceRefId())
                .openHours(parseOpenHours(place))
                .place(mapPlaceSummary(place, PlaceTranslationService.localizedName(placeTranslations, language)))
                .name(localizedName != null ? localizedName : activity.getName())
                .address(address)
                .lat(latitude)
                .lng(longitude)
                .endLat(activity.getEndLat())
                .endLng(activity.getEndLng())
                .endAddress(activity.getEndAddress())
                .startTime(activity.getStartTime())
                .endTime(activity.getEndTime())
                .endDayNumber(activity.getEndDayNumber())
                .estimatedCost(activity.getEstimatedCost())
                .costCurrency(activity.getCostCurrency())
                .category(activity.getCategory())
                .transportMode(activity.getTransportMode() != null ? activity.getTransportMode().toString() : null)
                .distanceToNext(activity.getDistanceToNext())
                .durationToNext(activity.getDurationToNext())
                .distanceValueToNext(activity.getDistanceValueToNext())
                .durationValueToNext(activity.getDurationValueToNext())
                .rating(rating)
                .photoUrl(photoUrl)
                .notes(activity.getNotes())
                .description(activity.getDescription())
                .status(activity.getStatus().toString())
                .checkedIn(false)
                .checkedInCount(checkedInCount)
                .isAccommodation(activity.getIsAccommodation())
                .isStartingPoint(activity.getIsStartingPoint())
                .startingPointDate(activity.getStartingPointDate())
                .isPinned(Boolean.TRUE.equals(activity.getIsPinned()))
                .actualSpent(actualSpent)
                .expenseCount(expenses.size())
                .expenses(expenseResponses)
                .bookingId(activity.getBookingId())
                .bookingSource(activity.getBookingSource())
                .localEventId(activity.getLocalEventId())
                .localEvent(localEvent == null ? null : localEventResponses.summary(localEvent))
                .build();
    }

    /** The linked place's weekly hours; null when it has none or they are unreadable. */
    private Map<String, List<String>> parseOpenHours(Place place) {
        if (place == null || !isNonBlank(place.getOpenHours())) return null;
        try {
            Map<String, List<String>> hours = OPEN_HOURS_MAPPER.readValue(place.getOpenHours(), new TypeReference<>() {});
            return hours == null || hours.isEmpty() ? null : hours;
        } catch (JsonProcessingException exception) {
            log.warn("Unreadable open hours of place {}: {}", place.getId(), exception.getOriginalMessage());
            return null;
        }
    }

    private Place findLinkedPlace(Activity activity) {
        UUID internalId = linkedInternalPlaceId(activity);
        if (internalId != null) {
            Place place = placeRepository.findById(internalId).orElse(null);
            if (place != null) {
                return place;
            }
        }
        return isNonBlank(activity.getPlaceId()) && parseUuid(activity.getPlaceId()) == null
                ? placeRepository.findByPlaceId(activity.getPlaceId())
                : null;
    }

    private Place resolveLinkedPlace(
            Activity activity,
            Map<UUID, Place> placesById,
            Map<String, Place> placesByExternalId) {
        UUID internalId = linkedInternalPlaceId(activity);
        Place place = internalId != null ? placesById.get(internalId) : null;
        if (place != null) {
            return place;
        }
        return isNonBlank(activity.getPlaceId())
                ? placesByExternalId.get(activity.getPlaceId())
                : null;
    }

    private UUID linkedInternalPlaceId(Activity activity) {
        return activity.getPlaceRefId() != null
                ? activity.getPlaceRefId()
                : parseUuid(activity.getPlaceId());
    }

    private UUID parseUuid(String value) {
        if (!isNonBlank(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private ActivityPlaceSummaryResponse mapPlaceSummary(Place place, String localizedName) {
        if (place == null) {
            return null;
        }
        return ActivityPlaceSummaryResponse.builder()
                .id(place.getId())
                .placeId(place.getPlaceId())
                // In the reader's language when the place has that name; its title otherwise.
                .name(localizedName != null ? localizedName : place.getTitle())
                .address(place.getAddress())
                .lat(place.getLatitude())
                .lng(place.getLongitude())
                .category(place.getCategory())
                .placeGroup(place.getPlaceGroup() != null ? place.getPlaceGroup().name() : null)
                .rating(placeRating(place, null))
                .reviewCount(place.getReviewCount())
                .thumbnail(place.getThumbnail())
                .build();
    }

    private BigDecimal placeRating(Place place, BigDecimal fallback) {
        if (place == null) {
            return fallback;
        }
        BigDecimal displayRating = PlaceDisplayRating.of(place);
        return displayRating != null ? displayRating : fallback;
    }

    private String firstNonBlank(String preferred, String fallback) {
        return isNonBlank(preferred) ? preferred.trim() : fallback;
    }

    private boolean isNonBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private ExpenseResponse mapToExpenseResponse(Expense expense, List<MediaAsset> photoAssets) {
        // Handle paidBy - can be registered user or guest
        UserResponse paidByUser = null;
        if (expense.getPaidBy() != null) {
            User user = userRepository.findById(expense.getPaidBy()).orElse(null);
            if (user != null) {
                paidByUser = UserResponse.builder()
                        .id(user.getId())
                        .email(user.getEmail())
                        .username(user.getUsername())
                        .fullName(user.getFullName())
                        .avatarUrl(user.getAvatarUrl())
                        .build();
            }
        } else if (expense.getPaidByGuestName() != null) {
            // Guest payer
            paidByUser = UserResponse.builder()
                    .id(null)
                    .email(null)
                    .username(expense.getPaidByGuestName())
                    .fullName(expense.getPaidByGuestName())
                    .avatarUrl(null)
                    .build();
        }

        // Get splits
        List<ExpenseSplit> splits = expenseSplitRepository.findByExpenseId(expense.getId());
        List<ExpenseSplitResponse> splitResponses = splits.stream()
                .map(split -> {
                    // Handle guest members (userId can be null)
                    UserResponse userResponse = null;
                    if (split.getUserId() != null) {
                        User user = userRepository.findById(split.getUserId()).orElse(null);
                        if (user != null) {
                            userResponse = UserResponse.builder()
                                    .id(user.getId())
                                    .email(user.getEmail())
                                    .username(user.getUsername())
                                    .fullName(user.getFullName())
                                    .avatarUrl(user.getAvatarUrl())
                                    .build();
                        }
                    } else if (split.getGuestName() != null) {
                        // Guest member - create UserResponse with guest info
                        userResponse = UserResponse.builder()
                                .id(null) // Guest has no userId
                                .email(null)
                                .username(split.getGuestName())
                                .fullName(split.getGuestName())
                                .avatarUrl(null)
                                .build();
                    }
                    return ExpenseSplitResponse.builder()
                            .id(split.getId())
                            .user(userResponse)
                            .guestMemberId(split.getGuestMemberId())
                            .amount(split.getAmount())
                            .isPaid(split.getIsSettled())
                            .build();
                })
                .collect(Collectors.toList());

        List<MemoryImageResponse> photoResponses = MediaAssetResponseMapper.toImageResponses(photoAssets);
        List<String> photoUrlsList = MediaAssetResponseMapper.toUrls(photoResponses);

        return ExpenseResponse.builder()
                .id(expense.getId())
                .amount(expense.getAmount())
                .currency(expense.getCurrency())
                .category(expense.getCategory() != null ? expense.getCategory().toString() : null)
                .description(expense.getDescription())
                .activityId(expense.getActivityId())
                .paidBy(paidByUser)
                .paidByGuestMemberId(expense.getPaidByGuestMemberId())
                .splits(splitResponses)
                .photoUrls(photoUrlsList)
                .photoUrlsV2(photoResponses)
                .expenseDate(expense.getExpenseDate() != null ? expense.getExpenseDate() : expense.getCreatedAt())
                .createdAt(expense.getCreatedAt())
                .paymentSource(expense.getPaymentSource() == null ? null : expense.getPaymentSource().name())
                .build();
    }
}
