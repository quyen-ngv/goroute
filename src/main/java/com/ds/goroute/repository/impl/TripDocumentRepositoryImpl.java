package com.ds.goroute.repository.impl;

import com.ds.goroute.entity.TripDocument;
import com.ds.goroute.mapper.TripDocumentMapper;
import com.ds.goroute.repository.TripDocumentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class TripDocumentRepositoryImpl implements TripDocumentRepository {

    private final TripDocumentMapper mapper;

    @Override
    public List<TripDocument> findByTripId(UUID tripId, int limit) {
        return mapper.selectByTripId(tripId, limit);
    }

    @Override
    public Optional<TripDocument> findById(UUID tripId, UUID documentId) {
        return Optional.ofNullable(mapper.selectById(tripId, documentId));
    }

    @Override
    public int countByTripAndOwner(UUID tripId, UUID ownerId) {
        return mapper.countByTripAndOwner(tripId, ownerId);
    }

    @Override
    public List<TripDocument> findByOwnerId(UUID ownerId) {
        return mapper.selectByOwnerId(ownerId);
    }

    @Override
    public List<String> findObjectKeysByTripId(UUID tripId) {
        return mapper.selectObjectKeysByTripId(tripId);
    }

    @Override
    public void insert(TripDocument document) {
        mapper.insert(document);
    }

    @Override
    public int updateDetails(TripDocument document) {
        return mapper.updateDetails(document);
    }

    @Override
    public int delete(UUID tripId, UUID documentId) {
        return mapper.deleteById(tripId, documentId);
    }

    @Override
    public int deleteByTripId(UUID tripId) {
        return mapper.deleteByTripId(tripId);
    }

    @Override
    public int deleteByOwnerId(UUID ownerId) {
        return mapper.deleteByOwnerId(ownerId);
    }
}
