package com.ds.goroute.mapper;

import com.ds.goroute.entity.GooglePlaceCheck;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** SQL of {@code google_place_checks} (V322, epic 09). */
@Mapper
public interface GooglePlaceCheckMapper {

    /** Inserts or replaces everything except when a change was last applied. */
    int upsert(GooglePlaceCheck check);

    GooglePlaceCheck findByPlaceId(@Param("placeId") UUID placeId);

    GooglePlaceCheck lockByPlaceId(@Param("placeId") UUID placeId);

    /** Most recently checked first; null filters are not applied. */
    List<GooglePlaceCheck> findPage(@Param("status") String status, @Param("field") String field,
                                    @Param("limit") int limit, @Param("offset") int offset);

    long count(@Param("status") String status, @Param("field") String field);

    int updateStatus(@Param("placeId") UUID placeId, @Param("status") String status);

    int markApplied(@Param("placeId") UUID placeId, @Param("status") String status,
                    @Param("changedFields") String changedFields, @Param("appliedBy") UUID appliedBy);

    /** ACTIVE places with a Google id: never compared first, then the longest ago; busiest first among equals. */
    List<UUID> findScanCandidates(@Param("placeGroup") String placeGroup, @Param("limit") int limit);
}
