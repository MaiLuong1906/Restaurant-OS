import { describe, expect, it, beforeEach } from 'vitest';
import { evaluateQrTableAccess } from '../qrTableAccess';
import { useCartStore } from '../../stores/useCartStore';

describe('evaluateQrTableAccess — Chặn quét QR bàn chưa mở / nhạy cảm (Fail-closed)', () => {
  it('Chỉ cho phép truy cập gọi món khi bàn đang ở trạng thái SERVING (không phân biệt hoa/thường)', () => {
    expect(evaluateQrTableAccess('SERVING')).toEqual({
      allowed: true,
      normalizedStatus: 'SERVING',
      errorMessage: null,
    });
    expect(evaluateQrTableAccess(' serving ')).toEqual({
      allowed: true,
      normalizedStatus: 'SERVING',
      errorMessage: null,
    });
  });

  it('Chặn bàn trống (VACANT) và báo liên hệ nhân viên mở bàn', () => {
    const res = evaluateQrTableAccess('VACANT');
    expect(res.allowed).toBe(false);
    expect(res.normalizedStatus).toBe('VACANT');
    expect(res.errorMessage).toContain('Bàn chưa được mở');
  });

  it('Chặn bàn đặt trước chưa check-in (RESERVED)', () => {
    const res = evaluateQrTableAccess('RESERVED');
    expect(res.allowed).toBe(false);
    expect(res.normalizedStatus).toBe('RESERVED');
    expect(res.errorMessage).toContain('đặt trước');
  });

  it('Chặn bàn đang dọn dẹp (CLEANING)', () => {
    const res = evaluateQrTableAccess('CLEANING');
    expect(res.allowed).toBe(false);
    expect(res.normalizedStatus).toBe('CLEANING');
    expect(res.errorMessage).toContain('dọn dẹp');
  });

  it('Chặn bàn đang khóa thanh toán (BILLING)', () => {
    const res = evaluateQrTableAccess('BILLING');
    expect(res.allowed).toBe(false);
    expect(res.normalizedStatus).toBe('BILLING');
    expect(res.errorMessage).toContain('thanh toán');
  });

  it('Fail-closed: chặn cả khi status null/undefined/rỗng hoặc trạng thái lạ chưa định nghĩa', () => {
    expect(evaluateQrTableAccess(null).allowed).toBe(false);
    expect(evaluateQrTableAccess(undefined).allowed).toBe(false);
    expect(evaluateQrTableAccess('   ').allowed).toBe(false);
    expect(evaluateQrTableAccess('MAINTENANCE').allowed).toBe(false);
  });
});

describe('useCartStore — Xóa sạch token bàn cũ khi quét phải bàn bị chặn', () => {
  beforeEach(() => {
    useCartStore.getState().setTable('table-old', 'Bàn 01', 'secret-token-01', 'order-01');
    useCartStore.getState().setTableSession({
      isHost: true,
      sessionPin: '7615',
      pinVerified: true,
    });
  });

  it.each(['VACANT', 'RESERVED', 'CLEANING', 'BILLING'])(
    'Khi bàn ở trạng thái %s, xóa tableToken và session cũ để không thể bypass qua nút Xem Thực Đơn Chung',
    (blockedStatus) => {
      const access = evaluateQrTableAccess(blockedStatus);
      expect(access.allowed).toBe(false);

      // Mô phỏng đúng nhánh xử lý trong /qr/[tableId]/page.tsx
      useCartStore.getState().setTable('table-blocked', 'Bàn 02', null, null);
      useCartStore.getState().setTableSession({
        isHost: false,
        sessionPin: null,
        pinVerified: false,
      });

      const state = useCartStore.getState();
      expect(state.tableToken).toBeNull();
      expect(state.activeOrderId).toBeNull();
      expect(state.isTableHost).toBe(false);
      expect(state.sessionPin).toBeNull();
      expect(state.pinVerified).toBe(false);
    }
  );
});
