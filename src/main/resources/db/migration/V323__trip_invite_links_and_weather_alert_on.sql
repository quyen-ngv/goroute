-- Invite link of a trip (epic 04): whoever opens it joins as a viewer without waiting for the owner.
-- One live link per trip; revoking it deletes the row. Apart from trips.share_code on purpose: that
-- code only asks the owner to let someone in, and codes already handed out must keep doing just that.
CREATE TABLE IF NOT EXISTS trip_invite_links (
    trip_id    UUID PRIMARY KEY,
    token      VARCHAR(64) NOT NULL UNIQUE,
    created_by UUID NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

-- The evening-before weather alert (V287) goes to every trip member, no longer only beta users.
UPDATE config
SET value = 'true',
    description = 'Gui canh bao thoi tiet luc 19:00 toi hom truoc cho moi thanh vien chuyen. false = chi user beta. true/false'
WHERE label = 'TRIP_WEATHER' AND key = 'ALERT_ENABLED';
