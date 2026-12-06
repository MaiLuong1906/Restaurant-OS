-- ====================================================================
-- V20261206094211__add_review_uniqueness_and_idempotency.sql
-- UC06: Chống gửi trùng đánh giá theo order_id & bổ sung idempotency_key
-- ====================================================================

-- 1. Dọn bản ghi trùng order_id nếu tồn tại trên DB dev (giữ bản ghi mới nhất)
DELETE FROM reviews r
USING (
    SELECT id,
           ROW_NUMBER() OVER (PARTITION BY order_id ORDER BY created_at DESC, id DESC) AS rn
    FROM reviews
    WHERE order_id IS NOT NULL
) dup
WHERE r.id = dup.id
  AND dup.rn > 1;

-- 2. Ràng buộc 1 đơn hàng chỉ có tối đa 1 đánh giá
CREATE UNIQUE INDEX IF NOT EXISTS uq_reviews_order_id
    ON reviews(order_id)
    WHERE order_id IS NOT NULL;

-- 3. Bổ sung khóa lũy kế idempotency_key cho bảng reviews
ALTER TABLE reviews
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(100) UNIQUE;
