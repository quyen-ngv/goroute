package com.ds.goroute.type;

public enum NotificationType {
    // Trip events
    TRIP_UPDATED,
    TRIP_DELETED,
    
    // Activity events
    ACTIVITY_ADDED,
    ACTIVITY_UPDATED,
    ACTIVITY_DELETED,
    
    // Member events
    TRIP_INVITE,
    TRIP_INVITE_DECLINED,
    TRIP_INVITE_CANCELLED,
    MEMBER_ADDED,
    MEMBER_INVITED,
    MEMBER_JOIN_REQUESTED,
    MEMBER_ACCESS_GRANTED,
    MEMBER_JOIN_REJECTED,
    MEMBER_JOINED,
    MEMBER_ACCEPTED,
    MEMBER_REMOVED,
    MEMBER_LEFT,
    MEMBER_ROLE_UPDATED,
    GUEST_UPDATED,
    GUEST_LINKED,
    
    // Expense events
    EXPENSE_ADDED,
    EXPENSE_UPDATED,
    EXPENSE_DELETED,
    
    // Payment events
    PAYMENT_MARKED,
    PAYMENT_ALL_MARKED,
    PAYMENT_TRIP_MARKED,
    PAYMENT_REMINDER,
    // Ledger (epic 05). Data: actorName, payerName, payeeName, amount, currency, settlementId, deepLink.
    // A payment was recorded between two people; sent to the side that did not record it.
    SETTLEMENT_ADDED,
    
    // Check-in events
    CHECKIN,
    CHECKIN_UPDATED,
    
    // Note events
    NOTE_ADDED,
    NOTE_UPDATED,
    NOTE_DELETED,
    // Todo list in a trip note (epic 04 §2.4). Data: actorName, tripName, todoText, deepLink.
    // Sent to the people newly assigned to an item, never to the actor.
    TODO_ASSIGNED,

    // Trip memory events
    MEMORY_ADDED,
    MEMORY_DELETED,

    // Travel book events
    TRIP_BOOK_UPDATED,
    
    // Comment events
    COMMENT_ADDED,
    COMMENT_DELETED,

    // Social interactions on public posts. These are aggregated per recipient and
    // target to prevent a busy post from producing a push for every single action.
    SOCIAL_LIKE,
    SOCIAL_COMMENT,

    // Someone the recipient follows posted (epic 12). Sent by FollowerFanoutService to every
    // follower, one row per follower per post (notifications.dedupe_key). Data: postType, postId,
    // authorId, actorName, placeName / tripTitle, postCount, imageUrl, deepLink.
    FOLLOWING_CHECKIN,
    FOLLOWING_TRIP_SHARED,
    // A followed author published a blog post for the first time (epic 20). Data as above, with
    // postTitle instead of placeName and deepLink /posts/{postId}. Not offered by the moments
    // popup, whose cards only know check-ins and trips.
    FOLLOWING_POST,
    // The author of a check-in tagged the recipient as having been there with them ("Đi cùng",
    // V315). One row per tag; never sent again for the same check-in. Data: checkinId, actorName,
    // placeName, deepLink /checkins/{id}, plus title/body for apps that do not know the type.
    CHECKIN_COMPANION_TAGGED,

    // Other
    ROUTE_OPTIMIZED,
    TRIP_REMINDER,
    /** A todo item's own reminder (V310), to its assignees or the whole trip. */
    TODO_REMINDER,
    TRIP_CLONED,

    // Scheduled itinerary notifications
    TRIP_STARTS_IN_ONE_WEEK,
    TRIP_STARTS_IN_THREE_DAYS,
    TRIP_STARTS_IN_TWO_DAYS,
    TRIP_STARTS_IN_ONE_DAY,
    TRIP_STARTS_IN_TWO_HOURS,
    TRIP_STARTED,
    ITINERARY_ITEM_PREPARATION,
    ITINERARY_ITEM_UPCOMING,
    /** No longer scheduled (one TRIP_DAY_ENDED per day replaced it); kept so stored rows still parse. */
    ITINERARY_ITEM_COMPLETED,
    /** Morning of a trip day: how many stops it has and which come first. */
    TRIP_DAY_PLAN,
    TRIP_DAY_ENDED,
    /** Evening before a trip day whose forecast has an advisory or likely rain. */
    TRIP_DAY_WEATHER_ALERT,
    TRIP_ENDED,
    TRIP_SUMMARY,

    // Social place extraction
    SOCIAL_PLACES_EXTRACTED,
    AI_TRIP_CREATED,
    
