-- A todo item may carry one reminder (an instant). TodoReminderJob pushes it to the item's
-- assignees, or to the whole trip when nobody is assigned, while the item is not done.
ALTER TABLE trip_note_todo_items ADD COLUMN IF NOT EXISTS remind_at TIMESTAMPTZ NULL;

CREATE INDEX IF NOT EXISTS idx_trip_note_todo_items_remind_at
    ON trip_note_todo_items (remind_at)
    WHERE remind_at IS NOT NULL AND is_done = FALSE AND is_deleted = FALSE;
