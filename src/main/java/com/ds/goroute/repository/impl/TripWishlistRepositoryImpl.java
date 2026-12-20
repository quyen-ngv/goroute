package com.ds.goroute.repository.impl;

import com.ds.goroute.entity.TripWishlistItem;
import com.ds.goroute.mapper.TripWishlistMapper;
import com.ds.goroute.repository.TripWishlistRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class TripWishlistRepositoryImpl implements TripWishlistRepository {

    private final TripWishlistMapper mapper;

    @Override
    public List<TripWishlistItem> findByTripId(UUID tripId, int limit) {
        return mapper.selectByTripId(tripId, limit);
    }

    @Override
    public Optional<TripWishlistItem> findById(UUID tripId, UUID itemId) {
        return Optional.ofNullable(mapper.selectById(tripId, itemId));
    }

    @Override
    public int countByTripId(UUID tripId) {
        return mapper.countByTripId(tripId);
    }

    @Override
    public int countBackupsOfActivity(UUID tripId, UUID activityId) {
        return mapper.countBackupsOfActivity(tripId, activityId);
    }

    @Override
    public void insert(TripWishlistItem item) {
        mapper.insert(item);
    }

    @Override
    public int updatePlaceAndNote(TripWishlistItem item) {
        return mapper.updatePlaceAndNote(item);
    }

    @Override
    public int updateNote(UUID tripId, UUID itemId, String note) {
        return mapper.updateNote(tripId, itemId, note);
    }

    @Override
    public int updateBackupFor(UUID tripId, UUID itemId, UUID activityId) {
        return mapper.updateBackupFor(tripId, itemId, activityId);
    }

    @Override
    public int softDelete(UUID tripId, UUID itemId) {
        return mapper.softDelete(tripId, itemId);
    }

    @Override
    public int restore(UUID tripId, UUID itemId) {
        return mapper.restore(tripId, itemId);
    }
}
