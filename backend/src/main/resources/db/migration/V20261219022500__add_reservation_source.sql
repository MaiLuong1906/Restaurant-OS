ALTER TABLE table_reservations
    ADD COLUMN IF NOT EXISTS source VARCHAR(20);
