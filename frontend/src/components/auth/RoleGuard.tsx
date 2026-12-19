'use client';

import * as React from 'react';
import Link from 'next/link';
import { usePathname, useRouter } from 'next/navigation';
import { ShieldAlert, Lock, Loader2 } from 'lucide-react';
import { useAuthStore } from '@/stores/useAuthStore';
import { authService } from '@/lib/auth-service';
import { canAccessRoute, type PermissionCode } from '@/lib/rbac';
import { homeHrefForRole } from '@/app/login/login-helpers';

interface RoleGuardProps {
  requiredPermissions?: readonly PermissionCode[];
  allowKdsSession?: boolean;
  loginHref?: string;
  children: React.ReactNode;
}

/**
 * Client-side Route Guard đồng bộ với RBAC Backend.
 * - Đợi Zustand persist hydrate xong trước khi redirect để tránh F5 bị đá về /login.
 * - Đồng bộ lại phiên hiện hành qua GET /api/v1/auth/me một lần khi vào khu vực bảo vệ.
 * - Tự động kiểm tra quyền chi tiết theo từng route (pathname) qua canAccessRoute().
 */
export function RoleGuard({
  requiredPermissions = [],
  allowKdsSession = false,
  loginHref = '/login',
  children,
}: RoleGuardProps) {
  const pathname = usePathname();
  const router = useRouter();
  const hasHydratedStore = useAuthStore((s) => s.hasHydrated);
  const setHasHydrated = useAuthStore((s) => s.setHasHydrated);
  const staffToken = useAuthStore((s) => s.staffToken);
  const staffUser = useAuthStore((s) => s.staffUser);
  const permissions = useAuthStore((s) => s.permissions);
  const isStaffAuthenticated = useAuthStore((s) => s.isStaffAuthenticated);
  const isKdsSessionValid = useAuthStore((s) => s.isKdsSessionValid);
  const hasAnyPermission = useAuthStore((s) => s.hasAnyPermission);

  const [mounted, setMounted] = React.useState(false);

  React.useEffect(() => {
    setMounted(true);
    if (useAuthStore.getState().hasHydrated) {
      return;
    }
    const unsub = useAuthStore.persist.onFinishHydration(() => {
      setHasHydrated(true);
    });
    // Chủ động rehydrate lại từ browser storage nếu store chưa thực sự hydrate trên client
    void useAuthStore.persist.rehydrate();
    return unsub;
  }, [setHasHydrated]);

  const hasHydrated = mounted && hasHydratedStore;

  const strictGuard = process.env.NEXT_PUBLIC_ENABLE_ROUTE_GUARD === 'true';
  const kdsValid = allowKdsSession && isKdsSessionValid();
  const isLoggedIn = isStaffAuthenticated || kdsValid;

  const syncedTokenRef = React.useRef<string | null>(null);

  // Đồng bộ lại thông tin user & permissions từ Backend (/auth/me) 1 lần cho mỗi staffToken
  React.useEffect(() => {
    if (!hasHydrated || !isStaffAuthenticated || !staffToken) return;
    if (syncedTokenRef.current === staffToken) return;
    syncedTokenRef.current = staffToken;
    authService.fetchCurrentSession().catch(() => {
      // Lỗi 401 đã được api-client tự động clearAuth(); lỗi mạng giữ phiên hiện tại
    });
  }, [hasHydrated, isStaffAuthenticated, staffToken]);

  React.useEffect(() => {
    if (!hasHydrated) return;
    if (!isLoggedIn && strictGuard && typeof window !== 'undefined') {
      router.replace(`${loginHref}?from=${encodeURIComponent(pathname)}`);
    }
  }, [hasHydrated, isLoggedIn, strictGuard, loginHref, pathname, router]);

  if (!hasHydrated) {
    return (
      <div className="min-h-[60vh] flex items-center justify-center p-6">
        <div className="flex items-center gap-2 text-sm text-ops-muted">
          <Loader2 className="w-4 h-4 animate-spin" />
          <span>Đang kiểm tra phiên đăng nhập…</span>
        </div>
      </div>
    );
  }

  if (!isLoggedIn) {
    if (!strictGuard) {
      return <>{children}</>;
    }

    return (
      <div className="min-h-[60vh] flex items-center justify-center p-6">
        <div className="max-w-md w-full bg-white border border-ops-border rounded-2xl p-6 text-center space-y-4 shadow-sm">
          <div className="w-12 h-12 rounded-full bg-amber-50 text-amber-700 flex items-center justify-center mx-auto">
            <Lock className="w-6 h-6" />
          </div>
          <div className="space-y-1">
            <h2 className="text-lg font-bold text-ops-ink">Yêu cầu đăng nhập</h2>
            <p className="text-xs text-ops-muted">
              Vui lòng đăng nhập tài khoản nhân sự để truy cập khu vực vận hành này.
            </p>
          </div>
          <Link
            href={`${loginHref}?from=${encodeURIComponent(pathname)}`}
            className="inline-flex items-center justify-center px-5 py-2.5 bg-ops-brand text-white text-xs font-bold uppercase tracking-wider rounded-lg hover:bg-ops-brand-dark transition-colors"
          >
            Đi tới trang đăng nhập
          </Link>
        </div>
      </div>
    );
  }

  const allowedByRoute = canAccessRoute(
    pathname,
    staffUser?.role ?? null,
    kdsValid,
    permissions,
  );
  const allowedByProps =
    requiredPermissions.length === 0 || hasAnyPermission(requiredPermissions);

  if (!allowedByRoute || !allowedByProps) {
    return (
      <div className="min-h-[60vh] flex items-center justify-center p-6">
        <div className="max-w-md w-full bg-white border border-rose-200 rounded-2xl p-6 text-center space-y-4 shadow-sm">
          <div className="w-12 h-12 rounded-full bg-rose-50 text-rose-700 flex items-center justify-center mx-auto">
            <ShieldAlert className="w-6 h-6" />
          </div>
          <div className="space-y-1">
            <h2 className="text-lg font-bold text-rose-800">403 — Không có quyền truy cập</h2>
            <p className="text-xs text-ops-muted">
              Vai trò hiện tại của bạn không được cấp quyền sử dụng chức năng này. Vui lòng liên hệ Quản lý hoặc Chủ nhà hàng.
            </p>
          </div>
          <Link
            href={staffUser ? homeHrefForRole(staffUser.role) : kdsValid ? '/kds' : '/login'}
            className="inline-flex items-center justify-center px-5 py-2.5 bg-ops-brand text-white text-xs font-bold uppercase tracking-wider rounded-lg hover:bg-ops-brand-dark transition-colors"
          >
            Quay về Trang chủ
          </Link>
        </div>
      </div>
    );
  }

  return <>{children}</>;
}
