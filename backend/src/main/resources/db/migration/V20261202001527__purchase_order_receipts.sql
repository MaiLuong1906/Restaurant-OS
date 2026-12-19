CREATE TABLE IF NOT EXISTS po_receipts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    po_id UUID NOT NULL REFERENCES purchase_orders(id),
    idempotency_key VARCHAR(100) UNIQUE,
    received_by UUID REFERENCES users(id),
    payload_summary TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_po_receipts_po_time
    ON po_receipts(po_id, created_at DESC);
