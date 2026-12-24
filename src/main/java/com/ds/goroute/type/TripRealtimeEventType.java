package com.ds.goroute.type;

/**
 * Stable, version-one names for the small invalidation events emitted on a trip topic.
 *
 * <p>These values are part of the WebSocket contract. Clients must ignore an event name they do
 * not understand so a newer server never breaks an older app.
 */
public enum TripRealtimeEventType {
    TRIP_UPDATED("trip.updated"),
    TRIP_DELETED("trip.deleted"),
    ACTIVITY_CREATED("activity.created"),
    ACTIVITY_UPDATED("activity.updated"),
    ACTIVITY_DELETED("activity.deleted"),
    ACTIVITY_REORDERED("activity.reordered"),
    EXPENSE_CREATED("expense.created"),
    EXPENSE_UPDATED("expense.updated"),
    EXPENSE_DELETED("expense.deleted"),
    EXPENSE_SPLITS_UPDATED("expense.splitsUpdated"),
    EXPENSE_PAYMENT_UPDATED("expense.paymentUpdated"),
    /** A comment on an expense; entityId is the expense, payload {@code commentId}. */
    EXPENSE_COMMENT_ADDED("expense.commentAdded"),
    /** Balances may have moved: an expense, a settlement or the ledger settings changed. */
    LEDGER_UPDATED("ledger.updated"),
    NOTE_CREATED("note.created"),
    NOTE_UPDATED("note.updated"),
    NOTE_DELETED("note.deleted"),
    MEMORY_CREATED("memory.created"),
    MEMORY_UPDATED("memory.updated"),
    MEMORY_DELETED("memory.deleted"),
    MEMBER_INVITED("member.invited"),
    MEMBER_ACCEPTED("member.accepted"),
    MEMBER_DECLINED("member.declined"),
    MEMBER_REMOVED("member.removed"),
    MEMBER_ROLE_UPDATED("member.roleUpdated"),
    MEMBER_GUEST_UPDATED("member.guestUpdated"),
    COMMENT_CREATED("comment.created"),
    COMMENT_UPDATED("comment.updated"),
    COMMENT_DELETED("comment.deleted"),
    COMMENT_REACTED("comment.reacted"),
    /** A member's recorded route changed; entityId is that member, payload {@code dates}. */
    TRACK_UPDATED("track.updated"),
    /**
     * The trip's wish list or an activity's backup options changed; entityId is the item. Clients
     * reload the list.
     */
    WISHLIST_UPDATED("wishlist.updated"),
    /**
     * A trip document shared with the trip (visibility TRIP) was added, changed, made private or
     * removed; entityId is the document. Private documents never raise it. Clients reload the list.
     */
    DOCUMENT_UPDATED("document.updated");

    private final String wireValue;

    TripRealtimeEventType(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }
}
