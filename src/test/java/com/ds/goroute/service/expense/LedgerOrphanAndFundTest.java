package com.ds.goroute.service.expense;

import com.ds.goroute.entity.Expense;
import com.ds.goroute.entity.ExpenseSplit;
import com.ds.goroute.entity.Settlement;
import com.ds.goroute.service.expense.ExpenseComposition.PayerLine;
import com.ds.goroute.service.expense.LedgerCalculator.CurrencyLedger;
import com.ds.goroute.type.SettlementKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The owner's report (2026-12-23): every expense of a trip deleted, yet "Công nợ nhóm" still
 * showed a debt between the owner and a guest. And the shared fund, which must keep the same
 * ledger arithmetic.
 */
class LedgerOrphanAndFundTest {

    private final UUID tripId = UUID.randomUUID();
    private final ParticipantRef owner = ParticipantRef.user(UUID.randomUUID());
    private final ParticipantRef member = ParticipantRef.user(UUID.randomUUID());
    private final ParticipantRef guest = ParticipantRef.guest(UUID.randomUUID());

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    private Settlement settlement(ParticipantRef from, ParticipantRef to, String amount, SettlementKind kind,
                                  UUID splitId) {
        return Settlement.builder()
                .id(UUID.randomUUID())
                .tripId(tripId)
                .fromUserId(from.userId())
                .fromGuestMemberId(from.guestMemberId())
                .toUserId(to.userId())
                .toGuestMemberId(to.guestMemberId())
                .amount(money(amount))
                .currency("VND")
                .kind(kind)
                .splitId(splitId)
                .build();
    }

    private Expense expense(String amount) {
        return Expense.builder().id(UUID.randomUUID()).tripId(tripId).amount(money(amount)).currency("VND").build();
    }

    private static ExpenseSplit share(Expense expense, ParticipantRef person, String amount) {
        return ExpenseSplit.builder()
                .id(UUID.randomUUID())
                .expenseId(expense.getId())
                .userId(person.userId())
                .guestMemberId(person.guestMemberId())
                .amount(money(amount))
                .build();
    }

    private static Map<String, CurrencyLedger> balances(LedgerService.Book book) {
        return LedgerCalculator.balances(book.expenseLines(), book.payments());
    }

    @Test
    @DisplayName("a 'mark as paid' left live after its expense was deleted leaves no debt behind")
    void markPaidWithoutItsShareMovesNothing() {
        // The guest's share of a dinner the owner paid was marked paid by an old build; the
        // expense was deleted and the mark brought back from the payment history.
        Settlement orphan = settlement(guest, owner, "150000", SettlementKind.SHARE_MARK, UUID.randomUUID());

        LedgerService.Book book = LedgerService.book(List.of(), List.of(orphan), Map.of(), Map.of());

        assertThat(book.payments()).isEmpty();
        assertThat(balances(book)).isEmpty();
    }

    @Test
    @DisplayName("a 'mark as paid' still counts while its share exists, and a real payment always counts")
    void liveShareKeepsItsMarkAndPaymentsStay() {
        Expense dinner = expense("300000");
        ExpenseSplit guestShare = share(dinner, guest, "150000");
        ExpenseSplit ownerShare = share(dinner, owner, "150000");
        Settlement mark = settlement(guest, owner, "150000", SettlementKind.SHARE_MARK, guestShare.getId());
        Settlement payment = settlement(owner, guest, "50000", SettlementKind.PAYMENT, null);

        LedgerService.Book book = LedgerService.book(List.of(dinner), List.of(mark, payment),
                Map.of(dinner.getId(), List.of(new PayerLine(owner, money("300000")))),
                Map.of(dinner.getId(), List.of(guestShare, ownerShare)));

        assertThat(book.payments()).hasSize(2);
        CurrencyLedger vnd = balances(book).get("VND");
        // Owner: paid 300k, owes 150k, got 150k back from the mark, then paid the guest 50k.
        assertThat(vnd.members().get(owner).net()).isEqualByComparingTo("50000");
        assertThat(vnd.members().get(guest).net()).isEqualByComparingTo("-50000");
    }

