import { fetchApi, ApiError } from '../../lib/api-client';
import { generateIdempotencyKey } from '../../lib/utils';

export type InventoryItemStatus = 'out' | 'low' | 'ok';

export interface InventoryItemStock {
  id: string;
  code: string;
  name: string;
  unit: string;
  currentStock: number;
  minimumThreshold: number;
  costPerUnit: number;
  totalValue: number;
  status: InventoryItemStatus;
  preferredSupplierId: string | null;
  preferredSupplierName: string | null;
}

export interface InventoryTransaction {
  id: string;
  transactionType: string;
  quantityChange: number;
  balanceAfter: number;
  costPrice: number;
  referenceId: string | null;
  notes: string | null;
  performedBy: string;
  createdAt: string;
}

export interface InventoryBomDish {
  dishId: string;
  dishName: string;
  quantityRequired: number;
}

export interface InventoryItemDetail extends InventoryItemStock {
  recentTransactions: InventoryTransaction[];
  usedInDishes: InventoryBomDish[];
}

export interface GetInventoryItemsParams {
  status?: string;
  q?: string;
}

export interface InventoryStockInRequest {
  itemId: string;
  quantity: number;
  unitCost: number;
  supplierId?: string;
  notes?: string;
  idempotencyKey: string;
}

export interface InventoryStockInResponse {
  itemId: string;
  newStock: number;
  newCostPerUnit: number;
  balanceAfter: number;
  transactionId: string;
}

export function validateStockInInput(quantity: number, unitCost: number): string | null {
  if (!Number.isFinite(quantity) || quantity <= 0) {
    return 'Số lượng nhập phải lớn hơn 0';
  }
  if (quantity < 0.001) {
    return 'Số lượng nhập tối thiểu là 0.001';
  }
  if (!Number.isFinite(unitCost) || unitCost < 0) {
    return 'Đơn giá nhập không được âm';
  }
  if (!Number.isInteger(unitCost)) {
    return 'Đơn giá nhập (VND) phải là số nguyên';
  }
  return null;
}

export function formatStockInError(err: unknown): string {
  if (err instanceof ApiError && err.status === 403) {
    return 'không có quyền nhập kho, liên hệ quản lý';
  }
  if (err instanceof Error && err.message) {
    return err.message;
  }
  return 'Lỗi khi nhập kho nguyên vật liệu';
}

export type PurchaseOrderStatus = 'DRAFT' | 'ORDERED' | 'RECEIVED' | 'CANCELLED';
export type PurchaseOrderItemQualityStatus = 'PENDING' | 'ACCEPTED' | 'REJECTED';

export interface SupplierSummary {
  id: string;
  name: string;
}

export interface PurchaseOrderItem {
  id: string;
  itemId: string;
  itemName: string | null;
  unit: string | null;
  quantityOrdered: number;
  quantityReceived: number;
  unitCost: number;
  qualityStatus: PurchaseOrderItemQualityStatus;
  rejectionReason?: string | null;
}

export interface PurchaseOrder {
  id: string;
  poCode: string;
  supplierId: string;
  supplierName: string | null;
  totalCost: number;
  status: PurchaseOrderStatus;
  orderedBy: string;
  receivedBy: string | null;
  receivedAt: string | null;
  items: PurchaseOrderItem[];
  createdAt: string;
  updatedAt: string;
}

export interface ListPurchaseOrdersParams {
  status?: string;
  supplierId?: string;
  q?: string;
}

export interface CreatePurchaseOrderItemInput {
  itemId: string;
  quantityOrdered: number;
  unitCost: number;
}

export interface CreatePurchaseOrderRequest {
  supplierId: string;
  items: CreatePurchaseOrderItemInput[];
}

export interface ReceivePurchaseOrderItemInput {
  itemId: string;
  quantityReceived: number;
  qualityStatus: 'ACCEPTED' | 'REJECTED';
  rejectionReason?: string;
}

export interface ReceivePurchaseOrderRequest {
  items: ReceivePurchaseOrderItemInput[];
}

