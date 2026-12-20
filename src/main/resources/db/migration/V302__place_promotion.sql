-- A promoted place leads GET /v1/api/places/trending for its area until promoted_until (E06-S03.3).
-- Set and cleared only by the console (PUT/DELETE /v1/api/admin/places/{placeId}/promotion).
ALTER TABLE places
    ADD COLUMN IF NOT EXISTS promoted_until     TIMESTAMP,
    ADD COLUMN IF NOT EXISTS promotion_priority INT NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_places_promoted_until ON places (promoted_until) WHERE promoted_until IS NOT NULL;
