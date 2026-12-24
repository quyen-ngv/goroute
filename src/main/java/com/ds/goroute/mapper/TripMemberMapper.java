package com.ds.goroute.mapper;

import com.ds.goroute.entity.TripCount;
import com.ds.goroute.entity.TripMember;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface TripMemberMapper {
    int insert(TripMember member);
    
    TripMember selectById(@Param("id") UUID id);
    
    List<TripMember> selectByTripId(@Param("tripId") UUID tripId);
    
    List<TripMember> selectByUserId(@Param("userId") UUID userId);
    
    TripMember selectByTripIdAndUserId(@Param("tripId") UUID tripId, @Param("userId") UUID userId);

    /**
     * The same rows as {@link #selectByTripIdAndUserId} for a whole list of trips at once,
     * so rendering a trip list costs one query instead of one per trip.
     */
    List<TripMember> selectByTripIdsAndUserId(@Param("tripIds") List<UUID> tripIds,
                                              @Param("userId") UUID userId);

    /** ACCEPTED member rows per trip; trips without any have no row. */
    List<TripCount> countAcceptedByTripIds(@Param("tripIds") List<UUID> tripIds);

    List<TripMember> selectByIds(@Param("ids") java.util.Collection<UUID> ids);

    int updateById(TripMember member);
    
    int deleteById(@Param("id") UUID id);
    
    int deleteByTripIdAndUserId(@Param("tripId") UUID tripId, @Param("userId") UUID userId);
    
    List<TripMember> selectPendingByUserId(@Param("userId") UUID userId);
    
    List<TripMember> selectGuestsByEmail(@Param("email") String email);

    TripMember selectNextOwner(@Param("tripId") UUID tripId, @Param("ownerId") UUID ownerId);
}
