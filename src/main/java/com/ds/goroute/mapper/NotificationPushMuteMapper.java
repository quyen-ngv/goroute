package com.ds.goroute.mapper;

import com.ds.goroute.type.NotificationGroup;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Mapper
public interface NotificationPushMuteMapper {

    List<NotificationGroup> selectGroupsByUserId(@Param("userId") UUID userId);

    List<UUID> selectMutedUserIds(@Param("group") NotificationGroup group,
                                  @Param("userIds") Collection<UUID> userIds);

    int insert(@Param("userId") UUID userId, @Param("group") NotificationGroup group);

    int delete(@Param("userId") UUID userId, @Param("group") NotificationGroup group);
}
