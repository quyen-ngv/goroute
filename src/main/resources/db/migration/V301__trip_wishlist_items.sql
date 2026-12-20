-- Trip wish list and backup options (epic 02, story S08).
--
-- A place the trip's members want to visit but have not put on a day yet. It is shared by the
-- whole trip: any accepted member adds to it. An item with backup_for_activity_id set is a
-- backup option of that activity instead (shown under it, promoted to take its place); when that
-- activity no longer exists the item reads as a plain wish again. Scheduling an item creates an
-- activity and removes the item. Kept apart from `activities` on purpose: an activity must sit
-- on a day, and released apps show every activity row as a stop.
-- No foreign keys, as in the rest of the schema.

CREATE TABLE IF NOT EXISTS trip_wishlist_items (
    id                     UUID PRIMARY KEY,
    trip_id                UUID NOT NULL,
    backup_for_activity_id UUID,
    place_id               VARCHAR(255),
    place_ref_id           UUID,
    mapbox_id              VARCHAR(255),
    name                   VARCHAR(255) NOT NULL,
    address                VARCHAR(500),
    lat                    NUMERIC(10, 7),
    lng                    NUMERIC(10, 7),
    category               VARCHAR(50),
    photo_url              TEXT,
    note                   VARCHAR(500),
    added_by               UUID NOT NULL,
    created_at             TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMP NOT NULL DEFAULT NOW(),
    is_deleted             BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_trip_wishlist_items_trip
    ON trip_wishlist_items (trip_id, created_at) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_trip_wishlist_items_backup
    ON trip_wishlist_items (backup_for_activity_id) WHERE is_deleted = FALSE AND backup_for_activity_id IS NOT NULL;
