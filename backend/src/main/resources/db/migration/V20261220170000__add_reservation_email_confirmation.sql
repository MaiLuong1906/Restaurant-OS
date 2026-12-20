-- Email confirmation for table reservations: optional customer email,
-- short human-readable booking code, and a hashed manage-link token.
-- The raw manage token is never stored; only its SHA-256 hash is kept.
ALTER TABLE table_reservations
    ADD COLUMN IF NOT EXISTS customer_email VARCHAR(254),
    ADD COLUMN IF NOT EXISTS short_code VARCHAR(6),
    ADD COLUMN IF NOT EXISTS manage_token_hash VARCHAR(64),
    ADD COLUMN IF NOT EXISTS manage_token_expires_at TIMESTAMPTZ;

CREATE UNIQUE INDEX IF NOT EXISTS uq_table_reservations_short_code
    ON table_reservations (short_code)
    WHERE short_code IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_table_reservations_manage_token_hash
    ON table_reservations (manage_token_hash)
    WHERE manage_token_hash IS NOT NULL;
