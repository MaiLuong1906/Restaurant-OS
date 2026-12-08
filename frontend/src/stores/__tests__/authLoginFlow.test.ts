import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { useAuthStore } from '../useAuthStore';
import { authService } from '../../lib/auth-service';
import { ApiError } from '../../lib/api-client';

function createMemoryStorage(): Storage {
  const store = new Map<string, string>();
  return {
    get length() {
      return store.size;
    },
    clear() {
      store.clear();
    },
    getItem(key: string) {
      return store.has(key) ? store.get(key)! : null;
    },
    key(index: number) {
      return Array.from(store.keys())[index] ?? null;
    },
    removeItem(key: string) {
      store.delete(key);
    },
    setItem(key: string, value: string) {
      store.set(key, String(value));
    },
  };
}

describe('Auth Login End-to-End Verification (Scenarios 2-7 in live mode)', () => {
  const originalAuthMode = process.env.NEXT_PUBLIC_AUTH_MODE;
  let localStorageMock: Storage;
  let sessionStorageMock: Storage;
  let cookieHistory: string[];

  beforeEach(() => {
    process.env.NEXT_PUBLIC_AUTH_MODE = 'live';
    localStorageMock = createMemoryStorage();
    sessionStorageMock = createMemoryStorage();
    cookieHistory = [];

    vi.stubGlobal('window', {
      localStorage: localStorageMock,
      sessionStorage: sessionStorageMock,
    });
    vi.stubGlobal('document', {
      get cookie() {
        return cookieHistory[cookieHistory.length - 1] ?? '';
      },
      set cookie(val: string) {
        cookieHistory.push(val);
      },
    });

    useAuthStore.getState().clearAuth();
    cookieHistory = [];
  });

  afterEach(() => {
    process.env.NEXT_PUBLIC_AUTH_MODE = originalAuthMode;
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('Kịch bản 2: Sau đăng nhập, hasHydrated = true và fetchCurrentSession() gọi GET /api/v1/auth/me đồng bộ quyền', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch');

    // 1. Login
    fetchSpy.mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          success: true,
          data: {
            accessToken: 'live-owner-jwt',
            tokenType: 'Bearer',
            expiresIn: 28800,
            user: {
              id: 'u-owner',
              fullName: 'Nguyễn Văn Chủ',
              phone: '0901234567',
              username: 'owner',
              roleCode: 'OWNER',
              isActive: true,
            },
            permissions: ['REPORT:OPERATIONS_KPI:VIEW'],
          },
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      ),
    );

    await authService.loginStaff({ identifier: 'owner', password: 'admin123' });
    expect(useAuthStore.getState().hasHydrated).toBe(true);
    expect(useAuthStore.getState().isStaffAuthenticated).toBe(true);

    // 2. Đồng bộ /auth/me (giả lập sau F5)
    fetchSpy.mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          success: true,
          data: {
            accessToken: null,
            tokenType: 'Bearer',
            expiresIn: 0,
            user: {
              id: 'u-owner',
              fullName: 'Nguyễn Văn Chủ (Synced)',
              phone: '0901234567',
              username: 'owner',
              roleCode: 'OWNER',
              isActive: true,
            },
            permissions: ['REPORT:OPERATIONS_KPI:VIEW', 'INVENTORY:STOCK:VIEW'],
          },
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      ),
    );

    await authService.fetchCurrentSession();

    const [meUrl, meInit] = fetchSpy.mock.calls[1];
    expect(String(meUrl)).toMatch(/\/auth\/me$/);
    expect((meInit?.headers as Record<string, string>)['Authorization']).toBe(
      'Bearer live-owner-jwt',
    );
    expect(useAuthStore.getState().staffUser?.fullName).toBe('Nguyễn Văn Chủ (Synced)');
    expect(useAuthStore.getState().permissions).toContain('INVENTORY:STOCK:VIEW');
  });

  it('Kịch bản 3: rememberMe=false lưu vào sessionStorage (session cookie), rememberMe=true lưu vào localStorage (cookie có Max-Age)', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch');
    const mockLoginResponse = () =>
      new Response(
        JSON.stringify({
          success: true,
          data: {
            accessToken: 'jwt-remember-test',
            tokenType: 'Bearer',
            expiresIn: 28800,
            user: {
              id: 'u-owner',
              fullName: 'Nguyễn Văn Chủ',
              phone: '0901234567',
              username: 'owner',
              roleCode: 'OWNER',
              isActive: true,
            },
            permissions: ['REPORT:OPERATIONS_KPI:VIEW'],
          },
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      );

    // 3a. Tắt rememberMe
    fetchSpy.mockResolvedValueOnce(mockLoginResponse());
    await authService.loginStaff({
      identifier: 'owner',
      password: 'admin123',
      rememberMe: false,
    });

    expect(sessionStorageMock.getItem('ros-auth-session')).toContain('jwt-remember-test');
    expect(localStorageMock.getItem('ros-auth-session')).toBeNull();
    const roleCookieNoRemember = cookieHistory.find((c) => c.startsWith('ros_role=OWNER'));
    expect(roleCookieNoRemember).toBeDefined();
    expect(roleCookieNoRemember).not.toContain('Max-Age=');

    // 3b. Đăng xuất -> Bật rememberMe
    authService.logoutStaff();
    cookieHistory = [];
    fetchSpy.mockResolvedValueOnce(mockLoginResponse());
    await authService.loginStaff({
      identifier: 'owner',
      password: 'admin123',
      rememberMe: true,
    });

    expect(localStorageMock.getItem('ros-auth-session')).toContain('jwt-remember-test');
    expect(sessionStorageMock.getItem('ros-auth-session')).toBeNull();
    const roleCookieWithRemember = cookieHistory.find((c) => c.startsWith('ros_role=OWNER'));
    expect(roleCookieWithRemember).toContain('Max-Age=28800');
  });

  it('Kịch bản 4: Chuẩn hóa SĐT có khoảng trắng "0901 234 567" -> gửi "0901234567" lên Backend', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          success: true,
          data: {
            accessToken: 'jwt-phone',
            tokenType: 'Bearer',
            expiresIn: 28800,
            user: {
              id: 'u-waiter',
              fullName: 'Nhân Viên Bàn',
              phone: '0901234567',
              username: 'waiter1',
              roleCode: 'WAITER',
              isActive: true,
            },
            permissions: ['ORDER:CREATE_APPEND:EXECUTE'],
          },
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      ),
    );

    await authService.loginStaff({
      identifier: '0901 234 567',
      password: 'secret123',
    });

    const [, init] = fetchSpy.mock.calls[0];
    expect(JSON.parse(String(init?.body))).toEqual({
      identifier: '0901234567',
      password: 'secret123',
    });
  });

  it('Kịch bản 5: Phân biệt rõ HTTP 429 (khóa brute-force) và NETWORK_ERROR (tắt Backend)', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch');

    // 5a. Backend trả 429 Too Many Requests
    fetchSpy.mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          success: false,
          error: {
            code: 'TOO_MANY_REQUESTS',
            message: 'Tài khoản tạm khóa do đăng nhập sai quá nhiều lần. Vui lòng thử lại sau 299 giây.',
          },
        }),
        { status: 429, headers: { 'Content-Type': 'application/json' } },
      ),
    );

    try {
      await authService.loginStaff({ identifier: 'manager', password: 'wrong' });
      expect.unreachable('Phải ném lỗi 429');
    } catch (err) {
      expect(err).toBeInstanceOf(ApiError);
      expect((err as ApiError).status).toBe(429);
      expect((err as ApiError).message).toContain('299 giây');
    }

    // 5b. Backend tắt -> fetch reject TypeError
    fetchSpy.mockRejectedValueOnce(new TypeError('Failed to fetch'));

    try {
      await authService.loginStaff({ identifier: 'manager', password: 'admin123' });
      expect.unreachable('Phải ném lỗi NETWORK_ERROR');
    } catch (err) {
      expect(err).toBeInstanceOf(ApiError);
      expect((err as ApiError).code).toBe('NETWORK_ERROR');
      expect((err as ApiError).status).toBe(0);
    }
  });

  it('Kịch bản 6: KDS PIN hỗ trợ cả 4 số (1234) và 6 số (123456) ở live mode', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch');

    for (const pin of ['1234', '123456']) {
      fetchSpy.mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            success: true,
            data: {
              accessToken: `kds-jwt-${pin}`,
              tabletId: 'tablet-main-kitchen',
              authenticatedAt: new Date().toISOString(),
              expiresAt: new Date(Date.now() + 43200_000).toISOString(),
              permissions: ['KDS:QUEUE:VIEW', 'KDS:COOKING_STATUS:UPDATE'],
            },
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        ),
      );

      const session = await authService.authKdsPin({ pin });
      expect(session.token).toBe(`kds-jwt-${pin}`);
      expect(useAuthStore.getState().isKdsSessionValid()).toBe(true);
    }
  });

  it('Kịch bản 7: Nhập sai Manager PIN (401 từ /auth/verify-manager-pin) KHÔNG xóa phiên đang đăng nhập', async () => {
    useAuthStore.getState().setStaffSession({
      token: 'active-owner-jwt',
      expiresIn: 28800,
      user: {
        id: 'u-owner',
        fullName: 'Nguyễn Văn Chủ',
        phoneNumber: '0901234567',
        role: 'OWNER',
        isActive: true,
      },
    });

    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          success: false,
          error: {
            code: 'UNAUTHORIZED',
            message: 'Mã PIN Quản lý không đúng hoặc không có thẩm quyền phê duyệt',
          },
        }),
        { status: 401, headers: { 'Content-Type': 'application/json' } },
      ),
    );

    await expect(
      authService.verifyManagerPin({ pin: '0000' }),
    ).rejects.toThrow('Mã PIN Quản lý không đúng');

    expect(useAuthStore.getState().isStaffAuthenticated).toBe(true);
    expect(useAuthStore.getState().staffToken).toBe('active-owner-jwt');
    expect(useAuthStore.getState().staffUser?.fullName).toBe('Nguyễn Văn Chủ');
  });
});
