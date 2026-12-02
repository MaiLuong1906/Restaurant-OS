-- ============================================================================
-- Flyway Migration: V20261201160000__enhance_pos_settlement_integrity.sql
-- Mục đích (UC_CASH_04 — Quyết toán & Thanh toán tại quầy):
--   1. Lưu tường minh deposit_deducted và amount_paid trên bảng bills (SF-5)
--      để đối soát kiểm toán không cần suy ngược từ payments.
--   2. Bổ sung deposit_applied_bill_id và deposit_applied_at trên bảng
--      table_reservations nhằm đánh dấu tiền cọc đặt bàn đã được khấu trừ
--      vào hóa đơn, chống khấu trừ cọc 2 lần trong cửa sổ 4 giờ (MF-6).
-- ============================================================================

-- 1. Bổ sung cột lưu vết khấu trừ cọc & số tiền thực thu trên bills (số nguyên VND)
ALTER TABLE bills
    ADD COLUMN IF NOT EXISTS deposit_deducted BIGINT NOT NULL DEFAULT 0 CHECK (deposit_deducted >= 0),
    ADD COLUMN IF NOT EXISTS amount_paid BIGINT NOT NULL DEFAULT 0 CHECK (amount_paid >= 0);

-- 2. Đánh dấu đặt bàn đã khấu trừ cọc vào hóa đơn (chống trừ cọc đúp MF-6)
ALTER TABLE table_reservations
    ADD COLUMN IF NOT EXISTS deposit_applied_bill_id UUID REFERENCES bills(id),
    ADD COLUMN IF NOT EXISTS deposit_applied_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_table_reservations_seated_unapplied
    ON table_reservations (table_id, checked_in_at DESC)
    WHERE status = 'SEATED' AND deposit_applied_bill_id IS NULL;
