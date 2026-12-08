-- ============================================================================
-- Migration: V20261208202000__admin_phase2_inventory_audit_and_po_returns.sql
-- Dự án: Restaurant OS (PostgreSQL 16+ / Flyway 10+)
-- Use Cases: UC_MGR_07 (Goods Return Note), UC_MGR_08 (Periodic Inventory Audit), UC_MGR_09 (Roster Publish)
-- Ràng buộc cốt lõi:
--   1. Toàn bộ số tiền dùng BIGINT (số nguyên VND)
--   2. Audit timestamps dùng TIMESTAMPTZ
-- ============================================================================

-- 1. Mở rộng work_shifts hỗ trợ trạng thái ban hành lịch tuần & ràng buộc duy nhất (user_id, shift_date)
ALTER TABLE work_shifts
    ADD COLUMN IF NOT EXISTS is_published BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS published_at TIMESTAMPTZ;

-- Khử trùng lặp work_shifts theo (user_id, shift_date) trước khi tạo UNIQUE constraint
DELETE FROM work_shifts w1
USING work_shifts w2
WHERE w1.user_id = w2.user_id
  AND w1.shift_date = w2.shift_date
  AND (w1.updated_at < w2.updated_at OR (w1.updated_at = w2.updated_at AND w1.id < w2.id));

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'uq_work_shifts_user_date'
    ) THEN
        ALTER TABLE work_shifts
            ADD CONSTRAINT uq_work_shifts_user_date UNIQUE (user_id, shift_date);
    END IF;
END $$;

-- 1b. Chống trùng bản ghi Quỹ Tip theo kỳ tháng & hỗ trợ idempotencyKey cho generate payroll
ALTER TABLE payslips
    ADD COLUMN IF NOT EXISTS generate_idempotency_key VARCHAR(100);

CREATE INDEX IF NOT EXISTS idx_payslips_month_idem
    ON payslips(month, generate_idempotency_key);

DELETE FROM tip_records t1
USING tip_records t2
WHERE t1.staff_id = t2.staff_id
  AND t1.month_key = t2.month_key
  AND (t1.created_at < t2.created_at OR (t1.created_at = t2.created_at AND t1.id < t2.id));

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'uq_tip_records_staff_month'
    ) THEN
        ALTER TABLE tip_records
            ADD CONSTRAINT uq_tip_records_staff_month UNIQUE (staff_id, month_key);
    END IF;
END $$;

-- 1c. Theo dõi lũy kế cấn trừ công nợ Nhà cung cấp từ biên bản trả hàng PO
ALTER TABLE suppliers
    ADD COLUMN IF NOT EXISTS debt_offset_vnd BIGINT NOT NULL DEFAULT 0 CHECK (debt_offset_vnd >= 0);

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
