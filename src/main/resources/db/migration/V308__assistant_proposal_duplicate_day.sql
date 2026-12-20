-- Pengoo can copy a day's plan into a new day right after it (DUPLICATE_DAY), the same change the
-- itinerary screen's day menu offers (14/12/2026).
ALTER TABLE assistant_proposals DROP CONSTRAINT IF EXISTS chk_assistant_proposals_action;
ALTER TABLE assistant_proposals ADD CONSTRAINT chk_assistant_proposals_action
    CHECK (action IN ('ADD', 'MOVE', 'UPDATE_TIME', 'REMOVE', 'REPLACE',
                      'ADD_DAYS', 'PREPEND_DAYS', 'REMOVE_DAYS', 'SWAP_DAYS', 'SHIFT_DATES',
                      'INSERT_DAYS', 'MOVE_DAY', 'DUPLICATE_DAY',
                      'EDIT_TRIP', 'EDIT_ACTIVITY', 'NEW_ACTIVITY', 'ADD_EXPENSE', 'EDIT_EXPENSE',
                      'REMOVE_EXPENSE', 'ADD_NOTE', 'ADD_GUEST', 'NEW_TRIP', 'PLAN_DAYS', 'OPTIMIZE_PLAN'));
