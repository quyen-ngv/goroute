-- E10-S03.6: the author always learns what was hidden and why, and can appeal once.
--
-- content_takedowns is the one record behind every hide / remove (queue REMOVED, console hide of
-- a check-in, trip or post, automatic image hide), so the reason and what the author sees live
-- there; an appeal points at a takedown row.

ALTER TABLE content_takedowns
    -- TakedownReason: SPAM, OFFENSIVE, MISLEADING, COPYRIGHT, PERSONAL_DATA, HATE_HARASSMENT, OTHER.
    ADD COLUMN IF NOT EXISTS reason_code VARCHAR(30),
    -- The operator's free-text note shown to the author. NULL for an automatic takedown.
    ADD COLUMN IF NOT EXISTS author_note TEXT,
    -- What the author is shown on the "Nội dung của bạn đã bị ẩn" screen: {title, text, imageUrl}.
    -- Written at takedown time, because removed content may no longer be readable later.
    ADD COLUMN IF NOT EXISTS content_snapshot JSONB,
    -- The content row itself was deleted (console "remove" of a check-in): it cannot be restored,
    -- so it cannot be appealed either.
    ADD COLUMN IF NOT EXISTS is_content_deleted BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE content_takedowns
SET reason_code = CASE category
        WHEN 'SPAM' THEN 'SPAM'
        WHEN 'SCAM' THEN 'SPAM'
        WHEN 'SEXUAL' THEN 'OFFENSIVE'
        WHEN 'VIOLENCE' THEN 'OFFENSIVE'
        WHEN 'DRUGS_WEAPONS' THEN 'OFFENSIVE'
        WHEN 'POLITICAL' THEN 'OFFENSIVE'
        WHEN 'HATE_SPEECH' THEN 'HATE_HARASSMENT'
        WHEN 'HATE_SYMBOL' THEN 'HATE_HARASSMENT'
        WHEN 'HARASSMENT' THEN 'HATE_HARASSMENT'
        WHEN 'PERSONAL_DATA' THEN 'PERSONAL_DATA'
        WHEN 'COPYRIGHT' THEN 'COPYRIGHT'
        ELSE 'OTHER'
    END
WHERE reason_code IS NULL;

-- Console takedowns so far kept the note they showed the author in "reason".
UPDATE content_takedowns
SET author_note = reason
WHERE author_note IS NULL AND removed_by IS NOT NULL;

ALTER TABLE content_takedowns
    ADD CONSTRAINT chk_content_takedown_reason_code CHECK (reason_code IS NULL OR reason_code IN
        ('SPAM', 'OFFENSIVE', 'MISLEADING', 'COPYRIGHT', 'PERSONAL_DATA', 'HATE_HARASSMENT', 'OTHER'));

CREATE TABLE IF NOT EXISTS moderation_appeals (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    takedown_id   UUID NOT NULL,
    content_type  VARCHAR(40) NOT NULL,
    content_id    UUID NOT NULL,
    user_id       UUID NOT NULL,
    message       TEXT NOT NULL,
    -- ModerationAppealStatus.
    status        VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    -- The operator's final note, shown to the author with the outcome.
    decision_note TEXT,
    reviewed_by   UUID,
    reviewed_at   TIMESTAMP,
    created_at    TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMP NOT NULL DEFAULT NOW(),
    -- One appeal per item: the takedown row is unique per (content_type, content_id).
    CONSTRAINT uq_moderation_appeal_takedown UNIQUE (takedown_id),
    CONSTRAINT chk_moderation_appeal_status CHECK (status IN ('PENDING', 'RESTORED', 'UPHELD'))
);

-- The console queue "Khiếu nại" (PENDING oldest first).
CREATE INDEX IF NOT EXISTS idx_moderation_appeals_status_created ON moderation_appeals (status, created_at);

-- Business config (BusinessConfigKey MODERATION_APPEALS_ENABLED). Ships off; beta users always pass.
-- Showing the reason is not behind the flag: only sending an appeal is.
INSERT INTO config (label, key, value, description, is_active)
VALUES ('MODERATION', 'APPEALS_ENABLED', 'false',
        'Cho tac gia gui khieu nai mot lan khi noi dung bi an (user beta luon duoc). true/false', TRUE)
ON CONFLICT (label, key) DO NOTHING;

-- Console permissions for the "Khiếu nại" queue. SUPER_ADMIN has no automatic grant.
INSERT INTO admin_permissions(id, resource, action)
SELECT md5(resource || ':' || action)::uuid, resource, action
FROM (VALUES ('moderation-appeals', 'get'), ('moderation-appeals', 'update')) AS p(resource, action)
ON CONFLICT (resource, action) DO NOTHING;

INSERT INTO admin_role_permissions(role_id, permission_id)
SELECT r.id, p.id
FROM admin_roles r
JOIN admin_permissions p ON p.resource = 'moderation-appeals' AND p.action IN ('get', 'update')
WHERE r.code IN ('SUPER_ADMIN', 'MODERATOR')
ON CONFLICT DO NOTHING;
