-- ====================================================================
-- V20261221072000__set_kds_login_pin_123456.sql
-- Đặt PIN đăng nhập màn hình bếp KDS (/kds/login) là 6 số theo yêu cầu
-- vận hành: gán PIN cho tài khoản vai trò CHEF đang hoạt động
-- (demo_chef trước đây chưa có PIN nên không vào được bằng PIN).
-- Chỉ lưu bản băm SHA-256 của PIN, không lưu PIN gốc.
-- PIN duyệt ngoại lệ của Quản lý/Chủ quán giữ nguyên, không đổi.
-- ====================================================================

UPDATE users
SET pin_code_hash = '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92',
    updated_at = CURRENT_TIMESTAMP
WHERE is_active = TRUE
  AND deleted_at IS NULL
  AND role_id IN (SELECT id FROM roles WHERE code = 'CHEF');
