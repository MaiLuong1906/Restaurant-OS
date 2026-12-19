-- ============================================================================
-- Migration: V20261219145542__create_staff_payroll_adjustments.sql
-- Mục đích:  Tạo bảng sổ ghi nhận nhanh Thưởng / Phạt đi trễ / Vi phạm / Tạm ứng
--            theo từng buổi làm việc để tự động ánh xạ sang bảng lương tháng (payslips).
-- Tiền tệ:   100% số nguyên BIGINT VND.
-- ============================================================================

CREATE TABLE IF NOT EXISTS staff_payroll_adjustments (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    staff_id    UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    work_date   DATE NOT NULL,
    month_key   VARCHAR(7) NOT NULL,
    category    VARCHAR(30) NOT NULL
                CHECK (category IN ('LATE_PENALTY', 'VIOLATION', 'BONUS', 'ADVANCE')),
    amount_vnd  BIGINT NOT NULL CHECK (amount_vnd > 0),
    reason      TEXT NOT NULL,
    created_by  UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_staff_payroll_adjustments_month_staff
    ON staff_payroll_adjustments (month_key, staff_id, work_date);

CREATE INDEX IF NOT EXISTS idx_staff_payroll_adjustments_work_date
    ON staff_payroll_adjustments (work_date DESC);
