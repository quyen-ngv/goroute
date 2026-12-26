-- Test phase only: every account is a tester, so GET /consents/me reports ANALYTICS as granted for
-- all of them, whatever they answered. user_consents keeps the real answers. Set to false before
-- the app opens to the public.
INSERT INTO config (label, key, value, description, is_active)
VALUES ('LEGAL', 'ANALYTICS_FORCE_GRANTED', 'true',
        'Chi dung khi moi user deu la tester: true = API luon tra analytics = true, ke ca nguoi chua tra loi hoac tu choi. Phai tat (false) truoc khi mo app cho nguoi dung that. true/false', TRUE)
ON CONFLICT (label, key) DO NOTHING;
