-- The PLACE_SPOT.ENABLED flag (epic 09, story S06). It was added to V313 after V313 had already
-- run on production, so it lives here instead; V313 is kept byte-for-byte as it shipped.
-- Ships off; beta users always pass.
INSERT INTO config (label, key, value, description, is_active)
VALUES ('PLACE_SPOT', 'ENABLED', 'false',
        'Cho moi nguoi dung gui diem khong co tren Google Maps (user beta luon duoc). true/false', TRUE)
ON CONFLICT (label, key) DO NOTHING;
