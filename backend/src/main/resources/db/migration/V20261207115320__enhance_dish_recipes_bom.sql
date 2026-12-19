-- ====================================================================
-- Migration: V20261207115320__enhance_dish_recipes_bom.sql
-- Dự án: Restaurant OS (PostgreSQL 16+ / Flyway 10+)
-- Thời gian tạo: 11:53:20 7/12/2026
-- --------------------------------------------------------------------
-- Ràng buộc cốt lõi (Core Invariants):
--   1. Tiền tệ bắt buộc dùng BIGINT (số nguyên VND, không dùng float)
--   2. Khối lượng kho dùng NUMERIC(12, 3)
--   3. Thuộc tính tùy biến dùng JSONB (kèm GIN index nếu cần truy vấn)
--   4. Mọi bảng chính phải có created_at và updated_at TIMESTAMPTZ
--   5. Khóa chính ưu tiên UUID (gen_random_uuid())
-- ====================================================================

-- Viết các câu lệnh DDL (CREATE TABLE, ALTER TABLE, CREATE INDEX) bên dưới:
-- Use Case: UC_OWN_03 (Setup BOM recipe, preparation waste margin, safety stock & auto stockout lock)
-- Lưu ý: Tái sử dụng trực tiếp cột waste_percentage (V2) và portion_id (V3) trên dish_recipes để đảm bảo 1 nguồn sự thật duy nhất.

-- 1. Mở rộng bảng dish_recipes: bổ sung audit column updated_at và check constraints toàn vẹn
ALTER TABLE dish_recipes
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_dish_recipes_quantity_positive'
    ) THEN
        ALTER TABLE dish_recipes
            ADD CONSTRAINT chk_dish_recipes_quantity_positive CHECK (quantity_required > 0);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_dish_recipes_waste_percentage'
    ) THEN
        ALTER TABLE dish_recipes
            ADD CONSTRAINT chk_dish_recipes_waste_percentage CHECK (waste_percentage >= 0 AND waste_percentage <= 100);
    END IF;
END $$;

-- 2. Mở rộng bảng dishes: cờ bật/tắt tự động khóa món khi nguyên liệu BOM dưới ngưỡng an toàn
ALTER TABLE dishes
    ADD COLUMN IF NOT EXISTS auto_stockout_lock BOOLEAN NOT NULL DEFAULT TRUE;

-- 3. Indexes tối ưu truy vấn BOM theo món ăn và theo nguyên liệu (khi kiểm tra tự khóa món)
CREATE INDEX IF NOT EXISTS idx_dish_recipes_dish_id ON dish_recipes(dish_id);
CREATE INDEX IF NOT EXISTS idx_dish_recipes_inventory_item_id ON dish_recipes(inventory_item_id);

-- 4. Partial unique index bảo vệ idempotency khi trừ available_portions cho cùng một order_item (reason = 'SALE_ORDER')
CREATE UNIQUE INDEX IF NOT EXISTS uq_portion_ledger_sale_order_ref
    ON dish_portion_ledger(portion_id, reference_id)
    WHERE reason = 'SALE_ORDER' AND reference_id IS NOT NULL;


