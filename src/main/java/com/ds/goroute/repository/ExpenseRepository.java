package com.ds.goroute.repository;

import com.ds.goroute.dto.ExpenseSplitCount;
import com.ds.goroute.entity.Expense;
import com.ds.goroute.type.ExpenseCategory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExpenseRepository {
    void insert(Expense expense);
    
    Optional<Expense> findById(UUID id);
    
    List<Expense> findAll();
    
    List<Expense> findByTripId(UUID tripId);

    /** Spending per trip in the trip's currency, in one query; a trip with none is absent. */
    java.util.Map<UUID, java.math.BigDecimal> sumByTripIds(java.util.Collection<UUID> tripIds);
    
    List<Expense> findByActivityId(UUID activityId);
    
    List<Expense> findByPaidBy(UUID userId);

    /** Moves the payer of that guest's expenses onto the user the guest became. */
    int reassignGuestPayerToUser(UUID guestMemberId, UUID userId);

    /** Split counts for every expense of a trip, keyed by expense id. */
    List<ExpenseSplitCount> findSplitCountsByTripId(UUID tripId);

    /** One page of a trip's expenses, in the order of {@link #findByTripId}. */
    List<Expense> findByTripIdPage(UUID tripId, ExpenseCategory category, int limit, int offset);

    void updateById(Expense expense);
    
    void update(Expense expense); // Alias for updateById
    
    void deleteById(UUID id);
    
    void deleteByTripId(UUID tripId);
}
