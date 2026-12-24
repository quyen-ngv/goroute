package com.ds.goroute.mapper;

import com.ds.goroute.entity.ModerationAppeal;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** Appeals against takedowns (E10-S03.6, V316). */
@Mapper
public interface ModerationAppealMapper {

    int insert(ModerationAppeal appeal);

    ModerationAppeal findById(@Param("id") UUID id);

    ModerationAppeal findByTakedownId(@Param("takedownId") UUID takedownId);

    List<ModerationAppeal> findQueue(@Param("status") String status,
                                     @Param("limit") int limit,
                                     @Param("offset") int offset);

    long countQueue(@Param("status") String status);

    int decide(@Param("id") UUID id,
               @Param("status") String status,
               @Param("decisionNote") String decisionNote,
               @Param("reviewedBy") UUID reviewedBy);
}
