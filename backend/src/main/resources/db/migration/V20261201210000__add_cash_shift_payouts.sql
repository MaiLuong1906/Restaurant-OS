-- ====================================================================
-- Migration: V20261201210000__add_cash_shift_payouts.sql
-- Dự án: Restaurant OS (PostgreSQL 16+ / Flyway 10+)
-- Use Case: UC_CASH_05 (Settle Cash & Balance Shift + Internal Cash Payouts)
-- --------------------------------------------------------------------
-- Ràng buộc cốt lõi:
--   1. Toàn bộ số tiền dùng BIGINT (số nguyên VND, không dùng float)
--   2. Audit timestamps dùng TIMESTAMPTZ
--   3. Khóa lũy kế idempotency_key UNIQUE chống ghi trùng phiếu chi két
-- ====================================================================

-- 1. Mở rộng bảng cash_shifts lưu tiền cọc mặt, tổng chi nội bộ, số hóa đơn đã đóng & lý do chênh lệch
ALTER TABLE cash_shifts
    ADD COLUMN IF NOT EXISTS deposit_cash_collected BIGINT NOT NULL DEFAULT 0 CHECK (deposit_cash_collected >= 0),
    ADD COLUMN IF NOT EXISTS total_payouts BIGINT NOT NULL DEFAULT 0 CHECK (total_payouts >= 0),
    ADD COLUMN IF NOT EXISTS total_orders_settled INT NOT NULL DEFAULT 0 CHECK (total_orders_settled >= 0),
    ADD COLUMN IF NOT EXISTS discrepancy_reason TEXT;

-- 2. Bảng Nhật ký phiếu chi tiền mặt nội bộ từ két ca thu ngân (cash_shift_payouts)
CREATE TABLE IF NOT EXISTS cash_shift_payouts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shift_id UUID NOT NULL REFERENCES cash_shifts(id) ON DELETE CASCADE,
    amount BIGINT NOT NULL CHECK (amount > 0),
    note TEXT NOT NULL,
    created_by UUID NOT NULL REFERENCES users(id),
    idempotency_key VARCHAR(100) UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_cash_shift_payouts_shift_time
    ON cash_shift_payouts(shift_id, created_at DESC);
