package com.ds.goroute.mapper;

import com.ds.goroute.entity.UserCheckinCompanion;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Mapper
public interface UserCheckinCompanionMapper {

    /** Adds the rows; a person already tagged on the check-in is left as they are. */
    int insertAll(@Param("companions") List<UserCheckinCompanion> companions);

    /** Removes the given people from one check-in. */
    int deleteUsers(@Param("checkinId") UUID checkinId, @Param("userIds") Collection<UUID> userIds);

    /** The companions of a page of check-ins, oldest tag first within each. */
    List<UserCheckinCompanion> selectByCheckinIds(@Param("checkinIds") Collection<UUID> checkinIds);

    /**
     * People {@code userId} follows or is followed by, both ways first, then the most recent
     * edge; without deleted accounts or blocks in either direction. {@code query} (already
     * escaped for LIKE) filters on name or username; null takes everyone.
     */
    List<com.ds.goroute.dto.response.CheckinCompanionResponse> selectFollowCandidates(
            @Param("userId") UUID userId,
            @Param("query") String query,
            @Param("limit") int limit);
}
