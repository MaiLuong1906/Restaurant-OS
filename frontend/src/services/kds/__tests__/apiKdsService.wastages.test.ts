import { describe, it, expect, vi, beforeEach } from 'vitest';

vi.mock('../../../lib/api-client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../lib/api-client')>();
  return {
    ...actual,
    fetchApi: vi.fn(),
  };
});

import { fetchApi, ApiError } from '../../../lib/api-client';
import { ApiKdsService } from '../ApiKdsService';

const mockedFetchApi = vi.mocked(fetchApi);

describe('ApiKdsService Case 9 — Wastages', () => {
  let service: ApiKdsService;

  beforeEach(() => {
    vi.clearAllMocks();
    service = new ApiKdsService();
  });

  it('getWasteDishOptions calls GET /kds/wastages/dish-options and maps options', async () => {
    mockedFetchApi.mockResolvedValueOnce([
      { dishId: 'dish-1', dishName: 'Phở Bò', stockQuantity: 12 },
      { dishId: 'dish-2', dishName: 'Bún Chả' },
    ]);

    const options = await service.getWasteDishOptions();

    expect(mockedFetchApi).toHaveBeenCalledWith('/kds/wastages/dish-options');
    expect(options).toEqual([
      { dishId: 'dish-1', dishName: 'Phở Bò', stockQuantity: 12 },
      { dishId: 'dish-2', dishName: 'Bún Chả', stockQuantity: 99 },
    ]);
  });

  it('getWasteTodayStats calls GET /kds/wastages/today and maps {items, totalQuantity}', async () => {
    mockedFetchApi.mockResolvedValueOnce({
      items: [{ id: 'w-1' }, { id: 'w-2' }],
      totalQuantity: 5,
    });

    const stats = await service.getWasteTodayStats();

    expect(mockedFetchApi).toHaveBeenCalledWith('/kds/wastages/today');
    expect(stats).toEqual({ logCount: 2, portionCount: 5 });
  });

  it('createWasteLog sends POST /kds/wastages with {dishId, quantity, reason} and X-Idempotency-Key', async () => {
    mockedFetchApi.mockResolvedValueOnce({
      id: 'waste-1',
      dishId: 'dish-1',
      dishName: 'Phở Bò',
      quantity: 2,
      reason: 'Nấu hỏng',
      note: 'Quá lửa',
      idempotencyKey: 'idem-waste-1',
      recordedBy: 'chef-1',
      recordedAt: '2026-11-29T10:00:00Z',
    });

    const res = await service.createWasteLog({
      dishId: 'dish-1',
      quantity: 2,
      reason: 'Nấu hỏng',
      note: '  Quá lửa  ',
      idempotencyKey: 'idem-waste-1',
    });

    expect(mockedFetchApi).toHaveBeenCalledTimes(1);
    const [url, opts] = mockedFetchApi.mock.calls[0];
    expect(url).toBe('/kds/wastages');
    expect(opts?.method).toBe('POST');
    expect((opts?.headers as Record<string, string>)['X-Idempotency-Key']).toBe('idem-waste-1');
    expect(JSON.parse(opts?.body as string)).toEqual({
      dishId: 'dish-1',
      quantity: 2,
      reason: 'Nấu hỏng',
      note: 'Quá lửa',
    });

    expect(res.id).toBe('waste-1');
    expect(res.dishId).toBe('dish-1');
    expect(res.quantity).toBe(2);
    expect(res.reason).toBe('Nấu hỏng');
  });

  it('auto-generates non-empty X-Idempotency-Key when caller omits idempotencyKey', async () => {
    mockedFetchApi.mockResolvedValueOnce({
      id: 'waste-2',
      dishId: 'dish-1',
      dishName: 'Phở Bò',
      quantity: 1,
      reason: 'Rơi vỡ',
      recordedAt: '2026-11-29T10:05:00Z',
    });

    const res = await service.createWasteLog({
      dishId: 'dish-1',
      quantity: 1,
      reason: 'Rơi vỡ',
      idempotencyKey: '',
    });

    const [url, opts] = mockedFetchApi.mock.calls[0];
    expect(url).toBe('/kds/wastages');
    expect(opts?.method).toBe('POST');
    const sentKey = (opts?.headers as Record<string, string>)?.['X-Idempotency-Key'];
    expect(sentKey).toBeTruthy();
    expect(sentKey.length).toBeGreaterThan(0);
    expect(res.idempotencyKey).toBe(sentKey);
  });

  it('blocks invalid reason length (<5 or >200) and invalid "Lý do khác" note before calling API', async () => {
    await expect(
      service.createWasteLog({
        dishId: 'dish-1',
        quantity: 1,
        reason: 'Hỏng' as never,
        idempotencyKey: 'idem-1',
      })
    ).rejects.toThrow(/5 đến 200 ký tự/);

    await expect(
      service.createWasteLog({
        dishId: 'dish-1',
        quantity: 1,
        reason: 'Lý do khác',
        note: 'Ngắn',
        idempotencyKey: 'idem-2',
      })
    ).rejects.toThrow(/5 đến 200 ký tự/);

    await expect(
      service.createWasteLog({
        dishId: 'dish-1',
        quantity: 1,
        reason: 'Lý do khác',
        note: 'a'.repeat(201),
        idempotencyKey: 'idem-3',
      })
    ).rejects.toThrow(/5 đến 200 ký tự/);

    expect(mockedFetchApi).not.toHaveBeenCalled();
  });

  it('propagates 403 Forbidden ApiError when user lacks KDS:WASTAGE:CREATE permission', async () => {
    mockedFetchApi.mockRejectedValueOnce(
      new ApiError('FORBIDDEN', 'Không có quyền thực hiện thao tác này', 403)
    );

    await expect(
      service.createWasteLog({
        dishId: 'dish-1',
        quantity: 1,
        reason: 'Rơi vỡ',
        idempotencyKey: 'idem-403',
      })
    ).rejects.toMatchObject({
      name: 'ApiError',
      status: 403,
    });
  });
});
