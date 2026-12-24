package com.ds.goroute.service.expense;

import com.ds.goroute.repository.ExpensePayerRepository;
import com.ds.goroute.repository.SettlementRepository;
import com.ds.goroute.repository.TripFundRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Hands a guest's place in the trip ledger to the account the guest became (epic 05 §2.2).
 *
 * <p>The ledger reads {@code expense_payers} and {@code settlements}; the guest link flows
 * already move {@code expense_splits} and {@code expenses.paid_by*}. Without this the guest's
 * payments and settlements stayed on the guest id, so the linked user showed up twice in the
 * balances (once owing their shares, once owed what they paid) and the suggested transfers
 * asked people to pay a "Guest" nobody could receive for.
 */
@Component
@RequiredArgsConstructor
public class GuestLedgerMover {

    private final ExpensePayerRepository payerRepository;
    private final SettlementRepository settlementRepository;
    private final TripFundRepository tripFundRepository;

    /** Expenses this guest paid towards: alone, as one of several payers, or on a pre-V268 row. */
    public int countExpensesPaidBy(UUID guestMemberId) {
        return payerRepository.countExpensesPaidByGuest(guestMemberId);
    }

    /**
     * Whether the trip's money still names this guest: as a payer, in a share, on a live
     * settlement or as the fund's holder. Such a guest cannot be removed from the trip — the rows
     * would point at a member that no longer exists and the balances would show a "Guest" owing
     * or owed money nobody can settle.
     */
    public boolean isOnLedger(UUID guestMemberId) {
        return payerRepository.countLedgerRowsOfGuest(guestMemberId) > 0;
    }

    /** A guest share merged into the user's share on the same expense: its "paid" marks move with it. */
    public void relinkShare(UUID guestSplitId, UUID userSplitId) {
        settlementRepository.relinkSplit(guestSplitId, userSplitId);
    }

    /**
     * The guest's payments become the user's (merged into the user's own payment on an expense
     * both paid towards), and so do the settlements the guest gave or got; a settlement between
     * the guest and that same user becomes a payment to oneself and is soft-deleted.
     */
    public void moveToUser(UUID guestMemberId, UUID userId) {
        payerRepository.moveGuestToUser(guestMemberId, userId);
        settlementRepository.moveGuestToUser(guestMemberId, userId);
        tripFundRepository.moveGuestHolderToUser(guestMemberId, userId);
    }
}
