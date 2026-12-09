-- ============================================================================
-- Migration: V20261208203000__admin_phase3_finance_and_promotions.sql
-- Dự án: Restaurant OS (PostgreSQL 16+ / Flyway 10+)
-- Use Cases: UC_OWN_06 (P&L Reports), UC_OWN_07 (BCG Matrix), UC_OWN_08 (Happy Hour & Promotions)
-- Ràng buộc cốt lõi:
--   1. Toàn bộ số tiền dùng BIGINT (số nguyên VND)
--   2. Audit timestamps dùng TIMESTAMPTZ, cấu hình linh hoạt dùng JSONB
-- ============================================================================

-- 1. Bảng Chi phí vận hành cố định theo kỳ phục vụ Báo cáo P&L (operating_expenses)
CREATE TABLE IF NOT EXISTS operating_expenses (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    period_month VARCHAR(7) NOT NULL CHECK (period_month ~ '^\d{4}-(0[1-9]|1[0-2])$'), -- YYYY-MM
    category VARCHAR(50) NOT NULL CHECK (category IN ('RENT', 'UTILITIES', 'MARKETING', 'OTHER')),
    title VARCHAR(200) NOT NULL,
    amount_vnd BIGINT NOT NULL CHECK (amount_vnd >= 0),
    notes TEXT,
    created_by UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_operating_expenses_month
    ON operating_expenses(period_month, category);

-- 2. Bảng Chương trình khuyến mãi & Happy Hour (promotions - UC_OWN_08)
CREATE TABLE IF NOT EXISTS promotions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(60) NOT NULL UNIQUE,
    name VARCHAR(200) NOT NULL,
    campaign_type VARCHAR(40) NOT NULL, -- HAPPY_HOUR, CART_DISCOUNT, COMBO_DEAL
    discount_type VARCHAR(20) NOT NULL, -- PERCENT, FIXED_VND
    discount_value BIGINT NOT NULL CHECK (discount_value > 0),
    min_order_vnd BIGINT NOT NULL DEFAULT 0 CHECK (min_order_vnd >= 0),
    max_discount_vnd BIGINT CHECK (max_discount_vnd IS NULL OR max_discount_vnd >= 0),
    budget_cap_vnd BIGINT CHECK (budget_cap_vnd IS NULL OR budget_cap_vnd >= 0),
    budget_used_vnd BIGINT NOT NULL DEFAULT 0 CHECK (budget_used_vnd >= 0),
    start_time TIME,
    end_time TIME,
    active_days_json JSONB NOT NULL DEFAULT '["MON","TUE","WED","THU","FRI","SAT","SUN"]'::jsonb,
    target_categories_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    valid_from TIMESTAMPTZ,
    valid_to TIMESTAMPTZ,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_promotions_active
    ON promotions(is_active, campaign_type);

-- 3. Bảng Lịch sử áp dụng khuyến mãi (chống gọi lặp đốt ngân sách budget_used_vnd)
CREATE TABLE IF NOT EXISTS promotion_redemptions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    promotion_id UUID NOT NULL REFERENCES promotions(id) ON DELETE CASCADE,
    order_id UUID REFERENCES orders(id) ON DELETE SET NULL,
    discount_amount_vnd BIGINT NOT NULL CHECK (discount_amount_vnd >= 0),
    final_subtotal_vnd BIGINT NOT NULL CHECK (final_subtotal_vnd >= 0),
    idempotency_key VARCHAR(100) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_promotion_redemptions_promo_order
    ON promotion_redemptions(promotion_id, order_id)
    WHERE order_id IS NOT NULL;
