import { describe, it, expect, beforeEach, vi } from 'vitest';
import {
  useCartStore,
  normalizeCustomerPaymentMethod,
} from '../useCartStore';
import { usePosStore } from '../usePosStore';
import { customerMenuService } from '../../services/customerMenuService';
import * as apiClient from '../../lib/api-client';
import { formatWaiterRealtimeAlert } from '../../lib/waiterRealtimeAlerts';

describe('Cặp PR 2 — Slice 3 (Checkout VietQR & POS Settle) & Slice 4 (Reviews)', () => {
  const TABLE_ID = '00000000-0000-0000-0000-000000000004';
  const ORDER_ID = '11111111-1111-4111-8111-111111111111';

  beforeEach(() => {
    vi.restoreAllMocks();
    useCartStore.getState().disconnectSharedCart();
    useCartStore.getState().clearCart();
    useCartStore.getState().clearPlacedBatches();
    useCartStore.setState({
      tableId: TABLE_ID,
      tableNumber: 'Bàn 04',
      tableToken: 'token-table-04',
      lastPaidReceipt: null,
    });
  });

  describe('Slice 3 — customerMenuService.requestPayment & useCartStore.completeOrderPayment', () => {
    it('gửi POST /customer/orders/{orderId}/request-payment kèm X-Idempotency-Key và trả VietQR động', async () => {
      const spy = vi.spyOn(apiClient, 'fetchApi').mockResolvedValueOnce({
        orderId: ORDER_ID,
        orderCode: 'ORD-20261207',
        tableId: TABLE_ID,
        tableNumber: 'Bàn 04',
        tableStatus: 'BILLING',
        paymentMethod: 'VIETQR',
        subtotal: 190000,
        discountAmount: 0,
        taxAmount: 0,
        serviceCharge: 0,
        finalAmount: 190000,
        vietQrUrl: 'https://img.vietqr.io/image/MB-0000123456789-compact2.png?amount=190000',
        bankId: 'MB',
        accountNo: '0000123456789',
        accountName: 'PHO CO RESTAURANT DEMO',
        transferContent: 'BAN04 ORD-20261207',
        message: 'Đã gửi yêu cầu thanh toán tới quầy Thu ngân.',
      });

      const idemKey = '22222222-2222-4222-8222-222222222222';
      const res = await customerMenuService.requestPayment(
        ORDER_ID,
        { paymentMethod: 'VIETQR' },
        idemKey
      );

      expect(spy).toHaveBeenCalledWith(
        `/customer/orders/${ORDER_ID}/request-payment`,
        expect.objectContaining({
          method: 'POST',
          headers: { 'X-Idempotency-Key': idemKey },
          body: JSON.stringify({ paymentMethod: 'VIETQR', idempotencyKey: idemKey }),
        })
      );
      expect(res.finalAmount).toBe(190000);
      expect(res.vietQrUrl).toContain('amount=190000');
    });

    it('chặn ngay khi orderId không phải UUID hợp lệ ở requestPayment và submitReview', async () => {
      await expect(
        customerMenuService.requestPayment('not-a-uuid', { paymentMethod: 'CASH' })
      ).rejects.toMatchObject({ code: 'INVALID_ORDER_ID', status: 400 });

      await expect(
        customerMenuService.submitReview({ orderId: 'not-a-uuid', ratingStars: 5 })
      ).rejects.toMatchObject({ code: 'INVALID_ORDER_ID', status: 400 });
    });

    it('completeOrderPayment lưu biên nhận thật, dọn đơn mở nhưng giữ tableId/tableToken để gửi đánh giá UC06', () => {
      useCartStore.setState({
        activeOrderId: ORDER_ID,
        activeOrderCode: 'ORD-20261207',
        activeOrderTotal: 190000,
      });

      useCartStore.getState().completeOrderPayment({
        orderId: ORDER_ID,
        orderCode: 'ORD-20261207',
        billCode: 'BILL-999',
        finalAmount: 190000,
        paymentMethod: 'POS_CARD',
        paidAt: '2026-12-07T08:00:00Z',
      });

      const next = useCartStore.getState();
      expect(next.activeOrderId).toBeNull();
      expect(next.placedBatches).toEqual([]);
      expect(next.items).toEqual([]);
      expect(next.tableId).toBe(TABLE_ID);
      expect(next.tableToken).toBe('token-table-04');
      expect(next.lastPaidReceipt).toEqual({
        orderId: ORDER_ID,
        orderCode: 'ORD-20261207',
        billCode: 'BILL-999',
        tableNumber: 'Bàn 04',
        finalAmount: 190000,
        paymentMethod: 'pos',
        paidAt: '2026-12-07T08:00:00Z',
      });
      expect(normalizeCustomerPaymentMethod('CASH')).toBe('cash');
      expect(normalizeCustomerPaymentMethod('POS_CARD')).toBe('pos');
      expect(normalizeCustomerPaymentMethod('VIETQR')).toBe('vietqr');
    });
  });

  describe('Slice 3 — usePosStore.processCounterSettlement gọi API /pos/orders/{orderId}/settle', () => {
    it('gọi POST /pos/orders/{orderId}/settle khi bàn có activeOrderId UUID và rollback khi server trả lỗi 409', async () => {
      const fetchSpy = vi
        .spyOn(apiClient, 'fetchApi')
        .mockRejectedValueOnce(new apiClient.ApiError('ORDER_HAS_WAITING_ITEMS', 'Còn 1 món WAITING', 409));

      const tableUuid = '44444444-4444-4444-8444-444444444444';
      const orderUuid = '55555555-5555-4555-8555-555555555555';
      usePosStore.setState((state) => ({
        tables: [
          {
            id: tableUuid,
            activeOrderId: orderUuid,
            label: 'Bàn 04',
            seats: 4,
            area: 'Sảnh Tầng 1',
            status: 'OCCUPIED',
            guests: 2,
            seatedMin: 20,
            staff: 'Lê Phục Vụ',
            depositAmount: 0,
            discountAmount: 0,
            items: [
              { id: 'item-1', name: 'Phở Bò', qty: 2, unitPrice: 75000, status: 'SERVED' },
            ],
          },
          ...state.tables.filter((t) => t.id !== tableUuid),
        ],
      }));

      usePosStore.getState().processCounterSettlement({
        tableId: tableUuid,
        method: 'VIETQR',
        cashReceived: 0,
        printEscPos: false,
        openCashDrawer: false,
      });

      expect(fetchSpy).toHaveBeenCalledWith(
        `/pos/orders/${orderUuid}/settle`,
        expect.objectContaining({
          method: 'POST',
          body: expect.stringContaining('"paymentMethod":"VIETQR"'),
        })
      );

      // Chờ promise rejection rollback state
      await new Promise((r) => setTimeout(r, 0));
      const rolledBack = usePosStore.getState().tables.find((t) => t.id === tableUuid);
      expect(rolledBack?.status).toBe('OCCUPIED');
      expect(usePosStore.getState().lastActionToast).toContain('Còn 1 món WAITING');
    });
  });

  describe('Slice 4 — submitReview, getPublicReviews & Waiter Alerts', () => {
    it('gửi POST /customer/reviews kèm X-Idempotency-Key và tải GET /reviews/public', async () => {
      const spy = vi
        .spyOn(apiClient, 'fetchApi')
        .mockResolvedValueOnce({
          id: 'rev-1',
          orderId: ORDER_ID,
          ratingStars: 5,
          comment: 'Rất ngon!',
          customerName: 'Minh',
          sentimentLabel: 'POSITIVE',
          alertTriggered: false,
          createdAt: '2026-12-07T08:10:00Z',
          message: 'Cảm ơn quý khách!',
        })
        .mockResolvedValueOnce({
          averageRating: 4.8,
          totalReviews: 12,
          reviews: [
            {
              id: 'rev-1',
              ratingStars: 5,
              comment: 'Rất ngon!',
              customerName: 'Minh',
              sentimentLabel: 'POSITIVE',
              createdAt: '2026-12-07T08:10:00Z',
            },
          ],
        });

      const idemKey = '66666666-6666-4666-8666-666666666666';
      const created = await customerMenuService.submitReview(
        { orderId: ORDER_ID, ratingStars: 5, comment: 'Rất ngon!', customerName: 'Minh' },
        idemKey
      );
      expect(created.sentimentLabel).toBe('POSITIVE');
      expect(spy).toHaveBeenNthCalledWith(
        1,
        '/customer/reviews',
        expect.objectContaining({
          method: 'POST',
          headers: { 'X-Idempotency-Key': idemKey },
        })
      );

      const pub = await customerMenuService.getPublicReviews();
      expect(pub.averageRating).toBe(4.8);
      expect(pub.totalReviews).toBe(12);
      expect(spy).toHaveBeenNthCalledWith(2, '/reviews/public');
    });

    it('formatWaiterRealtimeAlert hỗ trợ CUSTOMER_REQUEST_PAYMENT và NEGATIVE_REVIEW_ALERT', () => {
      const payAlert = formatWaiterRealtimeAlert({
        action: 'CUSTOMER_REQUEST_PAYMENT',
        tableNumber: 'Bàn 04',
        paymentMethod: 'VIETQR',
      });
      expect(payAlert?.toastMessage).toContain('💳');
      expect(payAlert?.toastMessage).toContain('Bàn 04');

      const redAlert = formatWaiterRealtimeAlert({
        action: 'NEGATIVE_REVIEW_ALERT',
        tableNumber: 'Bàn 04',
        ratingStars: 1,
      });
      expect(redAlert?.toastMessage).toContain('🚨');
      expect(redAlert?.toastMessage).toContain('1 sao');
    });
  });
});
