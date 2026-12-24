-- Epic 05: shared trip fund ("quỹ chung"), settlement kinds, and a repair of payments that
-- outlived the share they stood for.
--
-- The fund is not a new kind of person in the ledger. Its money is held by one member, the
-- holder, so every fund movement is an ordinary settlement between two people of the trip:
--   contribution  member -> holder      (kind FUND_CONTRIBUTION)
--   refund        holder -> member      (kind FUND_REFUND)
--   handover      old holder -> new     (kind FUND_HANDOVER, when the holder changes)
-- and an expense paid from the fund is an expense paid by the holder, marked with fund_id.
-- The balances (net = paid - owed + settledOut - settledIn) and their sum of zero per currency
-- are therefore unchanged; the fund view only regroups the same rows.

-- 1. The fund: at most one live fund per trip, one currency, held by a user or a guest member.
CREATE TABLE IF NOT EXISTS trip_funds (
    id                     UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    trip_id                UUID NOT NULL,
    name                   VARCHAR(100),
    currency               VARCHAR(10) NOT NULL,
    holder_user_id         UUID,
    holder_guest_member_id UUID,
    created_by             UUID NOT NULL,
    created_at             TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMP NOT NULL DEFAULT NOW(),
    deleted_at             TIMESTAMP,
    CONSTRAINT chk_trip_funds_holder CHECK ((holder_user_id IS NULL) <> (holder_guest_member_id IS NULL))
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_trip_funds_live_trip ON trip_funds (trip_id) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_trip_funds_holder_guest
    ON trip_funds (holder_guest_member_id) WHERE holder_guest_member_id IS NOT NULL;

-- 2. An expense paid from the fund ("trả từ quỹ"). Its payer row is the holder at the time.
ALTER TABLE expenses ADD COLUMN IF NOT EXISTS fund_id UUID;
CREATE INDEX IF NOT EXISTS idx_expenses_fund ON expenses (fund_id) WHERE fund_id IS NOT NULL;

-- 3. What a settlement is. SHARE_MARK is an old build's "mark as paid" on one share
--    (ExpenseLedgerStore.settleLegacy, and the rows V268 wrote with this note).
ALTER TABLE settlements ADD COLUMN IF NOT EXISTS kind VARCHAR(20) NOT NULL DEFAULT 'PAYMENT';
ALTER TABLE settlements ADD COLUMN IF NOT EXISTS fund_id UUID;
-- Set by PUT /settlements/{id} only: updated_at also moves on delete, restore and guest links.
ALTER TABLE settlements ADD COLUMN IF NOT EXISTS edited_at TIMESTAMP;
ALTER TABLE settlements DROP CONSTRAINT IF EXISTS chk_settlements_kind;
ALTER TABLE settlements ADD CONSTRAINT chk_settlements_kind
    CHECK (kind IN ('PAYMENT', 'SHARE_MARK', 'FUND_CONTRIBUTION', 'FUND_REFUND', 'FUND_HANDOVER'));
CREATE INDEX IF NOT EXISTS idx_settlements_fund ON settlements (fund_id) WHERE fund_id IS NOT NULL;

UPDATE settlements
SET kind = 'SHARE_MARK'
WHERE kind = 'PAYMENT'
  AND (split_id IS NOT NULL OR note = 'Đã đánh dấu đã trả');

-- 4. Keep the share link when a share row is deleted. V268 declared split_id with
--    ON DELETE SET NULL: deleting a share nulled the link, and the settlement then looked like
--    an ordinary payment nothing could find again (no foreign keys elsewhere in the schema
--    either). The code soft-deletes the linked settlement before it deletes a share.
DO $$
DECLARE
    fk RECORD;
BEGIN
    FOR fk IN
        SELECT con.conname
        FROM pg_constraint con
        JOIN pg_class rel ON rel.oid = con.conrelid
        WHERE rel.relname = 'settlements' AND con.contype = 'f'
    LOOP
        EXECUTE format('ALTER TABLE settlements DROP CONSTRAINT %I', fk.conname);
    END LOOP;
END $$;

-- 5. Repair: soft-delete "mark as paid" settlements whose share is provably gone. Each stood
--    for one share of one expense, owed by its "from" person to the expense's payer ("to"); with
--    that share gone it is a payment nobody made, and the trip shows a debt with no expense
--    behind it. Ordinary payments (kind PAYMENT) are never touched: they are real money.
--
-- 5a. The link is set but the share, or the expense the share belonged to, no longer exists.
UPDATE settlements s
SET deleted_at = NOW(), updated_at = NOW()
WHERE s.deleted_at IS NULL
  AND s.kind = 'SHARE_MARK'
  AND s.split_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM expense_splits es JOIN expenses e ON e.id = es.expense_id
                  WHERE es.id = s.split_id);

-- 5b. V268 rows whose link was nulled: no expense of the trip in that currency still has the
--     "to" person among its payers and the "from" person among its shares. A guest merged into
--     an account keeps such an expense (the merged share exists), so it is kept.
UPDATE settlements s
SET deleted_at = NOW(), updated_at = NOW()
WHERE s.deleted_at IS NULL
  AND s.kind = 'SHARE_MARK'
  AND s.split_id IS NULL
  AND s.note = 'Đã đánh dấu đã trả'
  AND NOT EXISTS (
      SELECT 1
      FROM expenses e
      JOIN expense_splits es ON es.expense_id = e.id
      WHERE e.trip_id = s.trip_id
        AND e.currency = s.currency
        AND ((s.from_user_id IS NOT NULL AND es.user_id = s.from_user_id)
          OR (s.from_guest_member_id IS NOT NULL AND es.guest_member_id = s.from_guest_member_id))
        AND (EXISTS (SELECT 1 FROM expense_payers p
                     WHERE p.expense_id = e.id
                       AND ((s.to_user_id IS NOT NULL AND p.user_id = s.to_user_id)
                         OR (s.to_guest_member_id IS NOT NULL AND p.guest_member_id = s.to_guest_member_id)))
             OR (s.to_guest_member_id IS NOT NULL AND e.paid_by_guest_member_id = s.to_guest_member_id)
             OR (s.to_user_id IS NOT NULL AND e.paid_by = s.to_user_id AND e.paid_by_guest_member_id IS NULL)));

-- 6. Flag: off for everyone except USER.BETA_USER.
INSERT INTO config (label, key, value, description, is_active)
VALUES ('LEDGER', 'SHARED_FUND_ENABLED', 'false',
        'Bat quy chung cua chuyen cho moi nguoi; khi tat chi USER.BETA_USER dung duoc', TRUE)
ON CONFLICT (label, key) DO NOTHING;
