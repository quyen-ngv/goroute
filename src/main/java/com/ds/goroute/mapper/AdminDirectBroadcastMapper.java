package com.ds.goroute.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** Recipients of an admin direct-message broadcast: everyone the sender has no 1:1 thread with yet. */
@Mapper
public interface AdminDirectBroadcastMapper {

    int countRecipients(@Param("senderId") UUID senderId);

    /** Most recently active first, so the people likeliest to read it get it first. */
    List<UUID> findRecipientIds(@Param("senderId") UUID senderId);
}
