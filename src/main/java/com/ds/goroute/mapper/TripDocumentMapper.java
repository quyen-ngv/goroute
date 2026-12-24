package com.ds.goroute.mapper;

import com.ds.goroute.entity.TripDocument;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface TripDocumentMapper {

    List<TripDocument> selectByTripId(@Param("tripId") UUID tripId, @Param("limit") int limit);

    TripDocument selectById(@Param("tripId") UUID tripId, @Param("id") UUID id);

    int countByTripAndOwner(@Param("tripId") UUID tripId, @Param("ownerId") UUID ownerId);

    List<TripDocument> selectByOwnerId(@Param("ownerId") UUID ownerId);

    int insert(TripDocument document);

    int updateDetails(TripDocument document);

    int deleteById(@Param("tripId") UUID tripId, @Param("id") UUID id);

    int deleteByTripId(@Param("tripId") UUID tripId);

    int deleteByOwnerId(@Param("ownerId") UUID ownerId);

    List<String> selectObjectKeysByTripId(@Param("tripId") UUID tripId);
}