export function formatPurchaseOrderError(err: unknown, fallback = 'Lỗi thao tác đơn mua hàng'): string {
  if (err instanceof ApiError) {
    if (err.status === 403) {
      return 'không có quyền, liên hệ quản lý';
    }
    if (err.status === 404) {
      return 'không tìm thấy PO';
    }
    if (err.message) {
      return err.message;
    }
  }
  if (err instanceof Error && err.message) {
    return err.message;
  }
  return fallback;
}

export function validateCreatePurchaseOrderInput(
  supplierId: string,
  items: CreatePurchaseOrderItemInput[]
): string | null {
  if (!supplierId || !supplierId.trim()) {
    return 'Vui lòng chọn nhà cung cấp';
  }
  if (!items || items.length === 0) {
    return 'Vui lòng thêm ít nhất 1 nguyên vật liệu';
  }
  const seenItemIds = new Set<string>();
  for (let i = 0; i < items.length; i++) {
    const row = items[i];
    if (!row.itemId || !row.itemId.trim()) {
      return `Dòng ${i + 1}: Vui lòng chọn nguyên vật liệu`;
    }
    if (seenItemIds.has(row.itemId)) {
      return 'Không được chọn trùng nguyên vật liệu trong cùng một PO';
    }
    seenItemIds.add(row.itemId);
    if (!Number.isFinite(row.quantityOrdered) || row.quantityOrdered <= 0) {
      return `Dòng ${i + 1}: Số lượng đặt phải lớn hơn 0`;
    }
    if (row.quantityOrdered < 0.001) {
      return `Dòng ${i + 1}: Số lượng đặt tối thiểu là 0.001`;
    }
    if (!Number.isFinite(row.unitCost) || row.unitCost < 0 || !Number.isInteger(row.unitCost)) {
      return `Dòng ${i + 1}: Đơn giá (VND) phải là số nguyên không âm`;
    }
  }
  return null;
}

export interface ReceiveValidationRow {
  itemId: string;
  quantityReceived: number;
  remainingQuantity: number;
  qualityStatus: 'ACCEPTED' | 'REJECTED';
  rejectionReason?: string;
}

export function validateReceivePurchaseOrderInput(rows: ReceiveValidationRow[]): string | null {
  if (!rows || rows.length === 0) {
    return 'Danh sách nhận hàng không được để trống';
  }
  let hasAction = false;
  for (let i = 0; i < rows.length; i++) {
    const row = rows[i];
    if (!Number.isFinite(row.quantityReceived) || row.quantityReceived < 0) {
      return `Dòng ${i + 1}: Số lượng nhận không được âm`;
    }
    if (row.quantityReceived > row.remainingQuantity + 1e-9) {
      return `Dòng ${i + 1}: Số lượng nhận vượt quá số còn lại (${row.remainingQuantity})`;
    }
    if (row.qualityStatus === 'REJECTED') {
      if (row.quantityReceived > 0) {
        return `Dòng ${i + 1}: Mặt hàng bị từ chối phải có số lượng nhận bằng 0`;
      }
      if (!row.rejectionReason || !row.rejectionReason.trim()) {
        return `Dòng ${i + 1}: Vui lòng nhập lý do từ chối`;
      }
      hasAction = true;
    } else if (row.quantityReceived > 0) {
      hasAction = true;
    }
  }
  if (!hasAction) {
    return 'Vui lòng nhập số lượng nhận > 0 hoặc từ chối ít nhất 1 mặt hàng';
  }
  return null;
}

export class ApiInventoryService {
  async getItems(params?: GetInventoryItemsParams): Promise<InventoryItemStock[]> {
    const searchParams = new URLSearchParams();
    if (params?.status) {
      searchParams.set('status', params.status);
    }
    if (params?.q) {
      searchParams.set('q', params.q);
    }
    const query = searchParams.toString();
    const endpoint = query ? `/inventory/items?${query}` : '/inventory/items';
    return fetchApi<InventoryItemStock[]>(endpoint);
  }

