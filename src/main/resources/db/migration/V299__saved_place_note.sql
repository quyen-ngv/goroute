-- A note the user keeps on a place of their saved list (epic 06): why they saved it, what to
-- order, who told them. One per user and place, like visited_at, so it also works for a place
-- found in one of the user's videos, which has no saved_places row.
ALTER TABLE saved_place_marks
    ADD COLUMN IF NOT EXISTS note VARCHAR(500);
