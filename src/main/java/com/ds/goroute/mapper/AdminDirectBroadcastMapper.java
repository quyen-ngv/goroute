package com.ds.goroute.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * Recipients of an admin direct-message broadcast: an announcement segment, narrowed by when the
 * sender last wrote to each person. Both queries share one WHERE fragment.
 */
@Mapper
public interface AdminDirectBroadcastMapper {

    int countRecipients(@Param("senderId") UUID senderId,
                        @Param("contactFilter") String contactFilter,
                        @Param("notMessagedDays") Integer notMessagedDays,
                        @Param("audience") String audience,
                        @Param("userIds") List<UUID> userIds,
                        @Param("withinDays") Integer withinDays,
                        @Param("onlyWithDevice") boolean onlyWithDevice);

    /** Most recently active first, so the people likeliest to read it get it first. */
    List<UUID> findRecipientIds(@Param("senderId") UUID senderId,
                                @Param("contactFilter") String contactFilter,
                                @Param("notMessagedDays") Integer notMessagedDays,
                                @Param("audience") String audience,
                                @Param("userIds") List<UUID> userIds,
                                @Param("withinDays") Integer withinDays,
                                @Param("onlyWithDevice") boolean onlyWithDevice);
}
