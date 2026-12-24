package com.ds.goroute.service.expense;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.FundEntryRequest;
import com.ds.goroute.dto.request.LedgerParticipantRequest;
import com.ds.goroute.dto.request.TripFundRequest;
import com.ds.goroute.dto.response.SettlementResponse;
import com.ds.goroute.dto.response.TripFundResponse;
import com.ds.goroute.dto.response.TripFundStateResponse;
import com.ds.goroute.dto.response.WalletPersonResponse;
import com.ds.goroute.entity.Expense;
import com.ds.goroute.entity.ExpenseSplit;
import com.ds.goroute.entity.Settlement;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripFund;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ExpenseRepository;
import com.ds.goroute.repository.ExpenseSplitRepository;
import com.ds.goroute.repository.SettlementRepository;
import com.ds.goroute.repository.TripFundRepository;
import com.ds.goroute.service.BetaAccessService;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.TripAccessGuard;
import com.ds.goroute.service.TripRealtimePublisher;
import com.ds.goroute.service.expense.ExpenseComposition.PayerLine;
import com.ds.goroute.service.expense.ExpenseParticipants.TripRoster;
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.type.SettlementKind;
import com.ds.goroute.type.SettlementMethod;
import com.ds.goroute.type.TripRealtimeEventType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A trip's shared fund, "quỹ chung" (epic 05 S02.6). The group puts money into one pocket, the
 * holder's, and pays shared costs from it.
 *
 * <p>The fund is not a new kind of person in the ledger: every movement is an ordinary
 * settlement between two people of the trip — a contribution goes from the member to the holder,
 * a refund from the holder to the member, a handover from the old holder to the new one — and an
 * expense paid from the fund is an expense paid by the holder, marked with {@code fund_id}. The
 * balances therefore stay {@code paid − owed + settledOut − settledIn}, summing to zero per
 * currency, and the fund view only regroups those rows: what each person put in, got back and
 * spent through the fund.
 *
 * <p>Open when {@code LEDGER.SHARED_FUND_ENABLED} is on, and to beta users while it is off. Reading
 * and recording a contribution: any member of the trip; setting up, changing, deleting and
 * refunding everyone: the owner or an editor. No notifications: a holder records a whole group's
 * contributions at once, and each would be one push.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TripFundService {

    private static final Pattern CURRENCY_CODE = Pattern.compile("[A-Z]{3}");

    private final TripFundRepository fundRepository;
    private final SettlementRepository settlementRepository;
    private final ExpenseRepository expenseRepository;
    private final ExpenseSplitRepository expenseSplitRepository;
    private final ExpenseLedgerStore ledgerStore;
    private final TripAccessGuard tripAccessGuard;
    private final ExpenseParticipants participants;
    private final TripRealtimePublisher tripRealtimePublisher;
    private final BusinessConfigService businessConfig;
    private final BetaAccessService betaAccess;

    /** Contribution or refund, as the request names it. */
    enum EntryType { CONTRIBUTION, REFUND }

    public boolean enabledFor(UUID userId) {
        return businessConfig.getBoolean(BusinessConfigKey.LEDGER_SHARED_FUND_ENABLED) || betaAccess.isBetaUser(userId);
    }

    /** The trip's live fund, for expenses paid from it. */
    public Optional<TripFund> liveFund(UUID tripId) {
        return fundRepository.findLiveByTripId(tripId);
    }

    /** The holder as a ledger participant. */
    public static ParticipantRef holderOf(TripFund fund) {
        return ParticipantRef.of(fund.getHolderUserId(), fund.getHolderGuestMemberId());
    }

    @Transactional(readOnly = true)
    public TripFundStateResponse get(UUID tripId, UUID userId) {
        Trip trip = tripAccessGuard.requireAccess(tripId, userId);
        return state(trip, userId);
    }

    @Transactional
    public TripFundStateResponse create(UUID tripId, TripFundRequest request, UUID userId) {
        requireEnabled(userId);
        Trip trip = tripAccessGuard.requireEditAccess(tripId, userId);
        if (fundRepository.findLiveByTripId(tripId).isPresent()) throw invalid("This trip already has a fund");
        if (request.getHolder() == null) throw invalid("Choose who keeps the fund");
        if (request.getCurrency() == null) throw invalid("Choose the fund's currency");
        ParticipantRef holder = member(participants.roster(trip), request.getHolder());
        TripFund fund = TripFund.builder()
                .id(UUID.randomUUID())
                .tripId(tripId)
                .name(blankToNull(request.getName()))
                .currency(code(request.getCurrency()))
                .holderUserId(holder.userId())
                .holderGuestMemberId(holder.guestMemberId())
                .createdBy(userId)
                .build();
        fundRepository.insert(fund);
        publish(tripId, fund.getId(), userId);
        log.info("Fund {} created in trip {} by {}", fund.getId(), tripId, userId);
        return state(trip, userId);
    }

    /**
     * Name, holder or currency. A new holder takes over what is left in the fund: a handover
     * settlement from the old holder to the new one, so the old holder no longer owes the group
     * the money they handed on. The currency changes only while the fund is still empty.
     */
    @Transactional
    public TripFundStateResponse update(UUID tripId, TripFundRequest request, UUID userId) {
        requireEnabled(userId);
        Trip trip = tripAccessGuard.requireEditAccess(tripId, userId);
        TripFund fund = requireFund(tripId);
        if (request.getName() != null) fund.setName(blankToNull(request.getName()));
        if (request.getCurrency() != null) {
            String currency = code(request.getCurrency());
            if (!currency.equals(fund.getCurrency())) {
                if (!isEmpty(fund)) throw invalid("The currency cannot change once the fund has entries or expenses");
                fund.setCurrency(currency);
            }
        }
        if (request.getHolder() != null) {
            ParticipantRef current = holderOf(fund);
            ParticipantRef next = member(participants.roster(trip), request.getHolder());
            if (!next.equals(current)) {
                BigDecimal left = summary(fund).balance();
                if (left.signum() > 0) {
                    settlementRepository.insert(entry(fund, current, next, left, SettlementKind.FUND_HANDOVER,
                            SettlementMethod.OTHER, null, null, userId));
                }
                fund.setHolderUserId(next.userId());
                fund.setHolderGuestMemberId(next.guestMemberId());
            }
        }
        fundRepository.update(fund);
        publish(tripId, fund.getId(), userId);
        return state(trip, userId);
    }

    /** Only an empty fund: one with entries or expenses would take part of the balances with it. */
    @Transactional
    public void delete(UUID tripId, UUID userId) {
        tripAccessGuard.requireEditAccess(tripId, userId);
        TripFund fund = requireFund(tripId);
        if (!isEmpty(fund)) {
            throw invalid("Delete the fund's contributions, refunds and expenses first");
        }
        fundRepository.softDelete(fund.getId());
        publish(tripId, fund.getId(), userId);
    }

    /** "Nộp quỹ" (member to holder) or "hoàn quỹ" (holder to member), by any member of the trip. */
    @Transactional
    public SettlementResponse addEntry(UUID tripId, FundEntryRequest request, UUID userId) {
        requireEnabled(userId);
        Trip trip = tripAccessGuard.requireAccess(tripId, userId);
        TripFund fund = requireFund(tripId);
        ParticipantRef person = member(participants.roster(trip), request.getMember());
        EntryType type = entryType(request.getType());
        LocalDateTime paidAt = request.getPaidAt() == null ? LocalDateTime.now() : request.getPaidAt();
        if (paidAt.isAfter(LocalDateTime.now().plusDays(1))) throw invalid("A payment cannot be in the future");
        ParticipantRef holder = holderOf(fund);
        Settlement settlement = type == EntryType.CONTRIBUTION
                ? entry(fund, person, holder, request.getAmount(), SettlementKind.FUND_CONTRIBUTION,
                        request.getMethod(), request.getNote(), paidAt, userId)
                : entry(fund, holder, person, request.getAmount(), SettlementKind.FUND_REFUND,
                        request.getMethod(), request.getNote(), paidAt, userId);
        settlementRepository.insert(settlement);
        publish(tripId, settlement.getId(), userId);
        Settlement saved = settlementRepository.findById(settlement.getId()).orElse(settlement);
        return SettlementService.toResponse(saved, describe(List.of(saved)));
    }

    /** Pays every person whose part of the fund is above zero back what is left of it. */
    @Transactional
    public List<SettlementResponse> refundAll(UUID tripId, UUID userId) {
        requireEnabled(userId);
        tripAccessGuard.requireEditAccess(tripId, userId);
        TripFund fund = requireFund(tripId);
        ParticipantRef holder = holderOf(fund);
        List<Settlement> written = new ArrayList<>();
        summary(fund).members().forEach((person, totals) -> {
            if (totals.balance().signum() <= 0) return;
            Settlement refund = entry(fund, holder, person, totals.balance(), SettlementKind.FUND_REFUND,
                    SettlementMethod.CASH, null, LocalDateTime.now(), userId);
            settlementRepository.insert(refund);
            written.add(refund);
        });
        if (!written.isEmpty()) publish(tripId, fund.getId(), userId);
        Map<ParticipantRef, WalletPersonResponse> people = describe(written);
        return written.stream().map(row -> SettlementService.toResponse(row, people)).toList();
    }

    // --- the fund view ---------------------------------------------------------------------

    /** One person's part of the fund. */
    record Totals(BigDecimal contributed, BigDecimal refunded, BigDecimal spent) {
        static final Totals ZERO = new Totals(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        BigDecimal balance() {
            return contributed.subtract(refunded).subtract(spent);
        }

        Totals plus(BigDecimal in, BigDecimal back, BigDecimal used) {
            return new Totals(contributed.add(in), refunded.add(back), spent.add(used));
        }
    }

    /** The fund regrouped: totals, each person's part, and the expenses it paid. */
    record Summary(Totals total, Map<ParticipantRef, Totals> members, List<UUID> expenseIds) {
        BigDecimal balance() {
            return total.balance();
        }
    }

    /** One expense paid from the fund, as the summary reads it. */
    record FundExpense(UUID id, BigDecimal amount, List<PayerLine> payers, List<ExpenseSplit> splits) {
    }

    private Summary summary(TripFund fund) {
        List<Expense> expenses = expenseRepository.findByTripId(fund.getTripId()).stream()
                .filter(expense -> fund.getId().equals(expense.getFundId()))
                .filter(expense -> fund.getCurrency().equalsIgnoreCase(expense.getCurrency()))
                .toList();
        Map<UUID, List<PayerLine>> payers = ledgerStore.payersOf(expenses);
        Map<UUID, List<ExpenseSplit>> splits = expenseSplitRepository
                .findByExpenseIds(expenses.stream().map(Expense::getId).toList()).stream()
                .collect(Collectors.groupingBy(ExpenseSplit::getExpenseId));
        List<FundExpense> paid = expenses.stream()
                .map(expense -> new FundExpense(expense.getId(), expense.getAmount(),
                        payers.getOrDefault(expense.getId(), List.of()),
                        splits.getOrDefault(expense.getId(), List.of())))
                .toList();
        return summarize(holderOf(fund), settlementRepository.findActiveByFundId(fund.getId()), paid);
    }

    /**
     * Pure: contributions, refunds and the shares of fund-paid expenses per person. A share that
     * names nobody (or what the shares leave of the amount) is the first payer's, as in the
     * ledger, so the people's balances add up to the fund's.
     */
    static Summary summarize(ParticipantRef holder, List<Settlement> entries, List<FundExpense> expenses) {
        Map<ParticipantRef, Totals> members = new LinkedHashMap<>();
        if (holder != null) members.put(holder, Totals.ZERO);
        Totals total = Totals.ZERO;
        for (Settlement entry : entries) {
            SettlementKind kind = SettlementService.kindOf(entry);
            BigDecimal amount = entry.getAmount() == null ? BigDecimal.ZERO : entry.getAmount();
            if (kind == SettlementKind.FUND_CONTRIBUTION) {
                ParticipantRef from = SettlementService.from(entry);
                if (from == null) continue;
                members.merge(from, Totals.ZERO.plus(amount, BigDecimal.ZERO, BigDecimal.ZERO), TripFundService::add);
                total = total.plus(amount, BigDecimal.ZERO, BigDecimal.ZERO);
            } else if (kind == SettlementKind.FUND_REFUND) {
                ParticipantRef to = SettlementService.to(entry);
                if (to == null) continue;
                members.merge(to, Totals.ZERO.plus(BigDecimal.ZERO, amount, BigDecimal.ZERO), TripFundService::add);
                total = total.plus(BigDecimal.ZERO, amount, BigDecimal.ZERO);
            }
            // A handover moves the money between holders; nobody's part changes.
        }
        List<UUID> expenseIds = new ArrayList<>();
        for (FundExpense expense : expenses) {
            expenseIds.add(expense.id());
            BigDecimal amount = expense.amount() == null ? BigDecimal.ZERO : expense.amount();
            BigDecimal assigned = BigDecimal.ZERO;
            for (ExpenseSplit split : expense.splits()) {
                ParticipantRef person = ParticipantRef.of(split.getUserId(), split.getGuestMemberId());
                if (person == null || split.getAmount() == null) continue;
                members.merge(person, Totals.ZERO.plus(BigDecimal.ZERO, BigDecimal.ZERO, split.getAmount()),
                        TripFundService::add);
                assigned = assigned.add(split.getAmount());
            }
            BigDecimal rest = amount.subtract(assigned);
            ParticipantRef firstPayer = expense.payers().isEmpty() ? holder : expense.payers().get(0).participant();
            if (rest.signum() != 0 && firstPayer != null) {
                members.merge(firstPayer, Totals.ZERO.plus(BigDecimal.ZERO, BigDecimal.ZERO, rest), TripFundService::add);
            }
            total = total.plus(BigDecimal.ZERO, BigDecimal.ZERO, amount);
        }
        return new Summary(total, members, expenseIds);
    }

    private static Totals add(Totals a, Totals b) {
        return a.plus(b.contributed(), b.refunded(), b.spent());
    }

    private TripFundStateResponse state(Trip trip, UUID userId) {
        TripFund fund = fundRepository.findLiveByTripId(trip.getId()).orElse(null);
        return TripFundStateResponse.builder()
                .enabled(enabledFor(userId))
                .canManage(tripAccessGuard.canEdit(trip, userId))
                .fund(fund == null ? null : response(trip, fund))
                .build();
    }

    private TripFundResponse response(Trip trip, TripFund fund) {
        Summary summary = summary(fund);
        // Everyone of the trip is listed, so the view shows who has not put anything in yet.
        Map<ParticipantRef, Totals> members = new LinkedHashMap<>(summary.members());
        TripRoster roster = participants.roster(trip);
        members.putIfAbsent(ParticipantRef.user(trip.getOwnerId()), Totals.ZERO);
        roster.acceptedUserIds().forEach(id -> members.putIfAbsent(ParticipantRef.user(id), Totals.ZERO));
        roster.guests().keySet().forEach(id -> members.putIfAbsent(ParticipantRef.guest(id), Totals.ZERO));

        Set<ParticipantRef> refs = new LinkedHashSet<>(members.keySet());
        if (fund.getCreatedBy() != null) refs.add(ParticipantRef.user(fund.getCreatedBy()));
        Map<ParticipantRef, WalletPersonResponse> people = participants.describe(refs);
        return TripFundResponse.builder()
                .id(fund.getId())
                .tripId(fund.getTripId())
                .name(fund.getName())
                .currency(fund.getCurrency())
                .holder(ExpenseParticipants.person(holderOf(fund), people))
                .contributed(summary.total().contributed())
                .refunded(summary.total().refunded())
                .spent(summary.total().spent())
                .balance(summary.balance())
                .members(members.entrySet().stream().map(entry -> TripFundResponse.Member.builder()
                        .participant(ExpenseParticipants.person(entry.getKey(), people))
                        .contributed(entry.getValue().contributed())
                        .refunded(entry.getValue().refunded())
                        .spent(entry.getValue().spent())
                        .balance(entry.getValue().balance())
                        .build()).toList())
                .expenseIds(summary.expenseIds())
                .createdBy(fund.getCreatedBy() == null ? null
                        : ExpenseParticipants.person(ParticipantRef.user(fund.getCreatedBy()), people))
                .createdAt(fund.getCreatedAt())
                .build();
    }

    // --- helpers ---------------------------------------------------------------------------

    private boolean isEmpty(TripFund fund) {
        if (!settlementRepository.findActiveByFundId(fund.getId()).isEmpty()) return false;
        return expenseRepository.findByTripId(fund.getTripId()).stream()
                .noneMatch(expense -> fund.getId().equals(expense.getFundId()));
    }

    private static Settlement entry(TripFund fund, ParticipantRef from, ParticipantRef to, BigDecimal amount,
                                    SettlementKind kind, SettlementMethod method, String note, LocalDateTime paidAt,
                                    UUID actorId) {
        return Settlement.builder()
                .id(UUID.randomUUID())
                .tripId(fund.getTripId())
                .fromUserId(from.userId())
                .fromGuestMemberId(from.guestMemberId())
                .toUserId(to.userId())
                .toGuestMemberId(to.guestMemberId())
                .amount(amount)
                .currency(fund.getCurrency())
                .method(method == null ? SettlementMethod.CASH : method)
                .note(blankToNull(note))
                .paidAt(paidAt == null ? LocalDateTime.now() : paidAt)
                .kind(kind)
                .fundId(fund.getId())
                .createdBy(actorId)
                .build();
    }

    private TripFund requireFund(UUID tripId) {
        return fundRepository.findLiveByTripId(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "This trip has no fund"));
    }

    private void requireEnabled(UUID userId) {
        if (!enabledFor(userId)) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "The shared fund is not available yet");
        }
    }

    private static ParticipantRef member(TripRoster roster, LedgerParticipantRequest request) {
        ParticipantRef person = request == null ? null : roster.resolve(request.getUserId(), request.getGuestMemberId());
        if (person == null || !roster.contains(person)) throw invalid("Choose a member of the trip");
        return person;
    }

    private static EntryType entryType(String value) {
        if (value == null || value.isBlank()) return EntryType.CONTRIBUTION;
        try {
            return EntryType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw invalid("type must be CONTRIBUTION or REFUND");
        }
    }

    private Map<ParticipantRef, WalletPersonResponse> describe(Collection<Settlement> rows) {
        Set<ParticipantRef> refs = new LinkedHashSet<>();
        for (Settlement row : rows) {
            refs.add(SettlementService.from(row));
            refs.add(SettlementService.to(row));
            if (row.getCreatedBy() != null) refs.add(ParticipantRef.user(row.getCreatedBy()));
        }
        refs.remove(null);
        return participants.describe(refs);
    }

    private void publish(UUID tripId, UUID entityId, UUID actorId) {
        tripRealtimePublisher.publishAfterCommit(TripRealtimeEventType.LEDGER_UPDATED, tripId, entityId, actorId);
    }

    private static String code(String value) {
        String code = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!CURRENCY_CODE.matcher(code).matches()) throw invalid("Currency must be a 3-letter code");
        return code;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorConstant.INVALID_PARAMETERS, message);
    }
}
