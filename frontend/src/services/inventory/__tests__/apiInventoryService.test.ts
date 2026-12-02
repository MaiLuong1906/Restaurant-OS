import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  ApiInventoryService,
  filterInventoryItems,
  formatPurchaseOrderError,
  formatStockInError,
  InventoryItemStock,
  PurchaseOrder,
  validateCreatePurchaseOrderInput,
  validateReceivePurchaseOrderInput,
  validateStockInInput,
} from '../ApiInventoryService';
import { ApiError } from '../../../lib/api-client';
import { canAccessRoute } from '../../../lib/rbac';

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

  it('listPurchaseOrders calls GET /inventory/purchase-orders with query params', async () => {
    const mockOrders: PurchaseOrder[] = [
      {
        id: 'po-1',
        poCode: 'PO-20261202-01',
        supplierId: 'sup-1',
        supplierName: 'NCC Thực Phẩm Miền Trung',
        totalCost: 2800000,
        status: 'DRAFT',
        orderedBy: 'user-1',
        receivedBy: null,
        receivedAt: null,
        items: [],
        createdAt: '2026-12-02T01:00:00Z',
        updatedAt: '2026-12-02T01:00:00Z',
      },
    ];

    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => ({ success: true, data: mockOrders }),
    } as Response);
    globalThis.fetch = fetchMock as unknown as typeof fetch;

    const result = await service.listPurchaseOrders({ status: 'DRAFT', q: 'PO-2026' });

    expect(result).toHaveLength(1);
    expect(result[0].poCode).toBe('PO-20261202-01');
    const [url] = fetchMock.mock.calls[0];
    expect(url).toContain('/inventory/purchase-orders?status=DRAFT&q=PO-2026');
  });

  it('createPurchaseOrder sends POST body and receivePurchaseOrder sends X-Idempotency-Key', async () => {
    const mockPo: PurchaseOrder = {
      id: 'po-1',
      poCode: 'PO-20261202-01',
      supplierId: 'sup-1',
      supplierName: 'NCC Thực Phẩm Miền Trung',
      totalCost: 1400000,
      status: 'ORDERED',
      orderedBy: 'user-1',
      receivedBy: null,
      receivedAt: null,
      items: [],
      createdAt: '2026-12-02T01:00:00Z',
      updatedAt: '2026-12-02T01:00:00Z',
    };

    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 201,
      json: async () => ({ success: true, data: mockPo }),
    } as Response);
    globalThis.fetch = fetchMock as unknown as typeof fetch;

    await service.createPurchaseOrder({
      supplierId: 'sup-1',
      items: [{ itemId: 'item-1', quantityOrdered: 5, unitCost: 280000 }],
    });

    const [createUrl, createOpts] = fetchMock.mock.calls[0];
    expect(createUrl).toContain('/inventory/purchase-orders');
    expect(createOpts.method).toBe('POST');
    expect(JSON.parse(createOpts.body)).toEqual({
      supplierId: 'sup-1',
      items: [{ itemId: 'item-1', quantityOrdered: 5, unitCost: 280000 }],
    });

    await service.receivePurchaseOrder(
      'po-1',
      {
        items: [{ itemId: 'item-1', quantityReceived: 5, qualityStatus: 'ACCEPTED' }],
      },
      'idem-po-receive-1'
    );

    const [recUrl, recOpts] = fetchMock.mock.calls[1];
    expect(recUrl).toContain('/inventory/purchase-orders/po-1/receive');
    expect(recOpts.method).toBe('POST');
    expect(recOpts.headers['X-Idempotency-Key']).toBe('idem-po-receive-1');
  });

  it('formatPurchaseOrderError maps 403 and 404 properly', () => {
    expect(
      formatPurchaseOrderError(new ApiError('FORBIDDEN', 'Forbidden', 403))
    ).toBe('không có quyền, liên hệ quản lý');
    expect(
      formatPurchaseOrderError(new ApiError('NOT_FOUND', 'Not found', 404))
    ).toBe('không tìm thấy PO');
  });

  it('validateCreatePurchaseOrderInput and validateReceivePurchaseOrderInput enforce rules', () => {
    expect(validateCreatePurchaseOrderInput('', [])).toMatch(/nhà cung cấp/);
    expect(validateCreatePurchaseOrderInput('sup-1', [])).toMatch(/ít nhất 1/);
    expect(
      validateCreatePurchaseOrderInput('sup-1', [
        { itemId: 'item-1', quantityOrdered: 0, unitCost: 1000 },
      ])
    ).toMatch(/lớn hơn 0/);
    expect(
      validateCreatePurchaseOrderInput('sup-1', [
        { itemId: 'item-1', quantityOrdered: 2, unitCost: 1000 },
        { itemId: 'item-1', quantityOrdered: 3, unitCost: 1000 },
      ])
    ).toMatch(/trùng/);
    expect(
      validateCreatePurchaseOrderInput('sup-1', [
        { itemId: 'item-1', quantityOrdered: 2.5, unitCost: 1000 },
      ])
    ).toBeNull();

    expect(
      validateReceivePurchaseOrderInput([
        {
          itemId: 'item-1',
          quantityReceived: 6,
          remainingQuantity: 5,
          qualityStatus: 'ACCEPTED',
        },
      ])
    ).toMatch(/vượt quá/);
    expect(
      validateReceivePurchaseOrderInput([
        {
          itemId: 'item-1',
          quantityReceived: 0,
          remainingQuantity: 5,
          qualityStatus: 'REJECTED',
          rejectionReason: '   ',
        },
      ])
    ).toMatch(/lý do/);
    expect(
      validateReceivePurchaseOrderInput([
        {
          itemId: 'item-1',
          quantityReceived: 5,
          remainingQuantity: 5,
          qualityStatus: 'ACCEPTED',
        },
      ])
    ).toBeNull();
  });

  it('validateReceivePurchaseOrderInput requires quantityReceived === 0 when REJECTED', () => {
    expect(
      validateReceivePurchaseOrderInput([
        {
          itemId: 'item-1',
          quantityReceived: 2,
          remainingQuantity: 5,
          qualityStatus: 'REJECTED',
          rejectionReason: 'Hàng hư',
        },
      ])
    ).toMatch(/bằng 0/);

    expect(
      validateReceivePurchaseOrderInput([
        {
          itemId: 'item-1',
          quantityReceived: 0,
          remainingQuantity: 5,
          qualityStatus: 'REJECTED',
          rejectionReason: 'Hàng hư',
        },
      ])
    ).toBeNull();
  });

  it('RBAC allows OWNER/MANAGER/CHEF to access /inventory/purchase-orders and blocks WAITER', () => {
    expect(canAccessRoute('/inventory/purchase-orders', 'OWNER', false)).toBe(true);
    expect(canAccessRoute('/inventory/purchase-orders', 'MANAGER', false)).toBe(true);
    expect(canAccessRoute('/inventory/purchase-orders', 'CHEF', false)).toBe(true);
    expect(canAccessRoute('/inventory/purchase-orders', 'WAITER', false)).toBe(false);
  });
});
