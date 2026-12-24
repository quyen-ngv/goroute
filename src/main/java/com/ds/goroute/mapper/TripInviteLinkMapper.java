package com.ds.goroute.mapper;

import com.ds.goroute.entity.TripInviteLink;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.UUID;

@Mapper
public interface TripInviteLinkMapper {

    TripInviteLink selectByTripId(@Param("tripId") UUID tripId);

    TripInviteLink selectByToken(@Param("token") String token);

    /** Keeps the link already there when two requests create one at once. */
    int insertIfAbsent(TripInviteLink link);

    int deleteByTripId(@Param("tripId") UUID tripId);
}
