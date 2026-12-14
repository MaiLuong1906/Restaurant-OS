import { create } from 'zustand';
import { persist, createJSONStorage, type StateStorage } from 'zustand/middleware';
import { StaffUser, LoginResponse } from '@/types';
import {
  getPermissionsForRole,
  hasAnyPermission as checkAnyPermission,
  hasPermission as checkPermission,
  KDS_TABLET_PERMISSIONS,
  PermissionCode,
} from '../lib/rbac';

// SECURITY: PIN/JWT are only authoritatively verified on the server.
// Client-side checks are UX only; Backend Spring Security (@PreAuthorize + JWT) is authoritative.

const REMEMBER_ME_STORAGE_KEY = 'ros-auth-remember';

export interface KdsSession {
  token: string;
  tabletId?: string;
  authenticatedAt: string;
  expiresAt?: string;
  permissions?: string[];
}

interface SetStaffSessionOptions {
  rememberMe?: boolean;
}

interface AuthState {
  // Hydration flag để RoleGuard không redirect nhầm về /login trước khi rehydrate xong
  hasHydrated: boolean;

  // B1 Staff session
  staffToken: string | null;
  staffUser: StaffUser | null;
  staffExpiresAt: string | null;
  rememberMe: boolean;
  permissions: string[];
  isStaffAuthenticated: boolean;

  // A1 Shared Tablet KDS session
  kdsSession: KdsSession | null;
  isKdsAuthenticated: boolean;

  // Actions
  setHasHydrated: (hydrated: boolean) => void;
  setStaffSession: (
    response: LoginResponse & { permissions?: string[] },
    options?: SetStaffSessionOptions,
  ) => void;
  updateStaffSessionInfo: (user: StaffUser, permissions: string[]) => void;
  setKdsSession: (session: KdsSession) => void;
  clearStaffSession: () => void;
  clearKdsSession: () => void;
  clearAuth: () => void;

  // Selectors
  getAccessToken: () => string | null;
  isKdsSessionValid: () => boolean;
  hasPermission: (permission: PermissionCode) => boolean;
  hasAnyPermission: (permissions: readonly PermissionCode[]) => boolean;
}

export function isIsoExpired(expiresAt?: string | null): boolean {
  if (!expiresAt) return false;
  const parsed = Date.parse(expiresAt);
  if (Number.isNaN(parsed)) return false;
  return parsed <= Date.now();
}

function getRememberPreference(): boolean {
  if (typeof window === 'undefined') return false;
  try {
    return window.localStorage.getItem(REMEMBER_ME_STORAGE_KEY) === '1';
  } catch {
    return false;
  }
}

function setRememberPreference(remember: boolean) {
  if (typeof window === 'undefined') return;
  try {
    if (remember) {
      window.localStorage.setItem(REMEMBER_ME_STORAGE_KEY, '1');
    } else {
      window.localStorage.removeItem(REMEMBER_ME_STORAGE_KEY);
    }
  } catch {
    // Ignore storage quota/privacy mode errors
  }
}

const adaptiveAuthStorage: StateStorage = {
  getItem: (name: string): string | null => {
    if (typeof window === 'undefined') return null;
    try {
      const fromLocal = window.localStorage.getItem(name);
      if (fromLocal) return fromLocal;
      return window.sessionStorage.getItem(name);
    } catch {
      return null;
    }
  },
  setItem: (name: string, value: string): void => {
    if (typeof window === 'undefined') return;
    try {
      if (getRememberPreference()) {
        window.localStorage.setItem(name, value);
        window.sessionStorage.removeItem(name);
      } else {
        window.sessionStorage.setItem(name, value);
        window.localStorage.removeItem(name);
      }
    } catch {
      // Ignore storage errors
    }
  },
  removeItem: (name: string): void => {
    if (typeof window === 'undefined') return;
    try {
      window.localStorage.removeItem(name);
      window.sessionStorage.removeItem(name);
    } catch {
      // Ignore storage errors
    }
  },
};

