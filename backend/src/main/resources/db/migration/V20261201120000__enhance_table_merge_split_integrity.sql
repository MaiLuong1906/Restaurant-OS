-- ============================================================================
-- Flyway Migration: V20261201120000__enhance_table_merge_split_integrity.sql
-- Mục đích (UC_CASH_03):
--   1. Thêm cột source_table_id, source_order_id vào order_items để gộp món
--      thật trên Backend (di chuyển order_items vào đơn chính & tính lại
--      total_amount) nhưng vẫn lưu vết chính xác để tách bàn khôi phục nguyên trạng.
--   2. Tạo bảng pos_table_operations lưu vết idempotency theo từng thao tác
--      MERGE / SPLIT (chống gộp đúp, chống replay trả 404 sau khi split,
--      không tái sử dụng orders.idempotency_key hay hồi sinh đơn đã đóng).
--   3. Cập nhật trigger fn_sync_order_tables_on_close (V3) để chỉ chuyển bàn
--      sang CLEANING khi bàn đó đang active thuộc đơn đóng và không còn liên kết
--      hoặc đơn hàng active nào khác đang mở.
-- ============================================================================

-- 1. Lưu vết bàn gốc & đơn gốc cho từng món khi gộp bàn thật trên Backend
ALTER TABLE order_items
    ADD COLUMN IF NOT EXISTS source_table_id UUID REFERENCES restaurant_tables(id),
    ADD COLUMN IF NOT EXISTS source_order_id UUID REFERENCES orders(id);

CREATE INDEX IF NOT EXISTS idx_order_items_order_source_table
    ON order_items (order_id, source_table_id)
    WHERE source_table_id IS NOT NULL;

-- 2. Bảng lưu vết Idempotency cấp thao tác cho nghiệp vụ Gộp / Tách bàn POS
CREATE TABLE IF NOT EXISTS pos_table_operations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    idempotency_key VARCHAR(128) NOT NULL,
    operation_type VARCHAR(30) NOT NULL CHECK (operation_type IN ('MERGE', 'SPLIT')),
    request_fingerprint VARCHAR(512) NOT NULL,
    master_table_id UUID NOT NULL REFERENCES restaurant_tables(id),
    master_order_id UUID REFERENCES orders(id),
    response_payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_pos_table_operations_idempotency_key UNIQUE (idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_pos_table_operations_master_table
    ON pos_table_operations (master_table_id, created_at DESC);

-- 3. Khắc phục trigger fn_sync_order_tables_on_close (SF-4):
--    Không đánh dấu CLEANING các bàn đã tắt liên kết active (ví dụ đơn phụ đóng do gộp)
--    hoặc vẫn đang có liên kết nhóm/đơn hàng active khác.
CREATE OR REPLACE FUNCTION fn_sync_order_tables_on_close()
RETURNS TRIGGER AS $$
BEGIN
    IF NEW.status IN ('COMPLETED', 'CANCELLED') AND OLD.status NOT IN ('COMPLETED', 'CANCELLED') THEN
        UPDATE restaurant_tables rt
        SET status = 'CLEANING', occupied_at = NULL
        WHERE rt.id IN (
            SELECT ot.table_id
            FROM order_tables ot
            WHERE ot.order_id = NEW.id
              AND ot.is_active = TRUE
        )
        AND NOT EXISTS (
            SELECT 1
            FROM order_tables ot_other
            WHERE ot_other.table_id = rt.id
              AND ot_other.order_id <> NEW.id
              AND ot_other.is_active = TRUE
        )
        AND NOT EXISTS (
            SELECT 1
            FROM orders o_other
            WHERE o_other.table_id = rt.id
              AND o_other.id <> NEW.id
              AND o_other.status IN ('PLACED', 'CONFIRMED', 'SERVED')
        );

        UPDATE order_tables
        SET is_active = FALSE
        WHERE order_id = NEW.id AND is_active = TRUE;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
