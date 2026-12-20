-- The ANALYTICS consent is recorded and shown as the person chose, but takes effect only while
-- this switch is on (beta users: always). Off by default.
INSERT INTO config (label, key, value, description, is_active)
VALUES ('LEGAL', 'ANALYTICS_COLLECTION_ENABLED', 'false',
        'Cho dong y ANALYTICS cua moi nguoi dung co hieu luc (user beta luon co). false = van luu lua chon nhung app khong thu thap. true/false', TRUE)
ON CONFLICT (label, key) DO NOTHING;
