-- Where the money of an expense came from (cash, card, e-wallet...), chosen by the person who
-- enters it. Optional: rows written before this, and by older app builds, stay NULL. Trip and
-- personal expenses share this table. It does not change any balance.
ALTER TABLE expenses ADD COLUMN IF NOT EXISTS payment_source VARCHAR(20);
