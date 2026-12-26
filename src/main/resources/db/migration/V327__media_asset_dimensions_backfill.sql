-- Lets the server fill media_assets.width/height (V311) for rows the app never measured: review
-- photos, trip memories, check-ins written before V311 or copied from reviews, and uploads from
-- older app versions. MediaDimensionJob reads each file's header from storage, newest first.
--
-- dimensions_checked_at marks a row the job has looked at, so a file it cannot measure (a format
-- it does not read, an object that is gone, a url outside our storage) is not read again forever.
SET LOCAL lock_timeout = '10s';
ALTER TABLE media_assets ADD COLUMN IF NOT EXISTS dimensions_checked_at TIMESTAMP;

-- The job's queue. Rows leave it once measured or checked, so it stays small after the backlog.
CREATE INDEX IF NOT EXISTS idx_media_assets_dimensions_pending
    ON media_assets (created_at DESC)
    WHERE width IS NULL AND dimensions_checked_at IS NULL AND deleted_at IS NULL;
