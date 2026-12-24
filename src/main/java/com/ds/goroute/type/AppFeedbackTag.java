package com.ds.goroute.type;

/**
 * The chips of the feedback sheet. The first group answers "Bạn thích điều gì nhất?" (4-5 stars),
 * the second "Điều gì làm bạn chưa hài lòng?" (1-3 stars, bug reports); OTHER belongs to both.
 * The server does not tie a tag to a rating: the app decides which group it offers.
 */
public enum AppFeedbackTag {
    // What people like.
    PLANNING,
    MAP_PLACES,
    CHECKIN_FEED,
    GROUP_EXPENSES,
    PENGOO,
    // What is wrong.
    CRASH,
    SLOW_BATTERY,
    HARD_TO_USE,
    MISSING_FEATURE,
    WRONG_PLACE_INFO,
    MAP_DIRECTIONS,
    EXPENSES_LEDGER,
    LOGIN_ACCOUNT,
    OTHER
}
