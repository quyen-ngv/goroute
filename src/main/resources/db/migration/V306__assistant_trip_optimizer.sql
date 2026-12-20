-- Pengoo optimises a trip's order and times (OPTIMIZE_PLAN). The applier ticks which changes to
-- keep, and may undo them later (UNDONE). Each card costs AI_CREDIT.TRIP_OPTIMIZE_COST credits
-- (14/12/2026).
ALTER TABLE assistant_proposals DROP CONSTRAINT IF EXISTS chk_assistant_proposals_action;
ALTER TABLE assistant_proposals ADD CONSTRAINT chk_assistant_proposals_action
    CHECK (action IN ('ADD', 'MOVE', 'UPDATE_TIME', 'REMOVE', 'REPLACE',
                      'ADD_DAYS', 'PREPEND_DAYS', 'REMOVE_DAYS', 'SWAP_DAYS', 'SHIFT_DATES',
                      'INSERT_DAYS', 'MOVE_DAY',
                      'EDIT_TRIP', 'EDIT_ACTIVITY', 'NEW_ACTIVITY', 'ADD_EXPENSE', 'EDIT_EXPENSE',
                      'REMOVE_EXPENSE', 'ADD_NOTE', 'ADD_GUEST', 'NEW_TRIP', 'PLAN_DAYS', 'OPTIMIZE_PLAN'));

ALTER TABLE assistant_proposals DROP CONSTRAINT IF EXISTS chk_assistant_proposals_status;
ALTER TABLE assistant_proposals ADD CONSTRAINT chk_assistant_proposals_status
    CHECK (status IN ('PENDING', 'APPLIED', 'DISMISSED', 'FAILED', 'STALE', 'UNDONE'));

INSERT INTO config (label, key, value, description, is_active)
VALUES ('AI_CREDIT', 'TRIP_OPTIMIZE_COST', '20',
        'Credits one Pengoo trip optimisation card costs, charged when the card is made. 0..100000', TRUE)
ON CONFLICT DO NOTHING;

INSERT INTO config (label, key, value, description, is_active)
VALUES ('TRIP_OPTIMIZER', 'ENABLED', 'true',
        'Pengoo may optimise trips (optimize_trip tool, OPTIMIZE_PLAN card). Beta users always may.', TRUE)
ON CONFLICT DO NOTHING;
