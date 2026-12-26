-- AI trip prompt rows follow the worker defaults of 2026-12-26 (python_ai_trip_service app/prompts.py).
-- Each statement swaps one sentence and does nothing when the row no longer holds that sentence
-- (the owner edited it in the console), so no edited row is overwritten.

-- The rules are written for Vietnam: say so once, right under the heading. \r?\n keeps the row's own line ending.
UPDATE config
SET value = regexp_replace(value, '(## Core planning rules)(\r?\n)',
    '\1\2The examples and hours below are written for Vietnam; in another country keep the principles and move meal times, the hot hours and the evening to what is usual there.\2')
WHERE label = 'AI_TRIP' AND key = 'PLAN_RULES'
  AND position('written for Vietnam' IN value) = 0;

-- HIDDEN_GEMS used to ask for exactly the rows whose score says least: a high score from few reviews.
UPDATE config
SET value = replace(value,
    $$HIDDEN_GEMS = well-rated places with few reviews, plus$$,
    $$HIDDEN_GEMS = local places with a moderate number of reviews and a score that can be relied on (no row with `conf: low`), plus$$)
WHERE label = 'AI_TRIP' AND key = 'PLAN_RULES';

-- A dish is named only when the data has it.
UPDATE config
SET value = replace(value,
    $$name real dishes from each venue's menu.$$,
    $$name a dish only when the venue's menu or its own name has it.$$)
WHERE label = 'AI_TRIP' AND key = 'TRAVELLER_RULES';

-- Arrival and departure times come only from the traveller's own words.
UPDATE config
SET value = replace(value,
    $$free after lunch. Otherwise the traveller is already in town$$,
    $$free after lunch. When the traveller's own words give an arrival or a departure time, the first day starts 60-90 minutes after the arrival and the last day ends 2-3 hours before the departure. Otherwise the traveller is already in town$$)
WHERE label = 'AI_TRIP' AND key = 'TRAVELLER_RULES';
