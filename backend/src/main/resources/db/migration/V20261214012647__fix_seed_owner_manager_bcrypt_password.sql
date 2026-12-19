-- ============================================================================
-- Migration: V20261214012647__fix_seed_owner_manager_bcrypt_password.sql
-- Dự án: Restaurant OS (PostgreSQL 16+ / Flyway 10+)
-- Mục đích (Audit B2):
--   V2__enterprise_modules_expansion.sql seed tài khoản owner/manager với hash
--   BCrypt mẫu không khớp 'admin123', khiến DB khởi tạo mới bị 401 khi đăng nhập.
--   Migration này chỉ cập nhật những tài khoản đang mang đúng hash cũ bị lỗi đó
--   (không ghi đè mật khẩu nếu hệ thống đã được đổi thủ công).
-- ============================================================================

UPDATE users
SET password_hash = '$2a$10$DEMWtWTgkzC0X8.dUWGS7uMegC3siPBlyTKb0pCsMbYBDnBDK7m1W',
    updated_at = CURRENT_TIMESTAMP
WHERE username IN ('owner', 'manager')
  AND password_hash = '$2a$10$vI8aWBnW3fID.ZQ4/zo1G.q1boqviPaQZeWBkxv.H6Ff74sQv2Iwe';
