import { NextResponse } from 'next/server';
import type { NextRequest } from 'next/server';
import { canAccessRoute } from './lib/rbac';

export const DEMO_ROUTE_PREFIXES = [
  '/customer-menu',
  '/dashboard-demo',
  '/kds-board',
  '/pos-demo',
  '/restaurant-website',
  '/staff-home',
  '/staff-management',
] as const;

export function isDemoRoutePath(pathname: string): boolean {
  const normalized = pathname.toLowerCase();
  return DEMO_ROUTE_PREFIXES.some(
    (prefix) => normalized === prefix || normalized.startsWith(`${prefix}/`)
  );
}

/**
 * Next.js Edge Middleware:
 * 1. Chặn cứng nhóm route (demo) trên production/mặc định (chỉ mở khi NEXT_PUBLIC_ENABLE_DEMO_ROUTES=true).
 * 2. Bảo vệ Route theo RBAC (khi NEXT_PUBLIC_ENABLE_ROUTE_GUARD=true).
 * Lưu ý: Đây là lớp bảo vệ điều hướng UX; Backend Spring Security (@PreAuthorize + JWT)
 * luôn là lớp kiểm tra quyền thực sự.
 */
export function middleware(request: NextRequest) {
  const { pathname } = request.nextUrl;

  // Bỏ qua static assets và API routes
  if (
    pathname.startsWith('/_next') ||
    pathname.startsWith('/api') ||
    pathname.includes('.')
  ) {
    return NextResponse.next();
  }

  // Luôn chặn các route (demo) chứa dữ liệu mock trừ khi được bật tường minh cho dev
  if (
    process.env.NEXT_PUBLIC_ENABLE_DEMO_ROUTES !== 'true' &&
    isDemoRoutePath(pathname)
  ) {
    return NextResponse.rewrite(new URL('/not-found', request.url));
  }

  if (process.env.NEXT_PUBLIC_ENABLE_ROUTE_GUARD !== 'true') {
    return NextResponse.next();
  }

  const role = request.cookies.get('ros_role')?.value ?? null;
  const isKds = request.cookies.get('ros_kds')?.value === '1';

  if (!canAccessRoute(pathname, role, isKds)) {
    // Đã đăng nhập nhưng không đủ quyền -> cho đi tiếp để RoleGuard hiển thị màn hình 403 (không chớp qua /login)
    if (role || isKds) {
      return NextResponse.next();
    }
    const target = pathname.startsWith('/kds') ? '/kds/login' : '/login';
    const loginUrl = new URL(target, request.url);
    loginUrl.searchParams.set('from', pathname);
    return NextResponse.redirect(loginUrl);
  }

  return NextResponse.next();
}

export const config = {
  matcher: ['/((?!_next/static|_next/image|favicon.ico).*)'],
};
