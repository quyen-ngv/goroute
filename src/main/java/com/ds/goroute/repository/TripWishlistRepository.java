package com.ds.goroute.repository;

import com.ds.goroute.entity.TripWishlistItem;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@code trip_wishlist_items} (V301): a trip's wishes and the backup options of its activities. */
public interface TripWishlistRepository {

    /** The trip's live items, oldest first, at most {@code limit}. */
    List<TripWishlistItem> findByTripId(UUID tripId, int limit);

    /** The live item of that trip; an id from another trip is not found. */
    Optional<TripWishlistItem> findById(UUID tripId, UUID itemId);

    int countByTripId(UUID tripId);

    int countBackupsOfActivity(UUID tripId, UUID activityId);

    void insert(TripWishlistItem item);

    /** Overwrites the place fields and the note of the item; returns the rows changed. */
    int updatePlaceAndNote(TripWishlistItem item);

    int updateNote(UUID tripId, UUID itemId, String note);

    /** Makes the item a backup of the activity, or a plain wish when {@code activityId} is null. */
    int updateBackupFor(UUID tripId, UUID itemId, UUID activityId);

    int softDelete(UUID tripId, UUID itemId);

    /** Puts a removed item of that trip back; returns the rows changed. */
    int restore(UUID tripId, UUID itemId);
}
