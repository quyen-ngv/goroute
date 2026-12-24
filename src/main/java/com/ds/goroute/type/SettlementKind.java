package com.ds.goroute.type;

/**
 * What a settlement stands for (epic 05). Every kind moves money between two people of the
 * trip in the ledger the same way; the kind only says why, so the fund view and the payment
 * history can tell them apart.
 */
public enum SettlementKind {
    /** A payment someone recorded (POST /settlements). */
    PAYMENT,
    /** An old build's "mark as paid" on one share; {@code split_id} names the share. */
    SHARE_MARK,
    /** A member puts money into the trip fund: member to holder. */
    FUND_CONTRIBUTION,
    /** The fund pays a member back: holder to member. */
    FUND_REFUND,
    /** The fund changes hands: old holder to new holder, for what was left in it. */
    FUND_HANDOVER;

    public boolean isFund() {
        return this == FUND_CONTRIBUTION || this == FUND_REFUND || this == FUND_HANDOVER;
    }
}
