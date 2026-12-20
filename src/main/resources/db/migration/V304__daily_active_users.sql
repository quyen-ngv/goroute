-- Users who opened the app on each day (Vietnam time), snapshotted by DailyActiveUsersJob at
-- 23:50. users.last_login_at only holds the latest open, so past days cannot be recounted later.
CREATE TABLE IF NOT EXISTS daily_active_users (
    stat_date   DATE PRIMARY KEY,
    user_count  INTEGER NOT NULL,
    computed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
