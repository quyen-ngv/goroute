-- A trip member ticks an activity off while on the trip (E02, PATCH /v1/api/trips/{tripId}/activities/{activityId}/done).
-- Null = not done. Cleared by unticking; a copied (cloned) trip starts with none done.
ALTER TABLE activities
    ADD COLUMN IF NOT EXISTS done_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS done_by UUID;
