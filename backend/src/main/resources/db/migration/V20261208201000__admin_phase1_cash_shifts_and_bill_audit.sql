-- ============================================================================
-- Migration: V20261208201000__admin_phase1_cash_shifts_and_bill_audit.sql
-- Dự án: Restaurant OS (PostgreSQL 16+ / Flyway 10+)
-- Use Cases: UC_MGR_01, UC_MGR_04, UC_MGR_05, UC_MGR_06, UC_CASH_05
-- Ràng buộc cốt lõi:
--   1. Toàn bộ số tiền dùng BIGINT (số nguyên VND, không dùng float)
--   2. Audit timestamps dùng TIMESTAMPTZ
--   3. Khóa lũy kế idempotency_key UNIQUE chống ghi trùng giao dịch
-- ============================================================================

-- 1. Mở rộng bảng cash_shifts (két tiền ca thu ngân & đối soát chênh lệch)
ALTER TABLE cash_shifts
    ADD COLUMN IF NOT EXISTS deposit_cash_collected BIGINT NOT NULL DEFAULT 0 CHECK (deposit_cash_collected >= 0),
    ADD COLUMN IF NOT EXISTS total_payouts BIGINT NOT NULL DEFAULT 0 CHECK (total_payouts >= 0),
    ADD COLUMN IF NOT EXISTS total_orders_settled INT NOT NULL DEFAULT 0 CHECK (total_orders_settled >= 0),
    ADD COLUMN IF NOT EXISTS discrepancy_reason TEXT,
    ADD COLUMN IF NOT EXISTS settle_idempotency_key VARCHAR(100) UNIQUE;

DO $$
BEGIN
    ALTER TABLE cash_shifts DROP CONSTRAINT IF EXISTS chk_cash_shifts_closing_cash_non_negative;
    ALTER TABLE cash_shifts
        ADD CONSTRAINT chk_cash_shifts_closing_cash_non_negative
        CHECK (closing_cash_system >= 0);
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uq_cash_shifts_single_open
    ON cash_shifts ((1))
    WHERE status = 'OPEN';

-- 2. Bảng Phiếu chi tiền mặt khẩn cấp / nội bộ từ két ca (cash_shift_payouts)
CREATE TABLE IF NOT EXISTS cash_shift_payouts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shift_id UUID NOT NULL REFERENCES cash_shifts(id) ON DELETE CASCADE,
    amount BIGINT NOT NULL CHECK (amount > 0),
    actual_spent_amount BIGINT CHECK (actual_spent_amount IS NULL OR actual_spent_amount >= 0),
    note TEXT NOT NULL,
    spender_name VARCHAR(150),
    receipt_status VARCHAR(40) NOT NULL DEFAULT 'PENDING_RECEIPT',
    receipt_image_url TEXT,
    approved_by UUID REFERENCES users(id),
    created_by UUID NOT NULL REFERENCES users(id),
    idempotency_key VARCHAR(100) UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_cash_shift_payouts_shift_time
    ON cash_shift_payouts(shift_id, created_at DESC);

-- 3. Mở rộng bảng bills lưu thông tin hủy / hoàn tiền hóa đơn có kiểm toán
ALTER TABLE bills
    ADD COLUMN IF NOT EXISTS void_reason TEXT,
    ADD COLUMN IF NOT EXISTS refund_amount BIGINT NOT NULL DEFAULT 0 CHECK (refund_amount >= 0),
    ADD COLUMN IF NOT EXISTS voided_by UUID REFERENCES users(id),
    ADD COLUMN IF NOT EXISTS voided_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS void_idempotency_key VARCHAR(100) UNIQUE;

-- 4. Bảng Nhật ký kiểm toán hành động quản trị (admin_audit_logs)
CREATE TABLE IF NOT EXISTS admin_audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    action_type VARCHAR(60) NOT NULL,
    target_type VARCHAR(60) NOT NULL,
    target_id UUID NOT NULL,
    actor_id UUID REFERENCES users(id),
    approver_id UUID REFERENCES users(id),
    reason TEXT,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_admin_audit_logs_target
    ON admin_audit_logs(target_type, target_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_admin_audit_logs_action_time
    ON admin_audit_logs(action_type, created_at DESC);
