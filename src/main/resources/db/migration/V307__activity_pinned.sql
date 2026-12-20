-- "Giữ cố định" (E19-S03.7): an editor pins an activity so the Pengoo optimiser never moves it or changes its time.
-- Only the optimiser reads it; manual edits and drag-and-drop still move a pinned activity.
ALTER TABLE activities
    ADD COLUMN IF NOT EXISTS is_pinned BOOLEAN NOT NULL DEFAULT FALSE;
