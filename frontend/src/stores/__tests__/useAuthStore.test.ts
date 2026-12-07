import { describe, it, expect, beforeEach, vi, afterEach } from 'vitest';
import { useAuthStore } from '../useAuthStore';
import { authService } from '../../lib/auth-service';
import { fetchApi } from '../../lib/api-client';

describe('useAuthStore & authService', () => {
  beforeEach(() => {
    useAuthStore.getState().clearAuth();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('lưu staff session và trả về token qua getAccessToken()', () => {
    expect(useAuthStore.getState().isStaffAuthenticated).toBe(false);
    expect(useAuthStore.getState().getAccessToken()).toBeNull();

    useAuthStore.getState().setStaffSession({
      token: 'jwt-token-abc',
      user: {
        id: 'staff-1',
        fullName: 'Nguyễn Văn A',
        phoneNumber: '0988888888',
        role: 'STAFF',
        isActive: true,
      },
    });

    expect(useAuthStore.getState().isStaffAuthenticated).toBe(true);
    expect(useAuthStore.getState().getAccessToken()).toBe('jwt-token-abc');
  });

  it('lưu KDS PIN session không làm đè staff session', () => {
    useAuthStore.getState().setStaffSession({
      token: 'jwt-staff-token',
      user: {
        id: 'staff-1',
        fullName: 'Nguyễn Văn A',
        phoneNumber: '0988888888',
        role: 'STAFF',
        isActive: true,
      },
    });

    useAuthStore.getState().setKdsSession({
      token: 'kds-session-token',
      tabletId: 'tablet-1',
      authenticatedAt: new Date().toISOString(),
    });

    expect(useAuthStore.getState().isStaffAuthenticated).toBe(true);
    expect(useAuthStore.getState().isKdsAuthenticated).toBe(true);
    // Ưu tiên staffToken
    expect(useAuthStore.getState().getAccessToken()).toBe('jwt-staff-token');

    // Sau khi xóa staff session thì fallback về KDS token
    useAuthStore.getState().clearStaffSession();
    expect(useAuthStore.getState().isStaffAuthenticated).toBe(false);
    expect(useAuthStore.getState().getAccessToken()).toBe('kds-session-token');
  });

  it('trả về null nếu KDS session đã hết hạn (expiresAt ở quá khứ)', () => {
    useAuthStore.getState().setKdsSession({
      token: 'expired-kds-token',
      tabletId: 'tablet-1',
      authenticatedAt: new Date(Date.now() - 3600_000).toISOString(),
      expiresAt: new Date(Date.now() - 1000).toISOString(),
    });

    expect(useAuthStore.getState().isKdsSessionValid()).toBe(false);
    expect(useAuthStore.getState().getAccessToken()).toBeNull();
  });

  it('authService.loginStaff thành công với SĐT có khoảng trắng và cờ rememberMe', async () => {
    const res = await authService.loginStaff({
      phoneNumber: '0977 112 233',
      password: 'mypassword',
      rememberMe: true,
    });

    expect(res.token).toContain('mock-jwt-');
    expect(res.user.phoneNumber).toBe('0977112233');
    expect(useAuthStore.getState().isStaffAuthenticated).toBe(true);
    expect(useAuthStore.getState().rememberMe).toBe(true);
  });

  it('authService.authKdsPin kiểm tra cấu trúc PIN 4-6 số', async () => {
    await expect(authService.authKdsPin({ pin: '12' })).rejects.toThrow();
    await expect(authService.authKdsPin({ pin: 'abcd' })).rejects.toThrow();

    const session4 = await authService.authKdsPin({ pin: '8899' });
    expect(session4.token).toContain('mock-kds-');
    expect(useAuthStore.getState().isKdsAuthenticated).toBe(true);

    const session6 = await authService.authKdsPin({ pin: '123456' });
    expect(session6.token).toContain('mock-kds-');
  });

  it('fetchApi không xóa phiên khi nhận 401 từ /auth/verify-manager-pin nhưng có xóa khi 401 từ API nghiệp vụ', async () => {
    useAuthStore.getState().setStaffSession({
      token: 'active-staff-jwt',
      user: {
        id: 'cashier-1',
        fullName: 'Thu Ngân',
        phoneNumber: '0901111111',
        role: 'CASHIER',
        isActive: true,
      },
    });

    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          success: false,
          error: { code: 'UNAUTHORIZED', message: 'Sai PIN Quản lý' },
        }),
        { status: 401, headers: { 'Content-Type': 'application/json' } },
      ),
    );

    await expect(
      fetchApi('/auth/verify-manager-pin', {
        method: 'POST',
        body: JSON.stringify({ pin: '0000' }),
      }),
    ).rejects.toThrow('Sai PIN Quản lý');

    // Phiên nhân viên vẫn phải được giữ nguyên
    expect(useAuthStore.getState().isStaffAuthenticated).toBe(true);
    expect(useAuthStore.getState().staffToken).toBe('active-staff-jwt');

    // Nhưng nếu 401 từ API nghiệp vụ khác thì phải tự động clearAuth()
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          success: false,
          error: { code: 'UNAUTHORIZED', message: 'Token hết hạn' },
        }),
        { status: 401, headers: { 'Content-Type': 'application/json' } },
      ),
    );

    await expect(fetchApi('/orders/active')).rejects.toThrow('Token hết hạn');
    expect(useAuthStore.getState().isStaffAuthenticated).toBe(false);
    expect(useAuthStore.getState().staffToken).toBeNull();
  });
});
