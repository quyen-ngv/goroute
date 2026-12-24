package com.ds.goroute.repository;

import com.ds.goroute.entity.TripDocument;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@code trip_wallet_documents} (V318): the document wallet of a trip. */
public interface TripDocumentRepository {

    /** Every document of the trip, whoever added it, by document date then creation; at most {@code limit}. */
    List<TripDocument> findByTripId(UUID tripId, int limit);

    /** The document of that trip; an id from another trip is not found. */
    Optional<TripDocument> findById(UUID tripId, UUID documentId);

    int countByTripAndOwner(UUID tripId, UUID ownerId);

    List<TripDocument> findByOwnerId(UUID ownerId);

    List<String> findObjectKeysByTripId(UUID tripId);

    void insert(TripDocument document);

    int updateDetails(TripDocument document);

    int delete(UUID tripId, UUID documentId);

    int deleteByTripId(UUID tripId);

    int deleteByOwnerId(UUID ownerId);
}
