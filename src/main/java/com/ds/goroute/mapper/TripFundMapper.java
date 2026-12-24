package com.ds.goroute.mapper;

import com.ds.goroute.entity.TripFund;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.UUID;

@Mapper
public interface TripFundMapper {
    int insert(TripFund fund);

    int updateById(TripFund fund);

    TripFund selectLiveByTripId(@Param("tripId") UUID tripId);

    int softDelete(@Param("id") UUID id);

    int moveGuestHolderToUser(@Param("guestMemberId") UUID guestMemberId, @Param("userId") UUID userId);
}
