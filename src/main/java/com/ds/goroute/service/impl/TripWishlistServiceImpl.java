package com.ds.goroute.service.impl;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.CreateTripWishlistItemRequest;
import com.ds.goroute.dto.request.UpdateActivityRequest;
import com.ds.goroute.dto.request.UpdateTripWishlistItemRequest;
import com.ds.goroute.dto.response.ActivityResponse;
import com.ds.goroute.dto.response.TripWishlistItemResponse;
import com.ds.goroute.dto.response.TripWishlistPromotionResponse;
import com.ds.goroute.dto.response.UserResponse;
import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripWishlistItem;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.repository.TripWishlistRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.ActivityService;
import com.ds.goroute.service.TripAccessGuard;
import com.ds.goroute.service.TripRealtimePublisher;
import com.ds.goroute.service.TripWishlistService;
import com.ds.goroute.type.PlaceVisibilityStatus;
import com.ds.goroute.type.TripRealtimeEventType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The wish list of a trip: places its members want to visit and have not put on a day, and the
 * backup options attached to an activity.
 *
 * <p>Who may do what: any accepted member reads the list and adds a wish (viewers included: the
 * list is where the group collects ideas). Whoever added an item, or anyone who may edit the
 * trip, changes its note or removes it. Everything that touches the plan itself needs edit
 * access: saving or attaching an item as a backup of an activity, detaching it, promoting it.
 * Putting a wish on a day is an ordinary activity creation carrying {@code wishlistItemId}
 * ({@code ActivityServiceImpl.createActivity}).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TripWishlistServiceImpl implements TripWishlistService {

    /** Wishes and backups one trip may hold. */
    static final int MAX_ITEMS = 200;
    /** Backup options one activity may have. */
    static final int MAX_BACKUPS_PER_ACTIVITY = 5;

    private final TripWishlistRepository wishlist;
    private final TripAccessGuard tripAccessGuard;
    private final ActivityRepository activities;
    private final ActivityService activityService;
    private final PlaceRepository places;
    private final UserRepository users;
    private final TripRealtimePublisher realtime;

    @Override
    @Transactional(readOnly = true)
    public List<TripWishlistItemResponse> list(UUID tripId, UUID userId) {
        tripAccessGuard.requireAccess(tripId, userId);
        List<TripWishlistItem> items = wishlist.findByTripId(tripId, MAX_ITEMS);
        Map<UUID, User> people = new HashMap<>();
        List<UUID> authorIds = items.stream().map(TripWishlistItem::getAddedBy).filter(Objects::nonNull).distinct().toList();
        if (!authorIds.isEmpty()) {
            for (User user : users.findByIds(authorIds)) people.put(user.getId(), user);
        }
        return items.stream().map(item -> response(item, people.get(item.getAddedBy()))).toList();
    }

    @Override
    @Transactional
    public TripWishlistItemResponse add(UUID tripId, CreateTripWishlistItemRequest request, UUID userId) {
        UUID activityId = request.getBackupForActivityId();
        if (activityId == null) {
            tripAccessGuard.requireAccess(tripId, userId);
        } else {
            tripAccessGuard.requireEditAccess(tripId, userId);
            requireBackupTarget(tripId, activityId);
        }
        Place place = request.getPlaceId() == null ? null : visiblePlace(request.getPlaceId());
        String name = firstText(request.getName(), place == null ? null : place.getTitle());
        if (name == null) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "name is required for a place outside the catalogue");
        }
        List<TripWishlistItem> existing = wishlist.findByTripId(tripId, MAX_ITEMS);
        // The same place saved twice for the same purpose is the item already there.
        if (place != null) {
            for (TripWishlistItem item : existing) {
                if (place.getId().equals(item.getPlaceRefId()) && Objects.equals(activityId, item.getBackupForActivityId())) {
                    return response(item);
                }
            }
        }
        if (existing.size() >= MAX_ITEMS) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "The wish list is full");
        }
        TripWishlistItem item = TripWishlistItem.builder()
                .id(UUID.randomUUID())
                .tripId(tripId)
                .backupForActivityId(activityId)
                .placeId(place == null ? null : place.getId().toString())
                .placeRefId(place == null ? null : place.getId())
                .mapboxId(place == null ? text(request.getMapboxId()) : null)
                .name(cut(name, 255))
                .address(cut(firstText(place == null ? null : place.getAddress(), request.getAddress()), 500))
                .lat(place != null && place.getLatitude() != null ? place.getLatitude() : request.getLat())
                .lng(place != null && place.getLongitude() != null ? place.getLongitude() : request.getLng())
                .category(text(request.getCategory()))
                .photoUrl(text(request.getPhotoUrl()))
                .note(text(request.getNote()))
                .addedBy(userId)
                .build();
        wishlist.insert(item);
        log.info("Trip wishlist: item {} added to trip {}{}", item.getId(), tripId,
                activityId == null ? "" : " as a backup of activity " + activityId);
        realtime.publishAfterCommit(TripRealtimeEventType.WISHLIST_UPDATED, tripId, item.getId(), userId);
        return response(reload(tripId, item.getId()));
    }

    @Override
    @Transactional
    public TripWishlistItemResponse update(UUID tripId, UUID itemId, UpdateTripWishlistItemRequest request, UUID userId) {
        Trip trip = tripAccessGuard.requireAccess(tripId, userId);
        TripWishlistItem item = reload(tripId, itemId);
        boolean editor = tripAccessGuard.canEdit(trip, userId);
        boolean detach = Boolean.TRUE.equals(request.getDetach());
        if (request.getBackupForActivityId() != null || detach) {
            if (!editor) throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Only trip editors may change backup options");
            UUID target = detach ? null : request.getBackupForActivityId();
            if (target != null && !target.equals(item.getBackupForActivityId())) requireBackupTarget(tripId, target);
            wishlist.updateBackupFor(tripId, itemId, target);
        }
        if (request.getNote() != null) {
            if (!editor && !userId.equals(item.getAddedBy())) {
                throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Only the person who added it or a trip editor may change it");
            }
            wishlist.updateNote(tripId, itemId, text(request.getNote()));
        }
        realtime.publishAfterCommit(TripRealtimeEventType.WISHLIST_UPDATED, tripId, itemId, userId);
        return response(reload(tripId, itemId));
    }

    @Override
    @Transactional
    public void delete(UUID tripId, UUID itemId, UUID userId) {
        Trip trip = tripAccessGuard.requireAccess(tripId, userId);
        TripWishlistItem item = reload(tripId, itemId);
        if (!tripAccessGuard.canEdit(trip, userId) && !userId.equals(item.getAddedBy())) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Only the person who added it or a trip editor may remove it");
        }
        if (wishlist.softDelete(tripId, itemId) > 0) {
            realtime.publishAfterCommit(TripRealtimeEventType.WISHLIST_UPDATED, tripId, itemId, userId);
        }
    }

    @Override
    @Transactional
    public TripWishlistPromotionResponse promote(UUID tripId, UUID itemId, UUID userId) {
        tripAccessGuard.requireEditAccess(tripId, userId);
        TripWishlistItem item = reload(tripId, itemId);
        if (item.getBackupForActivityId() == null) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "The item is not a backup of an activity");
        }
        UUID activityId = item.getBackupForActivityId();
        Activity activity = activities.findById(activityId)
                .filter(found -> tripId.equals(found.getTripId()))
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Activity not found"));

        // What the activity is now becomes the backup; read before the activity is changed.
        TripWishlistItem former = TripWishlistItem.builder()
                .id(item.getId())
                .tripId(tripId)
                .placeId(activity.getPlaceId())
                .placeRefId(activity.getPlaceRefId() != null ? activity.getPlaceRefId() : uuid(activity.getPlaceId()))
                .mapboxId(activity.getMapboxId())
                .name(cut(activity.getName(), 255))
                .address(cut(activity.getAddress(), 500))
                .lat(activity.getLat())
                .lng(activity.getLng())
                .category(activity.getCategory())
                .photoUrl(activity.getPhotoUrl())
                .note(item.getNote())
                .build();

        // place_ref_id wins over place_id when the app reads the link, so both move together.
        if (item.getPlaceRefId() != null) {
            activities.assignPlace(activityId, item.getPlaceRefId(), item.getLat(), item.getLng());
        } else {
            activities.assignMapPlace(tripId, activityId, item.getLat(), item.getLng(), item.getMapboxId());
        }
        // Day, times, notes and cost stay: only which place the stop is changes. An empty address
        // clears the former place's one (a null would leave it).
        ActivityResponse updated = activityService.updateActivity(tripId, activityId, UpdateActivityRequest.builder()
                .name(item.getName())
                .address(item.getAddress() == null ? "" : item.getAddress())
                .category(item.getCategory() != null ? item.getCategory() : activity.getCategory())
                .build(), userId);
        wishlist.updatePlaceAndNote(former);
        log.info("Trip wishlist: backup {} promoted on activity {} of trip {}", itemId, activityId, tripId);
        realtime.publishAfterCommit(TripRealtimeEventType.WISHLIST_UPDATED, tripId, itemId, userId);
        return TripWishlistPromotionResponse.builder()
                .activity(updated)
                .backup(response(reload(tripId, itemId)))
                .build();
    }

    /**
     * The activity of this trip that takes backups: it exists and has room. Transport legs take backups too
     * (owner, 2026-12-14): the old check also refused every stop that had a transport mode set.
     */
    private void requireBackupTarget(UUID tripId, UUID activityId) {
        activities.findById(activityId)
                .filter(found -> tripId.equals(found.getTripId()))
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Activity not found"));
        if (wishlist.countBackupsOfActivity(tripId, activityId) >= MAX_BACKUPS_PER_ACTIVITY) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "This activity already has "
                    + MAX_BACKUPS_PER_ACTIVITY + " backup options");
        }
    }

    private Place visiblePlace(UUID placeId) {
        return places.findById(placeId)
                .filter(place -> place.getVisibilityStatus() == null
                        || place.getVisibilityStatus() == PlaceVisibilityStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorConstant.PLACE_NOT_FOUND, "Place not found"));
    }

    private TripWishlistItem reload(UUID tripId, UUID itemId) {
        return wishlist.findById(tripId, itemId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Wish list item not found"));
    }

    private TripWishlistItemResponse response(TripWishlistItem item) {
        User author = item.getAddedBy() == null ? null
                : users.findByIds(List.of(item.getAddedBy())).stream().findFirst().orElse(null);
        return response(item, author);
    }

    private static TripWishlistItemResponse response(TripWishlistItem item, User author) {
        return TripWishlistItemResponse.builder()
                .id(item.getId())
                .tripId(item.getTripId())
                .backupForActivityId(item.getBackupForActivityId())
                .placeId(item.getPlaceRefId())
                .mapboxId(item.getMapboxId())
                .name(item.getName())
                .address(item.getAddress())
                .lat(item.getLat())
                .lng(item.getLng())
                .category(item.getCategory())
                .photoUrl(item.getPhotoUrl())
                .note(item.getNote())
                .addedBy(author == null ? null : UserResponse.builder()
                        .id(author.getId())
                        .fullName(author.getFullName())
                        .avatarUrl(author.getAvatarUrl())
                        .build())
                .createdAt(item.getCreatedAt())
                .build();
    }

    private static UUID uuid(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String text(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstText(String first, String second) {
        String value = text(first);
        return value != null ? value : text(second);
    }

    private static String cut(String value, int max) {
        String trimmed = text(value);
        if (trimmed == null || trimmed.length() <= max) return trimmed;
        return trimmed.substring(0, max);
    }
}