    // Admin notifications
    ADMIN_ANNOUNCEMENT,
    ADMIN_MESSAGE,
    MARKETPLACE_BOOKING_REQUEST,
    MARKETPLACE_BOOKING_CONFIRMED,
    MARKETPLACE_BOOKING_DECLINED,
    // Sent to the guest when the partner did not answer within the hold window (job).
    MARKETPLACE_BOOKING_EXPIRED,
    // Sent to the partner team when the guest withdraws a request or cancels a confirmed booking.
    MARKETPLACE_BOOKING_CANCELLED_BY_GUEST,
    // Sent to the guest for the remaining lifecycle steps: checked in, completed, no-show, platform cancel.
    MARKETPLACE_BOOKING_UPDATED,
    // Guest asked to change dates/guests/slot; sent to the partner team.
    MARKETPLACE_CHANGE_REQUESTED,
    // Partner accepted or declined the change; sent to the guest.
    MARKETPLACE_CHANGE_ANSWERED,
    // Stay / visit completed; invite the guest to review.
    MARKETPLACE_REVIEW_INVITE,
    /**
     * A new message in a marketplace conversation. Coalesced per conversation while the
     * previous one is still unread, so a lively exchange is not one notification per line.
     */
    MARKETPLACE_MESSAGE,
    CHAT_MENTION,
    // Partner organization verification decided by an operator; sent to the owner.
    PARTNER_VERIFICATION_DECIDED,
    // A partner submitted verification documents; sent to operators (optional).
    PARTNER_VERIFICATION_SUBMITTED,
    // Monthly commission statement issued; sent to the owner and finance members.
    PARTNER_STATEMENT_READY,
    // Meetups (epic 18). Data: meetupId, meetupTitle, hostName, userName, reason, deepLink "/meetups/<id>".
    // An admin approved the host's meetup; sent to the host.
    MEETUP_APPROVED,
    // An admin rejected the host's meetup (reason label + note); sent to the host.
    MEETUP_REJECTED,
    // An admin removed an approved meetup; sent to the host (participants get MEETUP_CANCELLED).
    MEETUP_REMOVED,
    // Someone asked to join an APPROVAL meetup; sent to the host.
    MEETUP_JOIN_REQUESTED,
    // Someone joined an OPEN meetup; sent to the host.
    MEETUP_PARTICIPANT_JOINED,
    // The host accepted a join request; sent to the requester.
    MEETUP_REQUEST_ACCEPTED,
    // The host declined a join request; sent to the requester.
    MEETUP_REQUEST_DECLINED,
    // The host cancelled, or an admin removed, a meetup; sent to joined, requesting and invited people.
    MEETUP_CANCELLED,
    // The host invited someone they follow or who follows them; sent to the invitee.
    MEETUP_INVITED,
    // Saved local events (epic 17, V285); sent by LocalEventReminderService to people who saved
    // the event (going saves it). Data: eventId, eventTitle, startTime, startDate, endDate,
    // deepLink "/events/<id>".
    // A one-day event starts tomorrow.
    LOCAL_EVENT_TOMORROW,
    // A one-day event starts within two hours.
    LOCAL_EVENT_STARTING_SOON,
    // A long-running event (an exhibition, a fair) opens today.
    LOCAL_EVENT_OPENING_TODAY,
    // A long-running event closes within three days and the person has not checked in at it.
    LOCAL_EVENT_ENDING_SOON,
    // The event's status changed to CANCELLED / POSTPONED / RESCHEDULED.
    LOCAL_EVENT_CANCELLED,
    LOCAL_EVENT_POSTPONED,
    LOCAL_EVENT_RESCHEDULED,
    // Map usage (epic 06). Data: operation, resetAt (ISO instant), resetTime (shown, GMT+7).
    // The user used up today's map calls of one kind; sent to that user once a day per kind.
    MAP_LIMIT_REACHED,
    // A user keeps calling after being refused; sent to operators. Data: spamUserId, userName,
    // operation, rejectedCount.
    MAP_SPAM_ALERT,
    // The month's paid Mapbox calls crossed MAP_BUDGET/WARN_PERCENT; sent to operators. Data: api, usedPercent.
    MAP_BUDGET_WARNING,
    // A Mapbox API hit its cap and the server answers from caches; sent to operators. Data: api, resetAt, resetTime.
    MAP_BUDGET_REACHED,
    // Place edit suggestions (epic 09). Data: placeId, placeName, suggestionId, rejectReason,
    // deepLink "/place/<placeId>". An operator applied at least one change; sent to the submitter.
    PLACE_EDIT_APPROVED,
    // An operator applied nothing of the suggestion; sent to the submitter.
    PLACE_EDIT_REJECTED,
    // Moderation (epic 10, S03.6). Data: takedownId, contentType, contentId, reasonCode, title, body
    // (title/body pre-rendered in the recipient's language for app versions that do not know the
    // type). Deliberately no deepLink: an older app would follow it from a push to a route it does
    // not have; the app builds /moderation/takedowns/<takedownId> itself.
    // Moderation hid, removed or rejected the recipient's content.
    MODERATION_CONTENT_HIDDEN,
    // An operator restored the content after the author's appeal. Data as above plus decisionNote.
    MODERATION_APPEAL_ACCEPTED,
    // An operator kept the content hidden after the appeal (decisionNote is the final word).
    MODERATION_APPEAL_REJECTED
}
