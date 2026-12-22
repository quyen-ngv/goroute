-- Pixel size of a photo, or of a video's frame, as the reader sees it (EXIF orientation applied).
--
-- The app measures it on the phone before sending, so a card can reserve the photo's final shape
-- before the photo loads and the feed does not jump when it arrives. Written for check-in photos and
-- post media today; NULL for every other row and for rows written before this, which the app sizes
-- from its own cache of measured photos. Display only: nothing checks it against the file.
SET LOCAL lock_timeout = '10s';
ALTER TABLE media_assets ADD COLUMN IF NOT EXISTS width INTEGER;
ALTER TABLE media_assets ADD COLUMN IF NOT EXISTS height INTEGER;

ALTER TABLE media_assets DROP CONSTRAINT IF EXISTS media_assets_dimensions_check;
ALTER TABLE media_assets ADD CONSTRAINT media_assets_dimensions_check
    CHECK ((width IS NULL OR width > 0) AND (height IS NULL OR height > 0)) NOT VALID;
