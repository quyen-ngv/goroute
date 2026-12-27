package com.ds.goroute.repository.impl;

import com.ds.goroute.dto.ExpenseSplitCount;
import com.ds.goroute.entity.Expense;
import com.ds.goroute.mapper.ExpenseMapper;
import com.ds.goroute.repository.ExpenseRepository;
import com.ds.goroute.type.ExpenseCategory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class ExpenseRepositoryImpl implements ExpenseRepository {
    
    private final ExpenseMapper expenseMapper;
    
    @Override
    public void insert(Expense expense) {
        expenseMapper.insert(expense);
    }
    
    @Override
    public Optional<Expense> findById(UUID id) {
        return Optional.ofNullable(expenseMapper.selectById(id));
    }

    @Override
    public List<Expense> findByTripId(UUID tripId) {
        return expenseMapper.selectByTripId(tripId);
    }

    @Override
    public java.util.Map<UUID, java.math.BigDecimal> sumByTripIds(Collection<UUID> tripIds) {
        java.util.Map<UUID, java.math.BigDecimal> totals = new java.util.HashMap<>();
        List<UUID> ids = tripIds.stream().distinct().toList();
        for (List<UUID> batch : com.google.common.collect.Lists.partition(ids, 500)) {
            expenseMapper.sumByTripIds(batch).forEach(row -> totals.put(row.getTripId(), row.getTotal()));
        }
        return totals;
    }
    
    @Override
    public List<Expense> findByActivityId(UUID activityId) {
        return expenseMapper.selectByActivityId(activityId);
    }
    
    @Override
    public List<Expense> findByPaidBy(UUID userId) {
        return expenseMapper.selectByPaidBy(userId);
    }
    
    @Override
    public int reassignGuestPayerToUser(UUID guestMemberId, UUID userId) {
        return expenseMapper.reassignGuestPayerToUser(guestMemberId, userId);
    }

    @Override
    public List<ExpenseSplitCount> findSplitCountsByTripId(UUID tripId) {
        return expenseMapper.selectSplitCountsByTripId(tripId);
    }

    @Override
    public List<Expense> findByTripIdPage(UUID tripId, ExpenseCategory category, int limit, int offset) {
        return expenseMapper.selectByTripIdPage(tripId, category, limit, offset);
    }

    /** An empty IN () is a syntax error, and a very long one is slow to plan. */
    private static List<Expense> inChunks(Collection<UUID> ids,
                                          java.util.function.Function<Collection<UUID>, List<Expense>> query) {
        if (ids == null || ids.isEmpty()) return List.of();
        List<UUID> all = ids.stream().distinct().toList();
        List<Expense> result = new ArrayList<>();
        for (int from = 0; from < all.size(); from += 500) {
            result.addAll(query.apply(all.subList(from, Math.min(all.size(), from + 500))));
        }
        return result;
    }

    @Override
    public void updateById(Expense expense) {
        expenseMapper.updateById(expense);
    }
    
    @Override
    public void update(Expense expense) {
        expenseMapper.updateById(expense);
    }
    
    @Override
    public List<Expense> findAll() {
        return expenseMapper.selectAll();
    }
    
    @Override
    public void deleteById(UUID id) {
        expenseMapper.deleteById(id);
    }
    
    @Override
    public void deleteByTripId(UUID tripId) {
        expenseMapper.deleteByTripId(tripId);
    }
}
