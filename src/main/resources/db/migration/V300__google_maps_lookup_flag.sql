-- Server-side place name lookups (AI trip Web candidates, Pengoo search_places, linking the stops a
-- plan saved without a catalogue place) ask Google Maps through the scraper's HTTP search first.
-- Goong/Mapbox stay the fallback; switch this off to go back to them alone.
INSERT INTO config (label, key, value, description, is_active)
VALUES ('MAP_PROVIDER', 'GOOGLE_MAPS_LOOKUP_ENABLED', 'true',
        'Tra ten dia diem tren Google Maps (qua scraper, HTTP) truoc Goong/Mapbox cho AI trip, Pengoo va noi dia diem cho hoat dong. Google loi hoac bi chan = khong co ket qua, khong bao loi. true/false', TRUE)
ON CONFLICT (label, key) DO NOTHING;
