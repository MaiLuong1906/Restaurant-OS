import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiInventoryService, filterInventoryItems, InventoryItemStock } from '../ApiInventoryService';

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
});
