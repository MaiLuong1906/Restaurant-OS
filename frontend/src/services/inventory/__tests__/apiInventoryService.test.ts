import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  ApiInventoryService,
  filterInventoryItems,
  formatStockInError,
  InventoryItemStock,
  validateStockInInput,
} from '../ApiInventoryService';
import { ApiError } from '../../../lib/api-client';

describe('ApiInventoryService', () => {
  let service: ApiInventoryService;
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    service = new ApiInventoryService();
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
    vi.restoreAllMocks();
  });

  it('getItems returns inventory list and preserves low status', async () => {
    const mockItems: InventoryItemStock[] = [
      {
        id: '11111111-1111-1111-1111-111111111010',
        code: 'NL-TRA-LAI',
        name: 'Trà lài',
        unit: 'kg',
        currentStock: 0.5,
        minimumThreshold: 1,
        costPerUnit: 220000,
        totalValue: 110000,
        status: 'low',
        preferredSupplierId: '11111111-1111-1111-1111-111111111001',
        preferredSupplierName: 'NCC Thực Phẩm Miền Trung',
      },
      {
        id: '11111111-1111-1111-1111-111111111007',
        code: 'NL-CAPHE',
        name: 'Cà phê Robusta',
        unit: 'kg',
        currentStock: 6,
        minimumThreshold: 2,
        costPerUnit: 180000,
        totalValue: 1080000,
        status: 'ok',
        preferredSupplierId: '11111111-1111-1111-1111-111111111001',
        preferredSupplierName: 'NCC Thực Phẩm Miền Trung',
      },
    ];

    globalThis.fetch = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => ({
        success: true,
        data: mockItems,
      }),
    } as Response);

    const result = await service.getItems();

    expect(globalThis.fetch).toHaveBeenCalledTimes(1);
    expect(result).toHaveLength(2);
    expect(result[0].code).toBe('NL-TRA-LAI');
    expect(result[0].status).toBe('low');
    expect(result[1].status).toBe('ok');
  });

  it('filterInventoryItems returns empty array when no items match and returns matching items when matched', () => {
    const items: InventoryItemStock[] = [
      {
        id: '11111111-1111-1111-1111-111111111010',
        code: 'NL-TRA-LAI',
        name: 'Trà lài',
        unit: 'kg',
        currentStock: 0.5,
        minimumThreshold: 1,
        costPerUnit: 220000,
        totalValue: 110000,
        status: 'low',
        preferredSupplierId: '11111111-1111-1111-1111-111111111001',
        preferredSupplierName: 'NCC Thực Phẩm Miền Trung',
      },
      {
        id: '11111111-1111-1111-1111-111111111007',
        code: 'NL-CAPHE',
        name: 'Cà phê Robusta',
        unit: 'kg',
        currentStock: 6,
        minimumThreshold: 2,
        costPerUnit: 180000,
        totalValue: 1080000,
        status: 'ok',
        preferredSupplierId: '11111111-1111-1111-1111-111111111001',
        preferredSupplierName: 'NCC Thực Phẩm Miền Trung',
      },
    ];

    expect(filterInventoryItems(items, 'không-tồn-tại')).toHaveLength(0);
    const matched = filterInventoryItems(items, 'cà phê');
    expect(matched).toHaveLength(1);
    expect(matched[0].code).toBe('NL-CAPHE');
  });

  it('stockIn sends POST /inventory/stock-in with X-Idempotency-Key and returns new stock & cost', async () => {
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => ({
        success: true,
        data: {
          itemId: 'item-1',
          newStock: 15,
          newCostPerUnit: 220000,
          balanceAfter: 15,
          transactionId: 'tx-1',
        },
      }),
    } as Response);
    globalThis.fetch = fetchMock as unknown as typeof fetch;

    const res = await service.stockIn({
      itemId: 'item-1',
      quantity: 5,
      unitCost: 260000,
      supplierId: 'sup-1',
      notes: '  Nhập ca sáng  ',
      idempotencyKey: 'idem-inv2-1',
    });

    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [url, opts] = fetchMock.mock.calls[0];
    expect(url).toContain('/inventory/stock-in');
    expect(opts.method).toBe('POST');
    expect(opts.headers['X-Idempotency-Key']).toBe('idem-inv2-1');
    expect(JSON.parse(opts.body)).toEqual({
      itemId: 'item-1',
      quantity: 5,
      unitCost: 260000,
      supplierId: 'sup-1',
      notes: 'Nhập ca sáng',
      idempotencyKey: 'idem-inv2-1',
    });

    expect(res).toEqual({
      itemId: 'item-1',
      newStock: 15,
      newCostPerUnit: 220000,
      balanceAfter: 15,
      transactionId: 'tx-1',
    });
  });

  it('stockIn blocks quantity <= 0 and unitCost < 0 before calling API', async () => {
    const fetchMock = vi.fn();
    globalThis.fetch = fetchMock as unknown as typeof fetch;

    await expect(
      service.stockIn({
        itemId: 'item-1',
        quantity: 0,
        unitCost: 200000,
        idempotencyKey: 'idem-0',
      })
    ).rejects.toThrow(/lớn hơn 0/);

    await expect(
      service.stockIn({
        itemId: 'item-1',
        quantity: 5,
        unitCost: -1,
        idempotencyKey: 'idem-neg',
      })
    ).rejects.toThrow(/không được âm/);

    expect(fetchMock).not.toHaveBeenCalled();
    expect(validateStockInInput(-2, 100)).toMatch(/lớn hơn 0/);
    expect(validateStockInInput(2, -10)).toMatch(/không được âm/);
    expect(validateStockInInput(2, 0)).toBeNull();
  });

  it('validateStockInInput enforces min quantity 0.001 and integer VND unitCost', () => {
    expect(validateStockInInput(0.0004, 1000)).toMatch(/0\.001/);
    expect(validateStockInInput(0, 1000)).toMatch(/lớn hơn 0/);
    expect(validateStockInInput(1, 100.5)).toMatch(/số nguyên/);
    expect(validateStockInInput(1, -1)).toMatch(/không được âm/);
    expect(validateStockInInput(0.001, 0)).toBeNull();
  });

  it('stockIn propagates 403 and formatStockInError maps to permission message', async () => {
    globalThis.fetch = vi.fn().mockResolvedValue({
      ok: false,
      status: 403,
      json: async () => ({
        success: false,
        error: {
          code: 'FORBIDDEN',
          message: 'Bạn không có quyền thực hiện thao tác này.',
        },
      }),
    } as Response);

    try {
      await service.stockIn({
        itemId: 'item-1',
        quantity: 5,
        unitCost: 200000,
        idempotencyKey: 'idem-403',
      });
      expect.unreachable('Expected ApiError 403');
    } catch (err) {
      expect(err).toBeInstanceOf(ApiError);
      expect((err as ApiError).status).toBe(403);
      expect(formatStockInError(err)).toBe('không có quyền nhập kho, liên hệ quản lý');
    }
  });
});
