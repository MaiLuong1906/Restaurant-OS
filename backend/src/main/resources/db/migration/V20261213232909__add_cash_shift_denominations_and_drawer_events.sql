-- ============================================================================
-- Migration: V20261213232909__add_cash_shift_denominations_and_drawer_events.sql
-- Dự án: Restaurant OS (PostgreSQL 16+ / Flyway 10+)
-- Use Cases: UC_CASH_04, UC_CASH_05, UC_MGR_01, UC_MGR_06
-- Ràng buộc cốt lõi:
--   1. Toàn bộ số tiền dùng BIGINT (số nguyên VND, không dùng float)
--   2. Bảng kê mệnh giá tiền VND dùng JSONB
--   3. Audit timestamps dùng TIMESTAMPTZ, chống trùng bằng idempotency_key UNIQUE
-- ============================================================================

-- 1. Mở rộng bảng cash_shifts lưu bảng kê mệnh giá tiền VND lúc mở ca và chốt ca
ALTER TABLE cash_shifts
    ADD COLUMN IF NOT EXISTS opening_denominations JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN IF NOT EXISTS closing_denominations JSONB NOT NULL DEFAULT '{}'::jsonb;

-- 2. Bảng Nhật ký mở két tiền mặt thủ công / No-Sale (cash_drawer_events)
CREATE TABLE IF NOT EXISTS cash_drawer_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shift_id UUID NOT NULL REFERENCES cash_shifts(id) ON DELETE CASCADE,
    event_type VARCHAR(40) NOT NULL DEFAULT 'NO_SALE_OPEN',
    reason TEXT NOT NULL,
    actor_id UUID NOT NULL REFERENCES users(id),
    approver_id UUID REFERENCES users(id),
    idempotency_key VARCHAR(100) UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_cash_drawer_events_shift_time
    ON cash_drawer_events(shift_id, created_at DESC);