function syncAuthCookies(role: string | null, isKds: boolean, staffMaxAgeSeconds?: number) {
  if (typeof document === 'undefined') return;
  if (role) {
    const maxAgePart =
      staffMaxAgeSeconds && staffMaxAgeSeconds > 0
        ? `; Max-Age=${Math.floor(staffMaxAgeSeconds)}`
        : '';
    document.cookie = `ros_role=${encodeURIComponent(role)}; Path=/; SameSite=Lax${maxAgePart}`;
  } else {
    document.cookie = 'ros_role=; Path=/; Max-Age=0; SameSite=Lax';
  }
  if (isKds) {
    document.cookie = 'ros_kds=1; Path=/; SameSite=Lax';
  } else {
    document.cookie = 'ros_kds=; Path=/; Max-Age=0; SameSite=Lax';
  }
}

export const useAuthStore = create<AuthState>()(
  persist(
    (set, get) => ({
      hasHydrated: false,

      staffToken: null,
      staffUser: null,
      staffExpiresAt: null,
      rememberMe: false,
      permissions: [],
      isStaffAuthenticated: false,

      kdsSession: null,
      isKdsAuthenticated: false,

      setHasHydrated: (hydrated: boolean) => set({ hasHydrated: hydrated }),

      setStaffSession: (
        response: LoginResponse & { permissions?: string[] },
        options?: SetStaffSessionOptions,
      ) => {
        const resolvedPermissions =
          response.permissions && response.permissions.length > 0
            ? response.permissions
            : [...getPermissionsForRole(response.user.role)];

        const rememberMe = Boolean(options?.rememberMe);
        setRememberPreference(rememberMe);

        const expiresIn = response.expiresIn && response.expiresIn > 0 ? response.expiresIn : undefined;
        const staffExpiresAt = expiresIn
          ? new Date(Date.now() + expiresIn * 1000).toISOString()
          : null;

        syncAuthCookies(
          response.user.role,
          get().isKdsAuthenticated,
          rememberMe ? expiresIn : undefined,
        );
        set({
          hasHydrated: true,
          staffToken: response.token,
          staffUser: response.user,
          staffExpiresAt,
          rememberMe,
          permissions: resolvedPermissions,
          isStaffAuthenticated: true,
        });
      },

      updateStaffSessionInfo: (user: StaffUser, permissions: string[]) => {
        const resolvedPermissions =
          permissions && permissions.length > 0
            ? permissions
            : [...getPermissionsForRole(user.role)];
        const state = get();
        const remainingSeconds =
          state.rememberMe && state.staffExpiresAt
            ? Math.max(0, Math.floor((Date.parse(state.staffExpiresAt) - Date.now()) / 1000))
            : undefined;
        syncAuthCookies(user.role, state.isKdsAuthenticated, remainingSeconds);
        set({
          staffUser: user,
          permissions: resolvedPermissions,
        });
      },

      setKdsSession: (session: KdsSession) => {
        const state = get();
        const remainingSeconds =
          state.rememberMe && state.staffExpiresAt
            ? Math.max(0, Math.floor((Date.parse(state.staffExpiresAt) - Date.now()) / 1000))
            : undefined;
        syncAuthCookies(state.staffUser?.role ?? null, true, remainingSeconds);
        set({
          hasHydrated: true,
          kdsSession: {
            ...session,
            permissions: session.permissions ?? [...KDS_TABLET_PERMISSIONS],
          },
          isKdsAuthenticated: true,
        });
      },

      clearStaffSession: () => {
        setRememberPreference(false);
        syncAuthCookies(null, get().isKdsAuthenticated);
        set({
          staffToken: null,
          staffUser: null,
          staffExpiresAt: null,
          rememberMe: false,
          permissions: [],
          isStaffAuthenticated: false,
        });
      },

      clearKdsSession: () => {
        const state = get();
        const remainingSeconds =
          state.rememberMe && state.staffExpiresAt
            ? Math.max(0, Math.floor((Date.parse(state.staffExpiresAt) - Date.now()) / 1000))
            : undefined;
        syncAuthCookies(state.staffUser?.role ?? null, false, remainingSeconds);
        set({
          kdsSession: null,
          isKdsAuthenticated: false,
        });
      },

      clearAuth: () => {
        setRememberPreference(false);
        syncAuthCookies(null, false);
        set({
          staffToken: null,
          staffUser: null,
          staffExpiresAt: null,
          rememberMe: false,
          permissions: [],
          isStaffAuthenticated: false,
          kdsSession: null,
          isKdsAuthenticated: false,
        });
      },

      getAccessToken: () => {
        const { staffToken, staffExpiresAt, kdsSession } = get();
        if (staffToken && !isIsoExpired(staffExpiresAt)) return staffToken;
        if (kdsSession?.token && !isIsoExpired(kdsSession.expiresAt)) return kdsSession.token;
        return null;
      },

      isKdsSessionValid: () => {
        const { isKdsAuthenticated, kdsSession } = get();
        return Boolean(isKdsAuthenticated && kdsSession?.token && !isIsoExpired(kdsSession.expiresAt));
      },

      hasPermission: (permission: PermissionCode) => {
        const { staffUser, permissions, isKdsAuthenticated, kdsSession } = get();
        if (staffUser) {
          return checkPermission(staffUser.role, permission, permissions);
        }
        if (isKdsAuthenticated && !isIsoExpired(kdsSession?.expiresAt)) {
          const kdsPerms = kdsSession?.permissions ?? KDS_TABLET_PERMISSIONS;
          return kdsPerms.includes(permission);
        }
        return false;
      },

      hasAnyPermission: (requiredPermissions: readonly PermissionCode[]) => {
        const { staffUser, permissions, isKdsAuthenticated, kdsSession } = get();
        if (staffUser) {
          return checkAnyPermission(staffUser.role, requiredPermissions, permissions);
        }
        if (isKdsAuthenticated && !isIsoExpired(kdsSession?.expiresAt)) {
          const kdsPerms = kdsSession?.permissions ?? KDS_TABLET_PERMISSIONS;
          return requiredPermissions.some((p) => kdsPerms.includes(p));
        }
        return false;
      },
    }),
    {
      name: 'ros-auth-session',
      storage: createJSONStorage(() => adaptiveAuthStorage),
      partialize: (state) => ({
        staffToken: state.staffToken,
        staffUser: state.staffUser,
        staffExpiresAt: state.staffExpiresAt,
        rememberMe: state.rememberMe,
        permissions: state.permissions,
        isStaffAuthenticated: state.isStaffAuthenticated,
        kdsSession: state.kdsSession,
        isKdsAuthenticated: state.isKdsAuthenticated,
      }),
      onRehydrateStorage: () => (state) => {
        if (!state || typeof window === 'undefined') return;
        const staffExpired = state.isStaffAuthenticated && isIsoExpired(state.staffExpiresAt);
        const kdsExpired = state.isKdsAuthenticated && isIsoExpired(state.kdsSession?.expiresAt);
        if (staffExpired) {
          state.clearStaffSession();
        }
        if (kdsExpired) {
          state.clearKdsSession();
        }
        const effectiveRole =
          !staffExpired && state.isStaffAuthenticated ? (state.staffUser?.role ?? null) : null;
        const effectiveKds = !kdsExpired && state.isKdsAuthenticated;
        const remainingSeconds =
          !staffExpired && state.rememberMe && state.staffExpiresAt
            ? Math.max(0, Math.floor((Date.parse(state.staffExpiresAt) - Date.now()) / 1000))
            : undefined;
        syncAuthCookies(effectiveRole, effectiveKds, remainingSeconds);
        state.setHasHydrated(true);
      },
    },
  ),
);
