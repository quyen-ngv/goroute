package com.ds.goroute.repository;

import com.ds.goroute.entity.TripFund;
import com.ds.goroute.mapper.TripFundMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/** {@code trip_funds} (V314): at most one live fund per trip. */
@Repository
@RequiredArgsConstructor
public class TripFundRepository {

    private final TripFundMapper mapper;

    public void insert(TripFund fund) {
        mapper.insert(fund);
    }

    public void update(TripFund fund) {
        mapper.updateById(fund);
    }

    public Optional<TripFund> findLiveByTripId(UUID tripId) {
        return Optional.ofNullable(mapper.selectLiveByTripId(tripId));
    }

    public void softDelete(UUID id) {
        mapper.softDelete(id);
    }

    /** A guest became this user: a fund the guest held is now the user's to hold. */
    public void moveGuestHolderToUser(UUID guestMemberId, UUID userId) {
        mapper.moveGuestHolderToUser(guestMemberId, userId);
    }
}
