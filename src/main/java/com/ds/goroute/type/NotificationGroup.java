package com.ds.goroute.type;

import java.util.Optional;

/**
 * The kinds of push a person can turn off (E04-S06.6). The in-app list keeps every notification;
 * only the push is muted. The names are the API contract and the {@code group_code} of
 * {@code notification_push_mutes}.
 */
public enum NotificationGroup {
    /** Somebody changed a shared trip: activities, notes, members, check-ins, comments. */
    TRIP,
    /** Countdown to a trip, the next activity, weather, todo reminders. */
    REMINDER,
    EXPENSE,
    CHAT,
    /** Likes and comments on the person's posts, and being tagged. */
    SOCIAL,
    /** New posts of followed people. */
    FOLLOWING,
    /** Meetups and saved events. */
    EVENT,
    ANNOUNCEMENT;

    /**
     * The group of a type; empty when it is always pushed. No default branch on purpose: a new
     * type does not compile until somebody decides where it belongs.
     */
    public static Optional<NotificationGroup> of(NotificationType type) {
        return switch (type) {
            case TRIP_UPDATED, TRIP_DELETED, ACTIVITY_ADDED, ACTIVITY_UPDATED, ACTIVITY_DELETED,
                 TRIP_INVITE_DECLINED, TRIP_INVITE_CANCELLED, MEMBER_ADDED, MEMBER_JOINED, MEMBER_ACCEPTED,
                 MEMBER_LEFT, MEMBER_ROLE_UPDATED, GUEST_UPDATED, GUEST_LINKED, CHECKIN, CHECKIN_UPDATED,
                 NOTE_ADDED, NOTE_UPDATED, NOTE_DELETED, TODO_ASSIGNED, MEMORY_ADDED, MEMORY_DELETED,
                 TRIP_BOOK_UPDATED, COMMENT_ADDED, COMMENT_DELETED, ROUTE_OPTIMIZED,
                 TRIP_CLONED -> Optional.of(TRIP);
            case TRIP_REMINDER, TODO_REMINDER, TRIP_STARTS_IN_ONE_WEEK, TRIP_STARTS_IN_THREE_DAYS,
                 TRIP_STARTS_IN_TWO_DAYS, TRIP_STARTS_IN_ONE_DAY, TRIP_STARTS_IN_TWO_HOURS, TRIP_STARTED,
                 ITINERARY_ITEM_PREPARATION, ITINERARY_ITEM_UPCOMING, ITINERARY_ITEM_COMPLETED, TRIP_DAY_PLAN,
                 TRIP_DAY_ENDED, TRIP_DAY_WEATHER_ALERT, TRIP_ENDED, TRIP_SUMMARY -> Optional.of(REMINDER);
            case EXPENSE_ADDED, EXPENSE_UPDATED, EXPENSE_DELETED, PAYMENT_MARKED, PAYMENT_ALL_MARKED,
                 PAYMENT_TRIP_MARKED, PAYMENT_REMINDER, SETTLEMENT_ADDED -> Optional.of(EXPENSE);
            case MARKETPLACE_MESSAGE, CHAT_MENTION -> Optional.of(CHAT);
            case SOCIAL_LIKE, SOCIAL_COMMENT, CHECKIN_COMPANION_TAGGED -> Optional.of(SOCIAL);
            case FOLLOWING_CHECKIN, FOLLOWING_TRIP_SHARED, FOLLOWING_POST -> Optional.of(FOLLOWING);
            case MEETUP_APPROVED, MEETUP_REJECTED, MEETUP_REMOVED, MEETUP_JOIN_REQUESTED,
                 MEETUP_PARTICIPANT_JOINED, MEETUP_REQUEST_ACCEPTED, MEETUP_REQUEST_DECLINED, MEETUP_CANCELLED,
                 MEETUP_INVITED, LOCAL_EVENT_TOMORROW, LOCAL_EVENT_STARTING_SOON, LOCAL_EVENT_OPENING_TODAY,
                 LOCAL_EVENT_ENDING_SOON, LOCAL_EVENT_CANCELLED, LOCAL_EVENT_POSTPONED,
                 LOCAL_EVENT_RESCHEDULED -> Optional.of(EVENT);
            case ADMIN_ANNOUNCEMENT -> Optional.of(ANNOUNCEMENT);
            // Needs an answer, or concerns the person's booking, account or content.
            case TRIP_INVITE, MEMBER_INVITED, MEMBER_JOIN_REQUESTED, MEMBER_ACCESS_GRANTED,
                 MEMBER_JOIN_REJECTED, MEMBER_REMOVED, SOCIAL_PLACES_EXTRACTED, AI_TRIP_CREATED, ADMIN_MESSAGE,
                 MARKETPLACE_BOOKING_REQUEST, MARKETPLACE_BOOKING_CONFIRMED, MARKETPLACE_BOOKING_DECLINED,
                 MARKETPLACE_BOOKING_EXPIRED, MARKETPLACE_BOOKING_CANCELLED_BY_GUEST,
                 MARKETPLACE_BOOKING_UPDATED, MARKETPLACE_CHANGE_REQUESTED, MARKETPLACE_CHANGE_ANSWERED,
                 MARKETPLACE_REVIEW_INVITE, PARTNER_VERIFICATION_DECIDED, PARTNER_VERIFICATION_SUBMITTED,
                 PARTNER_STATEMENT_READY, MAP_LIMIT_REACHED, MAP_SPAM_ALERT, MAP_BUDGET_WARNING,
                 MAP_BUDGET_REACHED, PLACE_EDIT_APPROVED, PLACE_EDIT_REJECTED, MODERATION_CONTENT_HIDDEN,
                 MODERATION_APPEAL_ACCEPTED, MODERATION_APPEAL_REJECTED -> Optional.empty();
        };
    }
}
