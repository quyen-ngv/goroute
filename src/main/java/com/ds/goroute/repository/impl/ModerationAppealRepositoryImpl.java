package com.ds.goroute.repository.impl;

import com.ds.goroute.entity.ModerationAppeal;
import com.ds.goroute.mapper.ModerationAppealMapper;
import com.ds.goroute.repository.ModerationAppealRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class ModerationAppealRepositoryImpl implements ModerationAppealRepository {

    private final ModerationAppealMapper mapper;

    @Override
    public int insert(ModerationAppeal appeal) {
        return mapper.insert(appeal);
    }

    @Override
    public Optional<ModerationAppeal> findById(UUID id) {
        return Optional.ofNullable(mapper.findById(id));
    }

    @Override
    public Optional<ModerationAppeal> findByTakedownId(UUID takedownId) {
        return Optional.ofNullable(mapper.findByTakedownId(takedownId));
    }

    @Override
    public List<ModerationAppeal> findQueue(String status, int limit, int offset) {
        return mapper.findQueue(status, limit, offset);
    }

    @Override
    public long countQueue(String status) {
        return mapper.countQueue(status);
    }

    @Override
    public int decide(UUID id, String status, String decisionNote, UUID reviewedBy) {
        return mapper.decide(id, status, decisionNote, reviewedBy);
    }
}
