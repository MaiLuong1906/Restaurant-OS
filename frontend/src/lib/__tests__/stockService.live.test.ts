import { describe, it, expect, vi, beforeEach } from 'vitest';

vi.mock('../api-client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../api-client')>();
  return {
    ...actual,
    fetchApi: vi.fn(),
  };
});

import { fetchApi, ApiError } from '../api-client';
import { StockService } from '../stockService';
import {
  validateCountReason,
  hasInvalidCountReasonLength,
} from '../../app/(staff)/kds/stock/stock-helpers';

const mockedFetchApi = vi.mocked(fetchApi);

describe('StockService live mode (Cases 6, 7, 8)', () => {
  let service: StockService;

  beforeEach(() => {
    vi.clearAllMocks();
    service = new StockService({ live: true });
  });

  describe('Case 6 — GET /kds/stock & GET /kds/stock/{id}', () => {
    it('calls GET /kds/stock and maps Vietnamese status and nullable BOM', async () => {
      mockedFetchApi.mockResolvedValueOnce([
        {
          id: 'dish-1',
          name: 'Phở Bò',
          portions: 20,
          manualOut: false,
          autoOut: false,
          bom: 250,
          status: 'đủ',
        },
        {
          id: 'dish-2',
          name: 'Gỏi Cuốn',
          portions: 2,
          manualOut: false,
          autoOut: false,
          bom: null,
          status: 'sắp hết',
        },
        {
          id: 'dish-3',
          name: 'Bò Lúc Lắc',
          portions: 0,
          manualOut: true,
          autoOut: true,
          bom: null,
          status: 'hết',
        },
      ]);

      const items = await service.getStockItems();

      expect(mockedFetchApi).toHaveBeenCalledTimes(1);
      expect(mockedFetchApi).toHaveBeenCalledWith('/kds/stock');
      expect(items).toHaveLength(3);
      expect(items[0]).toMatchObject({ id: 'dish-1', portions: 20, status: 'ok', bom: null });
      expect(items[1]).toMatchObject({ id: 'dish-2', portions: 2, status: 'low', bom: null });
      expect(items[2]).toMatchObject({
        id: 'dish-3',
        portions: 0,
        manualOut: true,
        autoOut: true,
        status: 'out',
      });
    });

    it('calls GET /kds/stock/{id} and maps item status', async () => {
      mockedFetchApi.mockResolvedValueOnce({
        id: 'dish-1',
        name: 'Phở Bò',
        portions: 15,
        manualOut: false,
        autoOut: false,
        bom: null,
        status: 'đủ',
      });

      const item = await service.getStockItemById('dish-1');

      expect(mockedFetchApi).toHaveBeenCalledWith('/kds/stock/dish-1');
      expect(item.status).toBe('ok');
      expect(item.portions).toBe(15);
    });

    it('propagates BE error when GET /kds/stock fails', async () => {
      mockedFetchApi.mockRejectedValueOnce(new ApiError('INTERNAL_ERROR', 'Lỗi máy chủ', 500));

      await expect(service.getStockItems()).rejects.toThrow('Lỗi máy chủ');
    });
  });

  describe('Case 7 — POST /kds/prep-batches & GET /kds/prep-batches', () => {
    it('addPortions sends POST /kds/prep-batches with {dishId, portions} and refreshes item', async () => {
      mockedFetchApi
        .mockResolvedValueOnce({
          id: 'batch-1',
          dishId: 'dish-1',
          dishName: 'Phở Bò',
          portions: 10,
          createdAt: '2026-11-29T08:00:00Z',
        })
        .mockResolvedValueOnce({
          id: 'dish-1',
          name: 'Phở Bò',
          portions: 30,
          manualOut: false,
          autoOut: false,
          bom: null,
          status: 'đủ',
        });

      const updated = await service.addPortions('dish-1', 10, undefined, undefined, 'idem-prep-1');

      expect(mockedFetchApi).toHaveBeenCalledTimes(2);
      const [postUrl, postOpts] = mockedFetchApi.mock.calls[0];
      expect(postUrl).toBe('/kds/prep-batches');
      expect(postOpts?.method).toBe('POST');
      expect((postOpts?.headers as Record<string, string>)['X-Idempotency-Key']).toBe('idem-prep-1');
      expect(JSON.parse(postOpts?.body as string)).toEqual({
        dishId: 'dish-1',
        portions: 10,
      });

      expect(mockedFetchApi.mock.calls[1][0]).toBe('/kds/stock/dish-1');
      expect(updated.portions).toBe(30);
      expect(updated.status).toBe('ok');
    });

    it('getPrepBatches calls GET /kds/prep-batches', async () => {
      mockedFetchApi.mockResolvedValueOnce([
        {
          id: 'batch-1',
          dishId: 'dish-1',
          dishName: 'Phở Bò',
          portions: 12,
          createdAt: '2026-11-29T09:00:00Z',
        },
      ]);

      const batches = await service.getPrepBatches();

      expect(mockedFetchApi).toHaveBeenCalledWith('/kds/prep-batches');
      expect(batches).toHaveLength(1);
      expect(batches[0].dishName).toBe('Phở Bò');
      expect(batches[0].portions).toBe(12);
    });

    it('propagates BE 400 error when dish has no BOM', async () => {
      mockedFetchApi.mockRejectedValueOnce(
        new ApiError('BAD_REQUEST', 'Món chưa có định mức nguyên liệu (BOM)', 400)
      );

      await expect(service.addPortions('dish-no-bom', 5)).rejects.toThrow(
        /chưa có định mức nguyên liệu/
      );
    });
  });

  describe('Case 8 — POST /kds/stock-counts & GET /kds/stock-counts', () => {
    it('recordStockCount sends POST /kds/stock-counts with frozen payload shape', async () => {
      mockedFetchApi.mockResolvedValueOnce({
        id: 'session-1',
        countedAt: '2026-11-29T22:00:00Z',
        countedBy: 'Bếp trưởng An',
        items: [
          {
            itemId: 'dish-1',
            theoreticalPortions: 10,
            actualPortions: 8,
            variance: -2,
            reason: 'Rơi đổ khi chia món',
          },
          {
            itemId: 'dish-2',
            theoreticalPortions: 5,
            actualPortions: 5,
            variance: 0,
            reason: null,
          },
        ],
      });

      const res = await service.recordStockCount(
        { 'dish-1': 8, 'dish-2': 5 },
        { 'dish-1': '  Rơi đổ khi chia món  ' },
        'Bếp trưởng An'
      );

      expect(mockedFetchApi).toHaveBeenCalledTimes(1);
      const [url, opts] = mockedFetchApi.mock.calls[0];
      expect(url).toBe('/kds/stock-counts');
      expect(opts?.method).toBe('POST');
      const headers = opts?.headers as Record<string, string>;
      expect(headers?.['X-Idempotency-Key']).toBeTruthy();
      expect(headers?.['X-Idempotency-Key'].length).toBeGreaterThan(0);
      expect(JSON.parse(opts?.body as string)).toEqual({
        items: [
          { itemId: 'dish-1', actualPortions: 8, reason: 'Rơi đổ khi chia món' },
          { itemId: 'dish-2', actualPortions: 5 },
        ],
        countedBy: 'Bếp trưởng An',
      });

      expect(res.totalDishes).toBe(2);
      expect(res.discrepanciesCount).toBe(1);
      expect(res.items[0].difference).toBe(-2);
    });

    it('blocks discrepancy reason shorter than 5 chars or longer than 200 chars before calling API', async () => {
      await expect(
        service.recordStockCount({ 'dish-1': 8 }, { 'dish-1': 'Rơi' }, 'An')
      ).rejects.toThrow(/5 đến 200 ký tự/);

      await expect(
        service.recordStockCount({ 'dish-1': 8 }, { 'dish-1': 'a'.repeat(201) }, 'An')
      ).rejects.toThrow(/5 đến 200 ký tự/);

      expect(mockedFetchApi).not.toHaveBeenCalled();

      expect(validateCountReason('1234')).not.toBeNull();
      expect(validateCountReason('a'.repeat(201))).not.toBeNull();
      expect(validateCountReason('Rơi đổ 2 phần')).toBeNull();
      expect(
        hasInvalidCountReasonLength([
          { dishId: '1', dishName: 'A', systemPortions: 5, countedPortions: 4, diff: -1, reason: '1234' },
        ])
      ).toBe(true);
    });

    it('getStockCounts calls GET /kds/stock-counts', async () => {
      mockedFetchApi.mockResolvedValueOnce([
        {
          id: 'session-1',
          countedAt: '2026-11-29T22:00:00Z',
          countedBy: 'Bếp trưởng An',
          items: [],
        },
      ]);

      const sessions = await service.getStockCounts();

      expect(mockedFetchApi).toHaveBeenCalledWith('/kds/stock-counts');
      expect(sessions).toHaveLength(1);
      expect(sessions[0].id).toBe('session-1');
    });

    it('propagates BE error on POST /kds/stock-counts', async () => {
      mockedFetchApi.mockRejectedValueOnce(new ApiError('BAD_REQUEST', 'Dữ liệu kiểm kho không hợp lệ', 400));

      await expect(
        service.recordStockCount({ 'dish-1': 5 }, {}, 'An')
      ).rejects.toThrow('Dữ liệu kiểm kho không hợp lệ');
    });
  });

  describe('Báo hết món / mở lại món ở chế độ live', () => {
    it('markSoldOut gọi PATCH availability với mã món thật rồi tải lại tồn kho', async () => {
      mockedFetchApi
        .mockResolvedValueOnce({ id: 'dish-uuid-1', isAvailable: false })
        .mockResolvedValueOnce({
          id: 'dish-uuid-1',
          name: 'Trà Mãng Cầu Đắk Lắk',
          portions: 9,
          manualOut: true,
          autoOut: false,
          bom: null,
          status: 'hết',
        });

      const item = await service.markSoldOut('dish-uuid-1', 'idem-soldout-1');

      const [patchUrl, patchOpts] = mockedFetchApi.mock.calls[0];
      expect(patchUrl).toBe('/dishes/dish-uuid-1/availability');
      expect(patchOpts?.method).toBe('PATCH');
      expect(JSON.parse(patchOpts?.body as string)).toEqual({
        isAvailable: false,
        soldOutReason: 'Bếp báo hết món',
      });
      expect(mockedFetchApi.mock.calls[1][0]).toBe('/kds/stock/dish-uuid-1');
      expect(item).toMatchObject({ portions: 9, manualOut: true, status: 'out' });
    });

    it('reopenDish gọi PATCH availability mở bán lại rồi tải lại tồn kho', async () => {
      mockedFetchApi
        .mockResolvedValueOnce({ id: 'dish-uuid-1', isAvailable: true })
        .mockResolvedValueOnce({
          id: 'dish-uuid-1',
          name: 'Trà Mãng Cầu Đắk Lắk',
          portions: 9,
          manualOut: false,
          autoOut: false,
          bom: null,
          status: 'sắp hết',
        });

      const item = await service.reopenDish('dish-uuid-1', 9, 'idem-reopen-1');

      const [patchUrl, patchOpts] = mockedFetchApi.mock.calls[0];
      expect(patchUrl).toBe('/dishes/dish-uuid-1/availability');
      expect(JSON.parse(patchOpts?.body as string)).toEqual({
        isAvailable: true,
        soldOutReason: null,
      });
      expect(item).toMatchObject({ portions: 9, manualOut: false, status: 'low' });
    });

    it('lỗi báo hết món không lộ mã định danh kỹ thuật', async () => {
      mockedFetchApi.mockRejectedValueOnce(
        new ApiError(
          'NOT_FOUND',
          'Không tìm thấy StockItem với ID: d7d09eac-2a82-4d5d-b242-b39c309243fb',
          404
        )
      );

      await expect(service.markSoldOut('dish-uuid-1')).rejects.toThrow(
        'Không báo hết món được. Vui lòng tải lại trang rồi thử lại.'
      );
    });
  });
});
