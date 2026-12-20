-- AI trip creation runs the trip optimiser on each new day before the trip is saved (optimizer plan
-- O4, without the paid Mapbox Matrix). Seeded on (owner, 14/12/2026).
INSERT INTO config (label, key, value, description, is_active)
VALUES ('TRIP_OPTIMIZER', 'ON_AI_TRIP', 'true',
        'AI trip creation re-orders each day with the trip optimiser before saving. Beta users always.', TRUE)
ON CONFLICT DO NOTHING;
