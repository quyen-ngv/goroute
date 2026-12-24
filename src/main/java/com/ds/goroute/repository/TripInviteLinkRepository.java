package com.ds.goroute.repository;

import com.ds.goroute.entity.TripInviteLink;

import java.util.Optional;
import java.util.UUID;

public interface TripInviteLinkRepository {

    Optional<TripInviteLink> findByTripId(UUID tripId);

    Optional<TripInviteLink> findByToken(String token);

    /** Stores {@code link} unless the trip already has one. */
    void insertIfAbsent(TripInviteLink link);

    void deleteByTripId(UUID tripId);
}
