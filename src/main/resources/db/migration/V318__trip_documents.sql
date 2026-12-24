-- Trip document wallet, "Giấy tờ chuyến đi" (epic 02, story S09).
--
-- Tickets, bookings, visas, insurance and ID copies kept with a trip. The file itself is stored
-- encrypted (AES-256-GCM, key from GOROUTE_TRIP_DOCUMENTS_KEY) under trip-documents/ in the
-- same bucket as all other media: that bucket is public-read behind nginx, so the bytes there
-- must mean nothing without the key. The file is only ever served, decrypted, by
-- GET /v1/api/trips/{tripId}/documents/{id}/file to someone allowed to see the document.
--
-- visibility PRIVATE: only the person who added it; TRIP: every accepted member of the trip.
-- ID_DOCUMENT (passport, national ID) is always PRIVATE. Rows are deleted for real (with the
-- file) when the person removes the document, when the trip is deleted, and on account erasure.
-- No foreign keys, as in the rest of the schema. Not the table trip_documents: that name is taken by
-- an unused V001 table (different columns) that is still in every database.

CREATE TABLE IF NOT EXISTS trip_wallet_documents (
    id            UUID PRIMARY KEY,
    trip_id       UUID NOT NULL,
    owner_id      UUID NOT NULL,
    type          VARCHAR(30) NOT NULL,
    title         VARCHAR(200) NOT NULL,
    note          VARCHAR(500),
    document_date DATE,
    document_time TIME,
    activity_id   UUID,
    day_number    INT,
    visibility    VARCHAR(10) NOT NULL DEFAULT 'PRIVATE',
    is_code       BOOLEAN NOT NULL DEFAULT FALSE,
    object_key    VARCHAR(300) NOT NULL,
    content_type  VARCHAR(100) NOT NULL,
    file_name     VARCHAR(255),
    size_bytes    BIGINT NOT NULL,
    created_at    TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_trip_wallet_documents_trip ON trip_wallet_documents (trip_id, created_at);
CREATE INDEX IF NOT EXISTS idx_trip_wallet_documents_owner ON trip_wallet_documents (owner_id);

INSERT INTO config (label, key, value, description, is_active)
VALUES ('TRIP_DOCUMENTS', 'ENABLED', 'false',
        'Mo Giay to chuyen di (ve, booking, visa, ho chieu) cho moi nguoi; user beta luon duoc. true/false', TRUE),
       ('TRIP_DOCUMENTS', 'FREE_MAX_PER_TRIP', '20',
        'So giay to toi da moi nguoi duoc luu trong mot chuyen (goi mien phi). 1-500', TRUE),
       ('TRIP_DOCUMENTS', 'MAX_FILE_MB', '10',
        'Dung luong toi da cua mot file giay to, MB (anh JPEG/PNG/WebP hoac PDF). 1-40', TRUE)
ON CONFLICT (label, key) DO NOTHING;
