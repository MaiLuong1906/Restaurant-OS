-- ============================================================================
-- Migration: V20261208204000__admin_phase4_branches_devices_and_review_ai.sql
-- Dự án: Restaurant OS (PostgreSQL 16+ / Flyway 10+)
-- Use Cases: UC_OWN_01 (Branch Network, VietQR, LAN Devices), UC_OWN_11 (AI Sentiment & Red Alert)
-- ============================================================================

-- 1. Mở rộng bảng restaurant_profile cho quản lý mạng lưới chi nhánh & GPS Geofencing
-- Bỏ ràng buộc singleton từ V3 để hỗ trợ khởi tạo nhiều chi nhánh trong mạng lưới chuỗi (UC_OWN_01)
ALTER TABLE restaurant_profile
    DROP CONSTRAINT IF EXISTS uq_restaurant_profile_singleton;

ALTER TABLE restaurant_profile
    ADD COLUMN IF NOT EXISTS branch_code VARCHAR(40),
    ADD COLUMN IF NOT EXISTS latitude NUMERIC(10, 7),
    ADD COLUMN IF NOT EXISTS longitude NUMERIC(10, 7),
    ADD COLUMN IF NOT EXISTS geofence_radius_meters INT NOT NULL DEFAULT 50 CHECK (geofence_radius_meters > 0),
    ADD COLUMN IF NOT EXISTS max_tables INT NOT NULL DEFAULT 30 CHECK (max_tables > 0),
    ADD COLUMN IF NOT EXISTS is_active BOOLEAN NOT NULL DEFAULT TRUE;

-- 2. Bảng Thiết bị phần cứng LAN & Máy in ESC/POS (pos_devices)
CREATE TABLE IF NOT EXISTS pos_devices (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    branch_id UUID REFERENCES restaurant_profile(id) ON DELETE CASCADE,
    name VARCHAR(150) NOT NULL,
    device_type VARCHAR(40) NOT NULL, -- CASHIER_PRINTER, KITCHEN_PRINTER, KDS_TABLET, POS_TERMINAL
    model VARCHAR(120),
    ip_address VARCHAR(64) NOT NULL,
    port INT NOT NULL DEFAULT 9100,
    status VARCHAR(30) NOT NULL DEFAULT 'ONLINE', -- ONLINE, OFFLINE, ERROR
    paper_level_pct INT DEFAULT 100 CHECK (paper_level_pct BETWEEN 0 AND 100),
    last_ping_ms INT DEFAULT 5,
    last_seen_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_pos_devices_branch ON pos_devices(branch_id);

-- 3. Mở rộng bảng reviews lưu chủ đề NLP trích xuất & trạng thái xử lý cảnh báo đỏ
ALTER TABLE reviews
    ADD COLUMN IF NOT EXISTS ai_topics_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS is_red_alert BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS resolved_at TIMESTAMPTZ;
