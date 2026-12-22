-- Profile story highlights the owner renamed or gave another cover, keyed by the
-- highlight key the app derives (region:<location_images id> / province:<code>):
-- {"region:12": {"name": "Đà Lạt mộng mơ", "coverUrl": "https://…"}}. A highlight
-- with no entry keeps the name and cover the app works out from the check-ins.
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS story_highlights JSONB NOT NULL DEFAULT '{}'::jsonb;
