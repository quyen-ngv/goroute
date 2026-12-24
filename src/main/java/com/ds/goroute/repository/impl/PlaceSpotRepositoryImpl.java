package com.ds.goroute.repository.impl;

import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.PlaceSpot;
import com.ds.goroute.mapper.PlaceSpotMapper;
import com.ds.goroute.repository.PlaceSpotRepository;
import com.ds.goroute.type.PlaceSpotKind;
import com.ds.goroute.type.PlaceSpotStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class PlaceSpotRepositoryImpl implements PlaceSpotRepository {

    private final PlaceSpotMapper mapper;

    @Override
    public void insert(PlaceSpot spot) {
        mapper.insert(spot);
    }

    @Override
    public Optional<PlaceSpot> findById(UUID id) {
        return Optional.ofNullable(mapper.findById(id));
    }

    @Override
    public Optional<PlaceSpot> lock(UUID id) {
        return Optional.ofNullable(mapper.lock(id));
    }

    @Override
    public List<PlaceSpot> findByUser(UUID userId, int limit, int offset) {
        return mapper.findByUser(userId, limit, offset);
    }

    @Override
    public long countByUser(UUID userId) {
        return mapper.countByUser(userId);
    }

    @Override
    public long countSubmittedSince(UUID userId, LocalDateTime since) {
        return mapper.countSubmittedSince(userId, since);
    }

    @Override
    public boolean cancel(UUID id, UUID userId, LocalDateTime now) {
        return mapper.cancel(id, userId, now) > 0;
    }

    @Override
    public boolean decide(UUID id, PlaceSpotStatus status, UUID placeId, String rejectionReason, UUID decidedBy,
                          LocalDateTime now) {
        return mapper.decide(id, status.name(), placeId, rejectionReason, decidedBy, now) > 0;
    }

    @Override
    public List<PlaceSpot> findAdminPage(PlaceSpotStatus status, PlaceSpotKind kind, String q, int limit, int offset) {
        return mapper.findAdminPage(status == null ? null : status.name(), kind == null ? null : kind.name(), q, limit, offset);
    }

    @Override
    public long countAdmin(PlaceSpotStatus status, PlaceSpotKind kind, String q) {
        return mapper.countAdmin(status == null ? null : status.name(), kind == null ? null : kind.name(), q);
    }

    @Override
    public List<PlaceSpot> findPendingNear(double latitude, double longitude, double radiusMeters,
                                           UUID excludeUserId, UUID excludeId, int limit) {
        return mapper.findPendingNear(latitude, longitude, radiusMeters, excludeUserId, excludeId, limit);
    }

    @Override
    public List<Place> findPlacesNear(double latitude, double longitude, double radiusMeters, boolean visibleOnly,
                                      int limit) {
        return mapper.findPlacesNear(latitude, longitude, radiusMeters, visibleOnly, limit);
    }

    @Override
    public long countCheckinsWithLocationKey(String locationKey) {
        return mapper.countCheckinsWithLocationKey(locationKey);
    }
}
