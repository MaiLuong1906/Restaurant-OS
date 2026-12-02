-- ============================================================================
-- Flyway Migration: V20261202010000__enhance_cash_shift_integrity.sql
-- Mục đích (UC_CASH_05 — Ca thu ngân, Chi nội bộ & Đối soát chốt ca):
--   1. Chặn số dư két tiền mặt dự kiến bị âm ở tầng DB (MF-1).
--   2. Đảm bảo chỉ tồn tại tối đa 1 ca thu ngân trạng thái OPEN tại cùng
--      thời điểm bằng partial unique index (MF-2).
--   3. Tách riêng cột settle_idempotency_key cho thao tác chốt ca để không
--      ghi đè idempotency_key của thao tác mở ca (MF-5).
-- ============================================================================

-- 1. Ràng buộc closing_cash_system >= 0 (MF-1)
DO $$
BEGIN
    ALTER TABLE cash_shifts DROP CONSTRAINT IF EXISTS chk_cash_shifts_closing_cash_non_negative;
    ALTER TABLE cash_shifts
        ADD CONSTRAINT chk_cash_shifts_closing_cash_non_negative
        CHECK (closing_cash_system >= 0);
END $$;

-- 2. Partial unique index bảo đảm chỉ có tối đa 1 ca đang OPEN (MF-2)
CREATE UNIQUE INDEX IF NOT EXISTS uq_cash_shifts_single_open
    ON cash_shifts ((1))
    WHERE status = 'OPEN';

-- 3. Cột khóa chống trùng lặp riêng cho thao tác chốt ca (MF-5)
ALTER TABLE cash_shifts
    ADD COLUMN IF NOT EXISTS settle_idempotency_key VARCHAR(100) UNIQUE;