    @Test
    @DisplayName("restore refuses a 'mark as paid' whose share is gone")
    void restoreNeedsTheShare() {
        SettlementService service = new SettlementService(null, null, null, null, null, null, null, null);
        Settlement deleted = settlement(guest, owner, "150000", SettlementKind.SHARE_MARK, UUID.randomUUID());
        deleted.setDeletedAt(java.time.LocalDateTime.now());

        assertThat(service.restorable(deleted, null)).isFalse();
    }

    @Test
    @DisplayName("fund: contributions and a fund-paid dinner keep the ledger at zero and the fund adds up")
    void fundKeepsTheLedgerArithmetic() {
        ParticipantRef holder = owner;
        UUID fundId = UUID.randomUUID();
        Settlement fromMember = settlement(member, holder, "500000", SettlementKind.FUND_CONTRIBUTION, null);
        Settlement fromGuest = settlement(guest, holder, "300000", SettlementKind.FUND_CONTRIBUTION, null);
        Settlement holdersOwn = settlement(holder, holder, "200000", SettlementKind.FUND_CONTRIBUTION, null);
        List.of(fromMember, fromGuest, holdersOwn).forEach(row -> row.setFundId(fundId));
        Expense dinner = expense("600000");
        List<ExpenseSplit> shares = List.of(share(dinner, holder, "200000"), share(dinner, member, "200000"),
                share(dinner, guest, "200000"));
        List<PayerLine> paidByHolder = List.of(new PayerLine(holder, money("600000")));

        TripFundService.Summary fund = TripFundService.summarize(holder, List.of(fromMember, fromGuest, holdersOwn),
                List.of(new TripFundService.FundExpense(dinner.getId(), dinner.getAmount(), paidByHolder, shares)));

        assertThat(fund.total().contributed()).isEqualByComparingTo("1000000");
        assertThat(fund.total().spent()).isEqualByComparingTo("600000");
        assertThat(fund.balance()).isEqualByComparingTo("400000");
        assertThat(fund.members().get(member).balance()).isEqualByComparingTo("300000");
        assertThat(fund.members().get(guest).balance()).isEqualByComparingTo("100000");
        assertThat(fund.members().get(holder).balance()).isEqualByComparingTo("0");
        BigDecimal parts = fund.members().values().stream().map(TripFundService.Totals::balance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(parts).isEqualByComparingTo(fund.balance());

        // The same rows in the ledger: the holder's own contribution moves nothing, the nets sum
        // to zero, and each person's net is what the fund still holds for them.
        LedgerService.Book book = LedgerService.book(List.of(dinner), List.of(fromMember, fromGuest, holdersOwn),
                Map.of(dinner.getId(), paidByHolder), Map.of(dinner.getId(), shares));
        assertThat(book.payments()).hasSize(2);
        CurrencyLedger vnd = balances(book).get("VND");
        assertThat(vnd.nets().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("0");
        assertThat(vnd.members().get(member).net()).isEqualByComparingTo("300000");
        assertThat(vnd.members().get(guest).net()).isEqualByComparingTo("100000");
        assertThat(vnd.members().get(holder).net()).isEqualByComparingTo("-400000");
    }

    @Test
    @DisplayName("fund: refunding everyone brings every part and every net back to zero")
    void refundsCloseTheFund() {
        ParticipantRef holder = owner;
        Settlement in = settlement(member, holder, "500000", SettlementKind.FUND_CONTRIBUTION, null);
        Settlement back = settlement(holder, member, "500000", SettlementKind.FUND_REFUND, null);

        TripFundService.Summary fund = TripFundService.summarize(holder, List.of(in, back), List.of());
        LedgerService.Book book = LedgerService.book(List.of(), List.of(in, back), Map.of(), Map.of());

        assertThat(fund.balance()).isEqualByComparingTo("0");
        assertThat(fund.members().get(member).balance()).isEqualByComparingTo("0");
        assertThat(balances(book).get("VND").members().get(member).net()).isEqualByComparingTo("0");
    }
}
