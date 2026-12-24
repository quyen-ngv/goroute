package com.ds.goroute.type;

/** What an {@code app_feedback} row is (V319, epic 01 S06). */
public enum AppFeedbackType {
    /** A 1..5 star answer to "Bạn thấy OnDetour thế nào?", with optional tags and words. */
    RATING,
    /** "Báo lỗi": a problem report, sent without rating the app. */
    BUG,
    /** "Đề xuất tính năng": an idea, sent without rating the app. */
    IDEA,
    OTHER
}
