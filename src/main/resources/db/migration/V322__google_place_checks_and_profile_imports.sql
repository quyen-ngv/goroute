-- Two console tools that read Google Maps (epic 09): comparing catalogue places with what Google
-- shows now, and turning the reviews of a Google Maps profile into check-ins of one account.
-- No foreign keys, as in the rest of the schema.

-- The latest comparison of one place. What differs is worked out again on every read; the stored
-- field names only serve the list filter.
CREATE TABLE IF NOT EXISTS google_place_checks (
    place_id       UUID PRIMARY KEY,
    -- CHANGED, SAME, NOT_FOUND (Google no longer answers for the id) or IGNORED (kept as is by an operator).
    status         VARCHAR(12) NOT NULL,
    -- Google's record as the scraper returned it; NULL for NOT_FOUND.
    google         JSONB,
    -- PlaceEditField names that differed.
    changed_fields VARCHAR(20)[] NOT NULL DEFAULT '{}',
    checked_at     TIMESTAMP NOT NULL DEFAULT NOW(),
    applied_at     TIMESTAMP,
    applied_by     UUID,
    CONSTRAINT chk_google_place_checks_status CHECK (status IN ('CHANGED', 'SAME', 'NOT_FOUND', 'IGNORED'))
);
CREATE INDEX IF NOT EXISTS idx_google_place_checks_status ON google_place_checks (status, checked_at DESC);

-- One Google Maps profile per account.
CREATE TABLE IF NOT EXISTS google_profile_imports (
    id                   UUID PRIMARY KEY,
    user_id              UUID NOT NULL UNIQUE,
    profile_url          VARCHAR(500),
    contributor_id       VARCHAR(30),
    profile_name         VARCHAR(200),
    profile_review_count INTEGER,
    -- READING while the scraper opens the profile, then READY; READ_FAILED keeps its reason in error.
    status               VARCHAR(12) NOT NULL,
    error                VARCHAR(500),
    -- Set when the account is a real person's: the operator confirmed they agreed.
    owner_consent        BOOLEAN NOT NULL DEFAULT FALSE,
    created_by           UUID NOT NULL,
    created_at           TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_google_profile_imports_status CHECK (status IN ('READING', 'READY', 'READ_FAILED'))
);

CREATE TABLE IF NOT EXISTS google_profile_import_items (
    id                 UUID PRIMARY KEY,
    import_id          UUID NOT NULL,
    google_review_id   VARCHAR(200) NOT NULL,
    google_place_id    VARCHAR(255),
    google_data_id     VARCHAR(100),
    google_maps_url    VARCHAR(1000),
    place_name         VARCHAR(300) NOT NULL,
    address            VARCHAR(500),
    latitude           NUMERIC(10, 7),
    longitude          NUMERIC(10, 7),
    -- FOOD, ATTRACTION, STAY or UNKNOWN, from Google's categories.
    kind               VARCHAR(12) NOT NULL,
    categories         JSONB NOT NULL DEFAULT '[]'::jsonb,
    place_review_count INTEGER,
    rating             SMALLINT,
    caption            TEXT,
    photos             JSONB NOT NULL DEFAULT '[]'::jsonb,
    visited_at         TIMESTAMP,
    -- Why the rules left it out (NO_PHOTO, FEW_PLACE_REVIEWS, BLACKLISTED_CATEGORY:..., ...); NULL when they did not.
    skip_reason        VARCHAR(100),
    status             VARCHAR(10) NOT NULL DEFAULT 'NEW',
    error              VARCHAR(500),
    place_id           UUID,
    checkin_id         UUID,
    created_at         TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_google_profile_import_items_review UNIQUE (import_id, google_review_id),
    CONSTRAINT chk_google_profile_import_items_kind CHECK (kind IN ('FOOD', 'ATTRACTION', 'STAY', 'UNKNOWN')),
    CONSTRAINT chk_google_profile_import_items_status CHECK (status IN ('NEW', 'QUEUED', 'DONE', 'FAILED'))
);
CREATE INDEX IF NOT EXISTS idx_google_profile_import_items_list
    ON google_profile_import_items (import_id, status, visited_at DESC);

-- Console permissions. SUPER_ADMIN has no automatic grant, so it is granted explicitly.
INSERT INTO admin_permissions(id, resource, action)
SELECT md5(resource || ':' || action)::uuid, resource, action
FROM (VALUES ('google-place-checks', 'get'), ('google-place-checks', 'update'),
             ('google-profile-imports', 'get'), ('google-profile-imports', 'create'),
             ('google-profile-imports', 'delete')) AS p(resource, action)
ON CONFLICT (resource, action) DO NOTHING;

INSERT INTO admin_role_permissions(role_id, permission_id)
SELECT r.id, p.id
FROM admin_roles r
JOIN admin_permissions p ON p.resource IN ('google-place-checks', 'google-profile-imports')
WHERE r.code IN ('SUPER_ADMIN', 'MODERATOR', 'OPERATIONS')
ON CONFLICT DO NOTHING;
