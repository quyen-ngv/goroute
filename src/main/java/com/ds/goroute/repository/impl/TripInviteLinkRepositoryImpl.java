package com.ds.goroute.repository.impl;

import com.ds.goroute.entity.TripInviteLink;
import com.ds.goroute.mapper.TripInviteLinkMapper;
import com.ds.goroute.repository.TripInviteLinkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class TripInviteLinkRepositoryImpl implements TripInviteLinkRepository {

    private final TripInviteLinkMapper mapper;

    @Override
    public Optional<TripInviteLink> findByTripId(UUID tripId) {
        return Optional.ofNullable(mapper.selectByTripId(tripId));
    }

    @Override
    public Optional<TripInviteLink> findByToken(String token) {
        return Optional.ofNullable(mapper.selectByToken(token));
    }

    @Override
    public void insertIfAbsent(TripInviteLink link) {
        mapper.insertIfAbsent(link);
    }

    @Override
    public void deleteByTripId(UUID tripId) {
        mapper.deleteByTripId(tripId);
    }
}
