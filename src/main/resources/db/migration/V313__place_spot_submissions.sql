-- Place spots (epic 09, story S06): places Google Maps does not have -- an alley, a road stretch,
-- an area, a viewpoint -- pinned by a signed-in user. Nothing reaches `places` until an operator
-- approves the spot in the console: approval creates a places row (place_id "goroute:spot:{id}"),
-- merge attaches the spot to an existing place. No foreign keys, as in the rest of the schema.

CREATE TABLE IF NOT EXISTS place_spot_submissions (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id          UUID NOT NULL,
    name             VARCHAR(120) NOT NULL,
    kind             VARCHAR(20) NOT NULL,
    status           VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    latitude         DOUBLE PRECISION NOT NULL,
    longitude        DOUBLE PRECISION NOT NULL,
    -- AREA only (50..5000 m); NULL for every other kind.
    radius_meters    INT,
    description      VARCHAR(1000),
    -- The submitter's own score and words; become their user_reviews row on approval / merge.
    overall_rating   SMALLINT,
    review_text      VARCHAR(2000),
    -- JSON array of storage URLs (same rule as place_edit_suggestions.evidence_photos).
    photos           JSONB NOT NULL DEFAULT '[]'::jsonb,
    -- The submitter's own check-in the spot came from, if any.
    checkin_id       UUID,
    -- Ward and province the pin fell in when it was sent (GeoService.resolveWard); a snapshot.
    ward_code        VARCHAR(10),
    ward_name        VARCHAR(160),
    province_code    VARCHAR(10),
    province_name    VARCHAR(120),
    address_label    VARCHAR(300),
    -- The catalogue place (places.id) created on APPROVED or attached on MERGED.
    place_id         UUID,
    rejection_reason VARCHAR(500),
    decided_by       UUID,
    decided_at       TIMESTAMP,
    created_at       TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_pss_kind CHECK (kind IN ('ALLEY', 'STREET', 'AREA', 'VIEWPOINT', 'OTHER')),
    CONSTRAINT chk_pss_status CHECK (status IN ('PENDING', 'APPROVED', 'MERGED', 'REJECTED', 'CANCELLED')),
    CONSTRAINT chk_pss_rating CHECK (overall_rating IS NULL OR overall_rating BETWEEN 1 AND 5),
    CONSTRAINT chk_pss_radius CHECK (radius_meters IS NULL OR radius_meters BETWEEN 50 AND 5000)
);

-- "Đóng góp của tôi" and the rolling 24-hour submission count.
CREATE INDEX IF NOT EXISTS idx_pss_user_created ON place_spot_submissions (user_id, created_at DESC);
-- The console queue (PENDING oldest first).
CREATE INDEX IF NOT EXISTS idx_pss_status_created ON place_spot_submissions (status, created_at);
-- Pending spots within 100-200 m of a pin. Spelled exactly like the queries
-- (goroute_point(latitude, longitude), V214) so the GiST index serves ST_DWithin.
CREATE INDEX IF NOT EXISTS idx_pss_pending_point ON place_spot_submissions
    USING GIST (goroute_point(latitude, longitude)) WHERE status = 'PENDING';

-- Business config (BusinessConfigKey PLACE_SPOT_MAX_SUBMISSIONS_PER_DAY).
INSERT INTO config (label, key, value, description, is_active)
VALUES ('PLACE_SPOT', 'MAX_SUBMISSIONS_PER_DAY', '200',
        'So diem (khong co tren Google Maps) toi da mot nguoi gui trong 24 gio, ke ca diem da huy (1..10000)', TRUE)
ON CONFLICT (label, key) DO NOTHING;

-- Console permissions. SUPER_ADMIN has no automatic grant, so it is granted explicitly.
INSERT INTO admin_permissions(id, resource, action)
SELECT md5(resource || ':' || action)::uuid, resource, action
FROM (VALUES ('place-spots', 'get'), ('place-spots', 'update')) AS p(resource, action)
ON CONFLICT (resource, action) DO NOTHING;

INSERT INTO admin_role_permissions(role_id, permission_id)
SELECT r.id, p.id
FROM admin_roles r
JOIN admin_permissions p ON p.resource = 'place-spots' AND p.action IN ('get', 'update')
WHERE r.code IN ('SUPER_ADMIN', 'MODERATOR', 'OPERATIONS')
ON CONFLICT DO NOTHING;
