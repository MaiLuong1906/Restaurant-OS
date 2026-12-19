import { describe, it, expect, beforeEach, vi } from 'vitest';
import { useCartStore } from '../useCartStore';
import {
  customerMenuService,
  extractCooldownSecondsFromError,
} from '../../services/customerMenuService';
import * as apiClient from '../../lib/api-client';
import { formatWaiterRealtimeAlert } from '../../lib/waiterRealtimeAlerts';

describe('Cặp PR 1 — Slice 1 (Realtime Order Status) & Slice 2 (Call Staff)', () => {
  const TABLE_ID = '00000000-0000-0000-0000-000000000006';
  const ORDER_ID = '11111111-1111-4111-8111-111111111111';
  const ITEM_1_ID = '22222222-2222-4222-8222-222222222221';
  const ITEM_2_ID = '22222222-2222-4222-8222-222222222222';

  beforeEach(() => {
    vi.restoreAllMocks();
    useCartStore.getState().disconnectSharedCart();
    useCartStore.getState().clearCart();
    useCartStore.getState().clearPlacedBatches();
    useCartStore.setState({
      tableId: TABLE_ID,
      tableNumber: 'Bàn 06',
      tableToken: 'qr-token-table-6',
      isTableHost: true,
      pinVerified: true,
    });
  });

  describe('Slice 1 — applyRealtimeOrderItemStatus (<50ms STOMP sync)', () => {
    beforeEach(() => {
      useCartStore.getState().syncOrder({
        id: ORDER_ID,
        tableId: TABLE_ID,
        orderCode: 'ORD-20261202',
        status: 'PLACED',
        totalAmount: 160000,
        createdAt: '2026-12-02T07:00:00Z',
        items: [
          {
            id: ITEM_1_ID,
            dishId: '33333333-3333-4333-8333-333333333331',
            dishNameSnapshot: 'Phở Bò Tái Lăn',
            quantity: 1,
            unitPrice: 85000,
            status: 'WAITING',
            createdAt: '2026-12-02T07:00:00Z',
          },
          {
            id: ITEM_2_ID,
            dishId: '33333333-3333-4333-8333-333333333332',
            dishNameSnapshot: 'Bún Chả Hà Nội',
            quantity: 1,
            unitPrice: 75000,
            status: 'WAITING',
            createdAt: '2026-12-02T07:00:01Z',
          },
        ],
      });
    });

    it('cập nhật tức thì WAITING -> READY -> SERVED và đánh dấu batch hoàn tất khi đủ SERVED/REJECTED', () => {
      const store = useCartStore.getState();

      const r1 = store.applyRealtimeOrderItemStatus({
        type: 'ORDER_ITEM_STATUS_UPDATED',
        tableId: TABLE_ID,
        orderId: ORDER_ID,
        itemId: ITEM_1_ID,
        status: 'READY',
      });

      expect(r1).toEqual({ status: 'READY', found: true, changed: true });
      let batch = useCartStore.getState().placedBatches[0];
      expect(batch.items.find((i) => i.id === ITEM_1_ID)?.status).toBe('READY');
      expect(batch.items.find((i) => i.id === ITEM_1_ID)?.etaText).toContain(
        'Bếp nấu xong'
      );
      expect(batch.isCompleted).toBe(false);

      // Gửi trùng frame READY -> idempotent (changed = false)
      const dup = store.applyRealtimeOrderItemStatus({
        type: 'ORDER_ITEM_STATUS_UPDATED',
        tableId: TABLE_ID,
        orderId: ORDER_ID,
        itemId: ITEM_1_ID,
        status: 'READY',
      });
      expect(dup).toEqual({ status: 'READY', found: true, changed: false });

      // Món 1 -> SERVED, Món 2 -> REJECTED => batch.isCompleted = true
      const r2 = store.applyRealtimeOrderItemStatus({
        type: 'ORDER_ITEM_STATUS_UPDATED',
        tableId: TABLE_ID,
        orderId: ORDER_ID,
        itemId: ITEM_1_ID,
        status: 'SERVED',
      });
      expect(r2).toEqual({ status: 'SERVED', found: true, changed: true });

      const r3 = store.applyRealtimeOrderItemStatus({
        type: 'ORDER_ITEM_STATUS_UPDATED',
        tableId: TABLE_ID,
        orderId: ORDER_ID,
        itemId: ITEM_2_ID,
        status: 'REJECTED',
      });
      expect(r3).toEqual({ status: 'REJECTED', found: true, changed: true });

      batch = useCartStore.getState().placedBatches[0];
      expect(batch.isCompleted).toBe(true);
      expect(batch.items.find((i) => i.id === ITEM_2_ID)?.etaText).toBe(
        'Món đã hủy'
      );
      // Món 2 (75.000đ) bị REJECTED phải được trừ ngay khỏi tổng tiền & số phần hợp lệ (còn 85.000đ / 1 phần)
      expect(useCartStore.getState().activeOrderTotal).toBe(85000);
      expect(useCartStore.getState().getPlacedSubtotal()).toBe(85000);
      expect(useCartStore.getState().getPlacedItemCount()).toBe(1);
    });

    it('trả found=false nếu itemId chưa có trong local (để caller kích hoạt REST sync) hoặc khác orderId', () => {
      const store = useCartStore.getState();

      const otherOrder = store.applyRealtimeOrderItemStatus({
        type: 'ORDER_ITEM_STATUS_UPDATED',
        orderId: '99999999-9999-4999-8999-999999999999',
        itemId: ITEM_1_ID,
        status: 'READY',
      });
      expect(otherOrder.found).toBe(false);
      expect(otherOrder.changed).toBe(false);

      const missingItem = store.applyRealtimeOrderItemStatus({
        type: 'ORDER_ITEM_STATUS_UPDATED',
        orderId: ORDER_ID,
        itemId: '88888888-8888-4888-8888-888888888888',
        status: 'READY',
      });
      expect(missingItem).toEqual({
        status: 'READY',
        found: false,
        changed: false,
      });
    });
  });

  describe('Slice 2 — customerMenuService.callStaff & 429 Cooldown Extraction', () => {
    it('gửi POST /customer/tables/{tableId}/call-staff kèm X-Idempotency-Key và body chuẩn', async () => {
      const fetchSpy = vi.spyOn(apiClient, 'fetchApi').mockResolvedValueOnce({
        tableId: TABLE_ID,
        tableNumber: 'Bàn 06',
        summary: 'Thêm bát đũa, Xin ghế trẻ em',
        cooldownSecondsLeft: 60,
        requestedAt: '2026-12-02T07:10:00Z',
        message: 'Đã gửi yêu cầu hỗ trợ tới nhân viên phục vụ.',
      });

      const idemKey = '44444444-4444-4444-8444-444444444444';
      const res = await customerMenuService.callStaff(
        TABLE_ID,
        {
          tags: ['Thêm bát đũa'],
          note: 'Xin ghế trẻ em',
        },
        idemKey
      );

      expect(fetchSpy).toHaveBeenCalledWith(
        `/customer/tables/${TABLE_ID}/call-staff`,
        expect.objectContaining({
          method: 'POST',
          headers: { 'X-Idempotency-Key': idemKey },
          body: JSON.stringify({
            tags: ['Thêm bát đũa'],
            note: 'Xin ghế trẻ em',
            idempotencyKey: idemKey,
          }),
        })
      );
      expect(res.cooldownSecondsLeft).toBe(60);
      expect(res.tableNumber).toBe('Bàn 06');
    });

    it('chặn ngay khi tableId không phải UUID hợp lệ', async () => {
      await expect(
        customerMenuService.callStaff('ban-khong-hop-le', { tags: [] })
      ).rejects.toMatchObject({
        code: 'INVALID_TABLE_ID',
        status: 400,
      });
    });

    it('extractCooldownSecondsFromError bóc tách chính xác số giây từ details hoặc message 429', () => {
      const fromDetails = new apiClient.ApiError(
        'CALL_STAFF_COOLDOWN',
        'Vui lòng đợi',
        429,
        { cooldownSecondsLeft: 43 }
      );
      expect(extractCooldownSecondsFromError(fromDetails)).toBe(43);

      const fromMessage = new apiClient.ApiError(
        'CALL_STAFF_COOLDOWN',
        'Vui lòng đợi 27 giây trước khi gửi lại.',
        429
      );
      expect(extractCooldownSecondsFromError(fromMessage)).toBe(27);

      expect(extractCooldownSecondsFromError(new Error('Unknown'), 60)).toBe(60);
    });
  });

  describe('Slice 2 — formatWaiterRealtimeAlert (/topic/waiter/alerts)', () => {
    it('định dạng chuẩn thông báo CUSTOMER_CALL_STAFF kèm rung [250, 100, 250]', () => {
      const formatted = formatWaiterRealtimeAlert({
        action: 'CUSTOMER_CALL_STAFF',
        tableNumber: 'Bàn 06',
        tags: ['Thêm bát đũa', 'Châm trà đá'],
        note: 'Xin 1 ghế em bé',
      });

      expect(formatted).not.toBeNull();
      expect(formatted?.toastMessage).toBe(
        '🔔 Bàn 06 gọi hỗ trợ: Thêm bát đũa, Châm trà đá, Xin 1 ghế em bé'
      );
      expect(formatted?.vibrationPattern).toEqual([250, 100, 250]);
    });

    it('giữ nguyên tương thích cho WAITER_NUDGE_ALERT và bỏ qua action lạ', () => {
      const nudge = formatWaiterRealtimeAlert({
        action: 'WAITER_NUDGE_ALERT',
        tableNumber: '04',
        dishName: 'Phở Bò',
      });
      expect(nudge?.toastMessage).toContain('⚠️');
      expect(nudge?.toastMessage).toContain('Phở Bò');

      expect(formatWaiterRealtimeAlert({ action: 'UNKNOWN_EVENT' })).toBeNull();
    });
  });
});
