-- ============================================================================
-- Migration: V20261219132828__allow_multiple_work_shifts_per_day.sql
-- Mô tả: Cho phép 1 nhân viên đảm nhận nhiều ca rời độc lập trong cùng 1 ngày
--        (ví dụ: Sáng 08-14 + Tối 17-23) bằng cách thay đổi ràng buộc duy nhất
--        từ (user_id, shift_date) sang (user_id, shift_date, shift_type).
-- ============================================================================

ALTER TABLE work_shifts
    DROP CONSTRAINT IF EXISTS uq_work_shifts_user_date;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'uq_work_shifts_user_date_type'
    ) THEN
        ALTER TABLE work_shifts
            ADD CONSTRAINT uq_work_shifts_user_date_type UNIQUE (user_id, shift_date, shift_type);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_work_shifts_user_date_start
    ON work_shifts(user_id, shift_date, start_time);
