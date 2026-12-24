package com.ds.goroute.repository;

import com.ds.goroute.entity.ModerationAppeal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ModerationAppealRepository {

    /** 1 when inserted, 0 when the takedown already has an appeal. */
    int insert(ModerationAppeal appeal);

    Optional<ModerationAppeal> findById(UUID id);

    Optional<ModerationAppeal> findByTakedownId(UUID takedownId);

    List<ModerationAppeal> findQueue(String status, int limit, int offset);

    long countQueue(String status);

    /** 1 when the appeal was still PENDING and is now decided. */
    int decide(UUID id, String status, String decisionNote, UUID reviewedBy);
}
