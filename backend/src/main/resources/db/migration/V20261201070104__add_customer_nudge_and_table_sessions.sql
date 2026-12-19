-- ====================================================================
-- Migration: V20261201070104__add_customer_nudge_and_table_sessions.sql
-- Dự án: Restaurant OS (PostgreSQL 16+ / Flyway 10+)
-- Thời gian tạo: 07:01:04 1/12/2026
-- --------------------------------------------------------------------
-- Ràng buộc cốt lõi (Core Invariants):
--   1. Tiền tệ bắt buộc dùng BIGINT (số nguyên VND, không dùng float)
--   2. Khối lượng kho dùng NUMERIC(12, 3)
--   3. Thuộc tính tùy biến dùng JSONB (kèm GIN index nếu cần truy vấn)
--   4. Mọi bảng chính phải có created_at và updated_at TIMESTAMPTZ
--   5. Khóa chính ưu tiên UUID (gen_random_uuid())
-- ====================================================================

-- 1. Nâng cấp bảng order_items phục vụ tính năng Khách giục bếp (Customer Order Item Nudge)
ALTER TABLE order_items ADD COLUMN IF NOT EXISTS nudge_count INT NOT NULL DEFAULT 0;
ALTER TABLE order_items ADD COLUMN IF NOT EXISTS last_nudged_at TIMESTAMPTZ;

-- 2. Tạo bảng table_sessions quản lý phiên bàn & Host PIN cho Giỏ hàng nhóm (Collaborative Cart)
CREATE TABLE IF NOT EXISTS table_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    table_id UUID NOT NULL REFERENCES restaurant_tables(id) ON DELETE CASCADE,
    session_pin CHAR(4) NOT NULL,
    host_device_id VARCHAR(100),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    closed_at TIMESTAMPTZ
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_table_sessions_one_active
    ON table_sessions(table_id)
    WHERE is_active;

CREATE INDEX IF NOT EXISTS idx_table_sessions_table_active ON table_sessions(table_id, is_active);
