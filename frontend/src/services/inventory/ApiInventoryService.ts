import { fetchApi } from '../../lib/api-client';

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
