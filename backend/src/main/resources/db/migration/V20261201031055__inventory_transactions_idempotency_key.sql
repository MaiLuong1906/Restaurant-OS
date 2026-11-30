-- INV-2: Bổ sung cột idempotency_key vào bảng sổ cái kho inventory_transactions để chống trùng lặp nhập kho
ALTER TABLE inventory_transactions
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(100) UNIQUE;
