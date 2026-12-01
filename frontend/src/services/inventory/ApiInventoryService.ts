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
