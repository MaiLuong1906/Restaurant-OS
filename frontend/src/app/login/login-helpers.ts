import { canAccessRoute } from '../../lib/rbac';

export function homeHrefForRole(role?: string): string {
  switch (role?.trim().toUpperCase()) {
    case 'OWNER':
    case 'MANAGER':
      return '/dashboard';
    case 'CHEF':
      return '/chef';
    case 'CASHIER':
      return '/pos';
    case 'WAITER':
      return '/wait';
    case 'STAFF':
    default:
      return '/staff';
  }
}

/**
 * Chuẩn hóa định danh đăng nhập: nếu người dùng nhập SĐT kèm khoảng trắng/dấu gạch (VD "0912 345 678")
 * thì tự động loại bỏ ký tự phân cách để khớp định dạng 10 số.
 */
export function normalizeLoginIdentifier(raw: string): string {
  const trimmed = raw.trim();
  if (/^[0-9\s\-.]+$/.test(trimmed)) {
    return trimmed.replace(/[\s\-.]/g, '');
  }
  return trimmed;
}

/**
 * Xác thực đường dẫn `?from=...` chống Open Redirect và kiểm tra RBAC trước khi điều hướng sau đăng nhập.
 * Nếu vai trò vừa đăng nhập không có quyền truy cập `fromParam`, tự động chuyển về trang chủ theo role.
 */
export function resolveSafeRedirect(
  fromParam: string | null | undefined,
  role?: string,
  explicitPermissions?: readonly string[],
): string {
  const fallback = homeHrefForRole(role);
  if (!fromParam) return fallback;
  const trimmed = fromParam.trim();
  if (
    !trimmed.startsWith('/') ||
    trimmed.startsWith('//') ||
    trimmed.includes('\\') ||
    trimmed === '/' ||
    trimmed === '/login' ||
    trimmed.startsWith('/login?') ||
    trimmed.startsWith('/login/')
  ) {
    return fallback;
  }

  const pathname = trimmed.split('?')[0].split('#')[0];
  if (role && !canAccessRoute(pathname, role, false, explicitPermissions)) {
    return fallback;
  }

  return trimmed;
}

/**
 * Xác thực đường dẫn `?from=...` dành riêng cho KDS PIN Login.
 */
export function resolveKdsRedirect(fromParam: string | null | undefined): string {
  if (!fromParam) return '/kds';
  const trimmed = fromParam.trim();
  if (
    trimmed.startsWith('//') ||
    trimmed.includes('\\') ||
    trimmed === '/kds/login' ||
    trimmed.startsWith('/kds/login?')
  ) {
    return '/kds';
  }
  if (trimmed === '/kds' || trimmed.startsWith('/kds/') || trimmed === '/chef' || trimmed.startsWith('/chef/')) {
    return trimmed;
  }
  return '/kds';
}
