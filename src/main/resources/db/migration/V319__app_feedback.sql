-- In-app feedback and star rating (epic 01, story S06). One table for a rating, a bug report, an
-- idea or anything else a signed-in user sends from Settings or from the smart prompt. Private:
-- only operators read it in the console ("Góp ý người dùng"). No foreign keys, as in the rest
-- of the schema.

CREATE TABLE IF NOT EXISTS app_feedback (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL,
    type            VARCHAR(10) NOT NULL,
    -- 1..5 for a RATING; NULL when the person went straight to "Báo lỗi" / "Đề xuất tính năng".
    rating          SMALLINT,
    -- JSON array of AppFeedbackTag names ("CRASH", "PENGOO", ...).
    tags            JSONB NOT NULL DEFAULT '[]'::jsonb,
    message         VARCHAR(2000),
    -- JSON array of storage URLs, at most 3 (AppFeedbackService.MAX_SCREENSHOTS).
    screenshots     JSONB NOT NULL DEFAULT '[]'::jsonb,
    -- What the app attached: appVersion, buildNumber, platform, osVersion, deviceModel, locale, screen.
    context         JSONB NOT NULL DEFAULT '{}'::jsonb,
    -- The person allowed the team to write back (email / notification).
    contact_allowed BOOLEAN NOT NULL DEFAULT FALSE,
    -- Where it was sent from: SETTINGS (the Settings row) or PROMPT (the smart prompt).
    source          VARCHAR(10) NOT NULL DEFAULT 'SETTINGS',
    status          VARCHAR(10) NOT NULL DEFAULT 'NEW',
    admin_note      VARCHAR(1000),
    handled_by      UUID,
    handled_at      TIMESTAMP,
    created_at      TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_app_feedback_type CHECK (type IN ('RATING', 'BUG', 'IDEA', 'OTHER')),
    CONSTRAINT chk_app_feedback_status CHECK (status IN ('NEW', 'READ', 'DONE')),
    CONSTRAINT chk_app_feedback_source CHECK (source IN ('SETTINGS', 'PROMPT')),
    CONSTRAINT chk_app_feedback_rating CHECK (rating IS NULL OR rating BETWEEN 1 AND 5),
    CONSTRAINT chk_app_feedback_rating_type CHECK (type <> 'RATING' OR rating IS NOT NULL)
);

-- The console list (newest first, optionally one status) and the 30-day summary.
CREATE INDEX IF NOT EXISTS idx_app_feedback_created ON app_feedback (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_app_feedback_status_created ON app_feedback (status, created_at DESC);
-- The rolling 24-hour send count and the person's last rating (prompt cooldown).
CREATE INDEX IF NOT EXISTS idx_app_feedback_user_created ON app_feedback (user_id, created_at DESC);

-- Business config (BusinessConfigKey APP_FEEDBACK_*). Both flags ship off; beta users always pass.
INSERT INTO config (label, key, value, description, is_active)
VALUES
    ('APP_FEEDBACK', 'ENABLED', 'false',
     'Bat form gop y trong app cho moi nguoi dung (tat: dong Gop y mo link ngoai nhu cu); beta user luon duoc. true/false', TRUE),
    ('APP_FEEDBACK', 'PROMPT_ENABLED', 'false',
     'Tu hoi "Ban thay OnDetour the nao?" sau mot khoanh khac vui; beta user luon duoc. true/false', TRUE),
    ('APP_FEEDBACK', 'PROMPT_MIN_INSTALL_DAYS', '3',
     'Khong tu hoi trong bao nhieu ngay dau sau khi cai app (0..365)', TRUE),
    ('APP_FEEDBACK', 'PROMPT_COOLDOWN_DAYS', '120',
     'Sau mot lan hoi (tra loi hoac bo qua) hay mot lan cham sao, bao nhieu ngay moi hoi lai (1..3650)', TRUE),
    ('APP_FEEDBACK', 'PROMPT_MAX_DISMISSALS', '2',
     'Bo qua loi hoi bao nhieu lan thi khong bao gio hoi nua (1..10)', TRUE),
    ('APP_FEEDBACK', 'PROMPT_CHECKIN_MILESTONE', '5',
     'Hoi sau check-in thu may cua nguoi dung (1..1000)', TRUE),
    ('APP_FEEDBACK', 'MAX_PER_DAY', '10',
     'So gop y toi da mot nguoi gui trong 24 gio (1..100)', TRUE)
ON CONFLICT (label, key) DO NOTHING;

-- Console permissions. SUPER_ADMIN has no automatic grant, so it is granted explicitly.
INSERT INTO admin_permissions(id, resource, action)
SELECT md5(resource || ':' || action)::uuid, resource, action
FROM (VALUES ('app-feedback', 'get'), ('app-feedback', 'update')) AS p(resource, action)
ON CONFLICT (resource, action) DO NOTHING;

INSERT INTO admin_role_permissions(role_id, permission_id)
SELECT r.id, p.id
FROM admin_roles r
JOIN admin_permissions p ON p.resource = 'app-feedback' AND p.action IN ('get', 'update')
WHERE r.code IN ('SUPER_ADMIN', 'MODERATOR', 'OPERATIONS')
ON CONFLICT DO NOTHING;
