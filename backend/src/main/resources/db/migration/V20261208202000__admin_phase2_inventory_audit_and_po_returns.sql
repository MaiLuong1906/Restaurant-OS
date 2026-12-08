-- ============================================================================
-- Migration: V20261208202000__admin_phase2_inventory_audit_and_po_returns.sql
-- Dự án: Restaurant OS (PostgreSQL 16+ / Flyway 10+)
-- Use Cases: UC_MGR_07 (Goods Return Note), UC_MGR_08 (Periodic Inventory Audit), UC_MGR_09 (Roster Publish)
-- Ràng buộc cốt lõi:
--   1. Toàn bộ số tiền dùng BIGINT (số nguyên VND)
--   2. Audit timestamps dùng TIMESTAMPTZ
-- ============================================================================

-- 1. Mở rộng work_shifts hỗ trợ trạng thái ban hành lịch tuần (UC_MGR_09 / UC_OWN_09)
ALTER TABLE work_shifts
    ADD COLUMN IF NOT EXISTS is_published BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS published_at TIMESTAMPTZ;

-- 2. Bảng Kiểm kê kho nguyên liệu định kỳ & Biên bản hao hụt vượt ngưỡng 2% (UC_MGR_08)
CREATE TABLE IF NOT EXISTS raw_inventory_audits (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    audit_code VARCHAR(50) NOT NULL UNIQUE,
    inventory_item_id UUID NOT NULL REFERENCES inventory_items(id),
    theoretical_quantity NUMERIC(12, 3) NOT NULL,
    actual_quantity NUMERIC(12, 3) NOT NULL CHECK (actual_quantity >= 0),
    variance_quantity NUMERIC(12, 3) NOT NULL,
    variance_percent NUMERIC(8, 2) NOT NULL DEFAULT 0.00,
    cost_impact_vnd BIGINT NOT NULL DEFAULT 0,
    discrepancy_report TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'COMPLETED', -- COMPLETED, FLAGGED
    audited_by UUID NOT NULL REFERENCES users(id),
    approved_by UUID REFERENCES users(id),
    idempotency_key VARCHAR(100) UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_raw_inventory_audits_item_time
    ON raw_inventory_audits(inventory_item_id, created_at DESC);

-- 3. Bảng Biên bản trả hàng & Cấn trừ công nợ Nhà cung cấp (UC_MGR_07 extend)
CREATE TABLE IF NOT EXISTS po_return_notes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    return_code VARCHAR(50) NOT NULL UNIQUE,
    purchase_order_id UUID NOT NULL REFERENCES purchase_orders(id),
    supplier_id UUID NOT NULL REFERENCES suppliers(id),
    inventory_item_id UUID NOT NULL REFERENCES inventory_items(id),
    returned_quantity NUMERIC(12, 3) NOT NULL CHECK (returned_quantity > 0),
    unit_cost_vnd BIGINT NOT NULL CHECK (unit_cost_vnd >= 0),
    debt_offset_vnd BIGINT NOT NULL CHECK (debt_offset_vnd >= 0),
    reason TEXT NOT NULL,
    evidence_image_url TEXT,
    created_by UUID NOT NULL REFERENCES users(id),
    idempotency_key VARCHAR(100) UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_po_return_notes_po
    ON po_return_notes(purchase_order_id, created_at DESC);
