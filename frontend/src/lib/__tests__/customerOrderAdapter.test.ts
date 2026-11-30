import { describe, it, expect } from 'vitest';
import {
  mapBackendStatusToItemStatus,
  syncOrderResponseToBatches,
  getEtaText,
} from '../customerOrderAdapter';
import type { CustomerOrderResponse } from '../../services/customerMenuService';
import type { PlacedBatch } from '../customer-menu-data';

describe('customerOrderAdapter Test Suite', () => {
  describe('mapBackendStatusToItemStatus', () => {
    it('ánh xạ chính xác các trạng thái từ Backend sang Frontend', () => {
      expect(mapBackendStatusToItemStatus('WAITING')).toBe('WAITING');
      expect(mapBackendStatusToItemStatus('COOKING')).toBe('WAITING');
      expect(mapBackendStatusToItemStatus('READY')).toBe('READY');
      expect(mapBackendStatusToItemStatus('SERVED')).toBe('SERVED');
      expect(mapBackendStatusToItemStatus('CANCELLED')).toBe('REJECTED');
      expect(mapBackendStatusToItemStatus('REJECTED')).toBe('REJECTED');
      expect(mapBackendStatusToItemStatus(null)).toBe('WAITING');
      expect(mapBackendStatusToItemStatus('')).toBe('WAITING');
    });
  });

  describe('getEtaText', () => {
    it('hiển thị thông báo không bịa số phút khi không có slaDeadline', () => {
      expect(getEtaText('WAITING')).toBe('Bếp đang chế biến');
      expect(getEtaText('WAITING', null)).toBe('Bếp đang chế biến');
    });

    it('tính thời gian dự kiến từ slaDeadline khi có dữ liệu', () => {
      const futureDeadline = new Date(Date.now() + 10 * 60_000).toISOString();
      expect(getEtaText('WAITING', futureDeadline)).toBe('Dự kiến: ~10 phút');
    });

    it('hiển thị đúng trạng thái READY và SERVED', () => {
      expect(getEtaText('READY')).toBe('Bếp nấu xong · Đang mang ra');
      expect(getEtaText('SERVED')).toBe('Đã phục vụ tại bàn');
    });
  });

  describe('syncOrderResponseToBatches', () => {
    it('trả về mảng rỗng nếu order null hoặc không có items', () => {
      expect(syncOrderResponseToBatches(null)).toEqual([]);
      expect(syncOrderResponseToBatches(undefined)).toEqual([]);
      expect(
        syncOrderResponseToBatches({
          id: 'ord-1',
          tableId: 'tbl-1',
          orderCode: 'ORD-001',
          status: 'PLACED',
          totalAmount: 0,
          createdAt: new Date().toISOString(),
          items: [],
        })
      ).toEqual([]);
    });

    it('chuyển đổi đơn hàng 1 mẻ duy nhất và tính đúng thông tin hiển thị', () => {
      const mockOrder: CustomerOrderResponse = {
        id: '00000000-0000-0000-0000-000000000001',
        tableId: '11111111-1111-1111-1111-111111111111',
        orderCode: 'ORD-1001',
        status: 'PLACED',
        totalAmount: 150000,
        createdAt: '2026-11-30T10:00:00.000Z',
        items: [
          {
            id: 'item-1',
            dishId: 'dish-1',
            dishNameSnapshot: 'Phở Bò Tái Lăn',
            quantity: 2,
            unitPrice: 75000,
            status: 'WAITING',
            notes: 'Ít hành, nước trong',
            portionNameSnapshot: 'Tô Lớn',
            createdAt: '2026-11-30T10:00:05.000Z',
          },
        ],
      };

      const batches = syncOrderResponseToBatches(mockOrder);
      expect(batches.length).toBe(1);
      const batch = batches[0];
      expect(batch.batchNumber).toBe(1);
      expect(batch.isCompleted).toBe(false);
      expect(batch.items.length).toBe(1);

      const item = batch.items[0];
      expect(item.dishName).toBe('Phở Bò Tái Lăn');
      expect(item.quantity).toBe(2);
      expect(item.unitPrice).toBe(75000);
      expect(item.status).toBe('WAITING');
      expect(item.unitLabel).toBe('2 phần');
      expect(item.description).toBe('Ít hành, nước trong');
      expect(item.etaText).toContain('chế biến');
    });

    it('gom nhóm các món theo lượt gửi (cách nhau > 3s) thành các mẻ riêng biệt', () => {
      const mockOrder: CustomerOrderResponse = {
        id: 'ord-multi',
        tableId: 'tbl-multi',
        orderCode: 'ORD-2002',
        status: 'PLACED',
        totalAmount: 250000,
        createdAt: '2026-11-30T10:00:00.000Z',
        items: [
          {
            id: 'item-batch-1',
            dishId: 'dish-1',
            dishNameSnapshot: 'Nem Rán Phố Cổ',
            quantity: 1,
            unitPrice: 50000,
            status: 'SERVED',
            createdAt: '2026-11-30T10:00:00.000Z',
          },
          {
            id: 'item-batch-2',
            dishId: 'dish-2',
            dishNameSnapshot: 'Lẩu Riêu Cua',
            quantity: 1,
            unitPrice: 200000,
            status: 'WAITING',
            createdAt: '2026-11-30T10:01:00.000Z', // 60s sau (đợt gọi món tiếp theo)
          },
        ],
      };

      const batches = syncOrderResponseToBatches(mockOrder);
      expect(batches.length).toBe(2);
      // Mẻ mới nhất (Đợt 2) nằm ở index 0
      expect(batches[0].batchNumber).toBe(2);
      expect(batches[0].isCompleted).toBe(false);
      expect(batches[0].items[0].dishName).toBe('Lẩu Riêu Cua');

      // Mẻ đầu tiên (Đợt 1) nằm ở index 1 và đã hoàn tất (SERVED)
      expect(batches[1].batchNumber).toBe(1);
      expect(batches[1].isCompleted).toBe(true);
      expect(batches[1].items[0].dishName).toBe('Nem Rán Phố Cổ');
    });

    it('giữ lại ảnh imageUrl từ existingBatches nếu món đã tải trước đó', () => {
      const existing: PlacedBatch[] = [
        {
          id: 'prev-batch',
          batchNumber: 1,
          title: 'Đợt 1',
          submittedAt: '10:00',
          isCompleted: false,
          items: [
            {
              id: 'item-1',
              dishId: 'dish-pho-bo',
              dishName: 'Phở Bò',
              description: 'Ngon',
              imageUrl: 'https://cdn.example.com/pho.jpg',
              unitLabel: '1 phần',
              quantity: 1,
              unitPrice: 60000,
              status: 'WAITING',
            },
          ],
        },
      ];

      const mockOrder: CustomerOrderResponse = {
        id: 'ord-update',
        tableId: 'tbl-1',
        orderCode: 'ORD-3003',
        status: 'PLACED',
        totalAmount: 60000,
        createdAt: '2026-11-30T10:00:00.000Z',
        items: [
          {
            id: 'item-1',
            dishId: 'dish-pho-bo',
            dishNameSnapshot: 'Phở Bò',
            quantity: 1,
            unitPrice: 60000,
            status: 'READY',
            createdAt: '2026-11-30T10:00:00.000Z',
          },
        ],
      };

      const batches = syncOrderResponseToBatches(mockOrder, existing);
      expect(batches[0].items[0].imageUrl).toBe('https://cdn.example.com/pho.jpg');
      expect(batches[0].items[0].status).toBe('READY');
      expect(batches[0].items[0].etaText).toBe('Bếp nấu xong · Đang mang ra');
    });

    it('ưu tiên imageUrl từ dishImageMap hoặc item.imageUrl nếu existingBatches rỗng', () => {
      const mockOrder: CustomerOrderResponse = {
        id: 'ord-catalog',
        tableId: 'tbl-1',
        orderCode: 'ORD-4004',
        status: 'PLACED',
        totalAmount: 600000,
        createdAt: '2026-11-30T10:00:00.000Z',
        items: [
          {
            id: 'item-combo',
            dishId: 'combo-1',
            dishNameSnapshot: 'Set Combo Nướng',
            quantity: 1,
            unitPrice: 600000,
            status: 'WAITING',
            createdAt: '2026-11-30T10:00:00.000Z',
            imageUrl: 'https://cdn.example.com/combo.jpg',
          },
          {
            id: 'item-tra',
            dishId: 'dish-tra',
            dishNameSnapshot: 'Trà Sen Vàng',
            quantity: 2,
            unitPrice: 35000,
            status: 'WAITING',
            createdAt: '2026-11-30T10:00:00.000Z',
          },
        ],
      };

      const dishImageMap = {
        'dish-tra': 'https://cdn.example.com/tra-sen.jpg',
      };

      const batches = syncOrderResponseToBatches(mockOrder, [], dishImageMap);
      expect(batches[0].items[0].imageUrl).toBe('https://cdn.example.com/combo.jpg');
      expect(batches[0].items[1].imageUrl).toBe('https://cdn.example.com/tra-sen.jpg');
      expect(batches[0].items[0].unitPrice).toBe(600000);
    });
  });
});