  async getItemById(id: string): Promise<InventoryItemDetail> {
    return fetchApi<InventoryItemDetail>(`/inventory/items/${id}`);
  }

  async stockIn(req: InventoryStockInRequest): Promise<InventoryStockInResponse> {
    const validationErr = validateStockInInput(req.quantity, req.unitCost);
    if (validationErr) {
      throw new Error(validationErr);
    }

    const idempotencyKey = req.idempotencyKey?.trim() || generateIdempotencyKey();
    const trimmedNotes = req.notes?.trim();

    return fetchApi<InventoryStockInResponse>('/inventory/stock-in', {
      method: 'POST',
      headers: {
        'X-Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify({
        itemId: req.itemId,
        quantity: req.quantity,
        unitCost: req.unitCost,
        ...(req.supplierId ? { supplierId: req.supplierId } : {}),
        ...(trimmedNotes ? { notes: trimmedNotes } : {}),
        idempotencyKey,
      }),
    });
  }

  async listPurchaseOrders(params?: ListPurchaseOrdersParams): Promise<PurchaseOrder[]> {
    const searchParams = new URLSearchParams();
    if (params?.status) {
      searchParams.set('status', params.status);
    }
    if (params?.supplierId) {
      searchParams.set('supplierId', params.supplierId);
    }
    if (params?.q) {
      searchParams.set('q', params.q);
    }
    const query = searchParams.toString();
    const endpoint = query ? `/inventory/purchase-orders?${query}` : '/inventory/purchase-orders';
    return fetchApi<PurchaseOrder[]>(endpoint);
  }

  async getPurchaseOrder(id: string): Promise<PurchaseOrder> {
    return fetchApi<PurchaseOrder>(`/inventory/purchase-orders/${id}`);
  }

  async listSuppliers(): Promise<SupplierSummary[]> {
    return fetchApi<SupplierSummary[]>('/inventory/suppliers');
  }

  async createPurchaseOrder(body: CreatePurchaseOrderRequest): Promise<PurchaseOrder> {
    return fetchApi<PurchaseOrder>('/inventory/purchase-orders', {
      method: 'POST',
      headers: {
        'X-Idempotency-Key': generateIdempotencyKey(),
      },
      body: JSON.stringify(body),
    });
  }

  async orderPurchaseOrder(id: string): Promise<PurchaseOrder> {
    return fetchApi<PurchaseOrder>(`/inventory/purchase-orders/${id}/order`, {
      method: 'POST',
      headers: {
        'X-Idempotency-Key': generateIdempotencyKey(),
      },
    });
  }

  async receivePurchaseOrder(
    id: string,
    body: ReceivePurchaseOrderRequest,
    idempotencyKey: string
  ): Promise<PurchaseOrder> {
    const key = idempotencyKey?.trim() || generateIdempotencyKey();
    return fetchApi<PurchaseOrder>(`/inventory/purchase-orders/${id}/receive`, {
      method: 'POST',
      headers: {
        'X-Idempotency-Key': key,
      },
      body: JSON.stringify(body),
    });
  }

  async cancelPurchaseOrder(id: string): Promise<PurchaseOrder> {
    return fetchApi<PurchaseOrder>(`/inventory/purchase-orders/${id}/cancel`, {
      method: 'POST',
      headers: {
        'X-Idempotency-Key': generateIdempotencyKey(),
      },
    });
  }
}

export const apiInventoryService = new ApiInventoryService();

export function filterInventoryItems(
  items: InventoryItemStock[],
  searchQuery: string
): InventoryItemStock[] {
  const q = searchQuery.trim().toLowerCase();
  if (!q) return items;
  return items.filter(
    (item) =>
      item.name.toLowerCase().includes(q) ||
      (item.code && item.code.toLowerCase().includes(q)) ||
      (item.preferredSupplierName && item.preferredSupplierName.toLowerCase().includes(q))
  );
}
