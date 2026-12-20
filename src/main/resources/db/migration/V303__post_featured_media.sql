-- Up to three of a post's own photos shown on the Feed card instead of the cover (E20).
-- Comma-separated post_media ids in the author's order; empty = the card shows the cover.
ALTER TABLE posts ADD COLUMN IF NOT EXISTS featured_media_ids TEXT NOT NULL DEFAULT '';
