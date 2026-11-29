-- Case 9 KDS: Bổ sung cột dish_id, note, idempotency_key cho kitchen_wastages và cho phép inventory_item_id NULL
ALTER TABLE kitchen_wastages
    ALTER COLUMN inventory_item_id DROP NOT NULL;

ALTER TABLE kitchen_wastages
    ADD COLUMN IF NOT EXISTS dish_id UUID REFERENCES dishes(id),
    ADD COLUMN IF NOT EXISTS note TEXT,
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(100) UNIQUE;

ALTER TABLE prep_batches
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(100) UNIQUE,
    ADD COLUMN IF NOT EXISTS dish_id UUID REFERENCES dishes(id),
    ADD COLUMN IF NOT EXISTS portions INT NOT NULL DEFAULT 1;
