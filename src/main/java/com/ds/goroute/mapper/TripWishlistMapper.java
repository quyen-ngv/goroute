package com.ds.goroute.mapper;

import com.ds.goroute.entity.TripWishlistItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface TripWishlistMapper {

    List<TripWishlistItem> selectByTripId(@Param("tripId") UUID tripId, @Param("limit") int limit);

    TripWishlistItem selectById(@Param("tripId") UUID tripId, @Param("id") UUID id);

    int countByTripId(@Param("tripId") UUID tripId);

    int countBackupsOfActivity(@Param("tripId") UUID tripId, @Param("activityId") UUID activityId);

    int insert(TripWishlistItem item);

    int updatePlaceAndNote(TripWishlistItem item);

    int updateNote(@Param("tripId") UUID tripId, @Param("id") UUID id, @Param("note") String note);

    int updateBackupFor(@Param("tripId") UUID tripId, @Param("id") UUID id, @Param("activityId") UUID activityId);

    int softDelete(@Param("tripId") UUID tripId, @Param("id") UUID id);

    int restore(@Param("tripId") UUID tripId, @Param("id") UUID id);
}
