-- Check-in travel companions ("Đi cùng", epic 08, story S04.8): the people the author tags as having
-- been there with them. One row per (check-in, tagged person). The tagged person is told once
-- (CHECKIN_COMPANION_TAGGED), sees the check-in under "Được gắn thẻ" on their profile and may take
-- themselves off it (the row is deleted). The author's edit replaces the whole set; an app that sends
-- no list leaves it alone. No foreign keys, as in the rest of the schema.
--
-- The cover photo needs no column: the cover is the check-in's first photo (media_assets.position 0),
-- which every released app already shows. "Đặt làm ảnh bìa" moves that photo to the front.

CREATE TABLE IF NOT EXISTS user_checkin_companions (
    checkin_id UUID      NOT NULL,
    user_id    UUID      NOT NULL,
    -- The author who tagged them (user_checkins.user_id at the time), kept for support.
    tagged_by  UUID      NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    PRIMARY KEY (checkin_id, user_id),
    CONSTRAINT chk_ucc_not_self CHECK (user_id <> tagged_by)
);

-- "Được gắn thẻ" on a profile: one person's tags, newest first.
CREATE INDEX IF NOT EXISTS idx_ucc_user_created ON user_checkin_companions (user_id, created_at DESC);

INSERT INTO config (label, key, value, description, is_active)
VALUES ('CHECKIN', 'COMPANIONS_ENABLED', 'false',
        'Cho phep gan the nguoi di cung tren check-in (user beta luon duoc). true/false', TRUE)
ON CONFLICT (label, key) DO NOTHING;
