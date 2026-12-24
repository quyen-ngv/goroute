-- Kinds of push a person turned off (epic 04, S06.6). A row means muted; no row means the push is
-- sent, so existing users keep everything. group_code is a NotificationGroup name.
-- Read by user, or by group for a list of users (follower fan-out); both start from user_id.
CREATE TABLE IF NOT EXISTS notification_push_mutes (
    user_id    UUID        NOT NULL,
    group_code VARCHAR(20) NOT NULL,
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, group_code)
);
