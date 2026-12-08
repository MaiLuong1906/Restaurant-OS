import { fetchApi } from '../lib/api-client';
import {
  ComboItemRequest,
  CreateDishRequest,
  DishPageParams,
  DishResponseDto,
  UpdateDishAvailabilityRequest,
  UpdateDishRequest,
} from '../types/dish';
import { PageResponse } from '../types/user';
import {
  DishBomResponse,
  InventoryThresholdResponse,
  UpdateDishBomRequest,
  UpdateInventoryThresholdRequest,
} from '../types/bom';
import { InventoryItemStock } from './inventory';

export const dishService = {
  /**
   * Lấy danh sách món ăn phân trang, hỗ trợ lọc theo category, search, isAvailable
   * Endpoint: GET /api/v1/admin/dishes
   */
  async getAllDishesPaged(params?: DishPageParams): Promise<PageResponse<DishResponseDto>> {
    const query = new URLSearchParams();
    if (params?.category && params.category !== 'ALL') {
      query.set('category', params.category);
    }
    if (params?.search && params.search.trim()) {
      query.set('search', params.search.trim());
    }
    if (params?.isAvailable !== undefined) {
      query.set('isAvailable', String(params.isAvailable));
    }
    if (params?.page !== undefined) {
      query.set('page', String(params.page));
    }
    if (params?.size !== undefined) {
      query.set('size', String(params.size));
    }

    const qs = query.toString();
    const endpoint = `/admin/dishes${qs ? `?${qs}` : ''}`;
    const raw = await fetchApi<PageResponse<DishResponseDto> | DishResponseDto[]>(endpoint);

    // Chuẩn hóa: hỗ trợ cả PageResponse từ Backend và Array fallback
    if (Array.isArray(raw)) {
      const page = params?.page ?? 0;
      const size = params?.size ?? 10;
      return {
        items: raw,
        page,
        size,
        totalElements: raw.length,
        totalPages: Math.ceil(raw.length / size) || 1,
        isFirst: page === 0,
        isLast: true,
        hasNext: false,
        hasPrevious: false,
      };
    }

    return raw;
  },

  /**
   * Lấy danh sách các category hiện có (distinct) từ DB
   * Endpoint: GET /api/v1/admin/dishes/categories
   */
  async getCategories(): Promise<string[]> {
    const result = await fetchApi<string[]>('/admin/dishes/categories');
    return Array.isArray(result) ? result : [];
  },

  /**
   * Xem chi tiết món ăn theo UUID, bao gồm comboItems nếu isCombo
   * Endpoint: GET /api/v1/admin/dishes/{id}
   */
  async getDishById(id: string): Promise<DishResponseDto> {
    return fetchApi<DishResponseDto>(`/admin/dishes/${id}`);
  },

  /**
   * Tạo mới món ăn đơn lẻ hoặc Combo
   * Endpoint: POST /api/v1/admin/dishes
   */
  async createDish(request: CreateDishRequest): Promise<DishResponseDto> {
    return fetchApi<DishResponseDto>('/admin/dishes', {
      method: 'POST',
      body: JSON.stringify(request),
    });
  },

  /**
   * Cập nhật thông tin món ăn (kể cả comboItems của combo)
   * Endpoint: PUT /api/v1/admin/dishes/{id}
   */
  async updateDish(id: string, request: UpdateDishRequest): Promise<DishResponseDto> {
    return fetchApi<DishResponseDto>(`/admin/dishes/${id}`, {
      method: 'PUT',
      body: JSON.stringify(request),
    });
  },

  /**
   * Xóa món ăn (cascade xóa dish_combos)
   * Endpoint: DELETE /api/v1/admin/dishes/{id}
   */
  async deleteDish(id: string): Promise<void> {
    await fetchApi<void>(`/admin/dishes/${id}`, {
      method: 'DELETE',
    });
  },

  /**
   * Bật/tắt trạng thái bán món ăn — UC20 (KDS báo hết món)
   * Endpoint: PATCH /api/v1/dishes/{id}/availability
   * Lưu ý: dùng /dishes (không phải /admin/dishes) để tương thích RBAC KDS/STAFF
   */
  async toggleAvailability(
    id: string,
    request: UpdateDishAvailabilityRequest
  ): Promise<DishResponseDto> {
    return fetchApi<DishResponseDto>(`/dishes/${id}/availability`, {
      method: 'PATCH',
      body: JSON.stringify(request),
    });
  },

  /**
   * Lấy tất cả món lẻ (không phải combo) để chọn làm thành phần combo
   * Dùng trong DishFormModal khi isCombo = true
   */
  async getNonComboDishes(): Promise<DishResponseDto[]> {
    const result = await dishService.getAllDishesPaged({ size: 200 });
    return result.items.filter((d) => !d.isCombo);
  },

  /**
   * Validate danh sách món thành phần của combo:
   * - Không rỗng và tổng số suất >= 2 (hỗ trợ cả 2 món khác nhau lẫn 1 món x 2 suất)
   * - Không tự chứa chính nó (nếu truyền selfDishId khi đang sửa món)
   * - Không trùng lặp dishId và số lượng mỗi dòng >= 1
   */
  validateComboItems(
    items: ComboItemRequest[],
    selfDishId?: string
  ): { valid: boolean; error?: string } {
    if (!items || items.length === 0) {
      return {
        valid: false,
        error: 'Combo phải có tổng số lượng từ 2 suất món thành phần trở lên',
      };
    }

    const seen = new Set<string>();
    let totalQuantity = 0;

    for (const item of items) {
      if (selfDishId && item.dishId === selfDishId) {
        return {
          valid: false,
          error: 'Món combo không thể tự chứa chính nó làm món thành phần',
        };
      }
      if (seen.has(item.dishId)) {
        return {
          valid: false,
          error: `Danh sách combo bị trùng món (dishId: ${item.dishId})`,
        };
      }
      seen.add(item.dishId);
      if (!Number.isInteger(item.quantity) || item.quantity <= 0) {
        return { valid: false, error: 'Số lượng mỗi món thành phần trong combo phải >= 1' };
      }
      totalQuantity += item.quantity;
    }

    if (totalQuantity < 2) {
      return {
        valid: false,
        error: 'Combo phải có tổng số lượng từ 2 suất món thành phần trở lên',
      };
    }

    return { valid: true };
  },

  /**
   * Tính tổng giá gốc các món thành phần trong combo và số tiền khách tiết kiệm được
   */
  calculateComboFinancials(
    comboPrice: number,
    items: { dishPrice?: number; quantity: number }[]
  ): { totalCost: number; savings: number } {
    const totalCost = items.reduce(
      (sum, item) => sum + (item.dishPrice ?? 0) * item.quantity,
      0
    );
    const savings = Math.max(0, totalCost - comboPrice);
    return { totalCost, savings };
  },

  /**
   * Lấy công thức BOM, giá vốn VND & Food Cost % của một món ăn (UC_OWN_03)
   * Endpoint: GET /api/v1/admin/dishes/{dishId}/bom
   */
  async getDishBom(dishId: string): Promise<DishBomResponse> {
    return fetchApi<DishBomResponse>(`/admin/dishes/${dishId}/bom`, {
      method: 'GET',
    });
  },

  /**
   * Cập nhật công thức BOM và cờ tự động khóa món khi thiếu kho (UC_OWN_03)
   * Endpoint: PUT /api/v1/admin/dishes/{dishId}/bom
   */
  async updateDishBom(
    dishId: string,
    request: UpdateDishBomRequest
  ): Promise<DishBomResponse> {
    return fetchApi<DishBomResponse>(`/admin/dishes/${dishId}/bom`, {
      method: 'PUT',
      body: JSON.stringify(request),
    });
  },

  /**
   * Cập nhật nhanh ngưỡng tồn kho an toàn tối thiểu của một nguyên liệu (UC_OWN_03)
   * Endpoint: PATCH /api/v1/admin/inventory/{inventoryItemId}/threshold
   */
  async updateInventoryThreshold(
    inventoryItemId: string,
    request: UpdateInventoryThresholdRequest
  ): Promise<InventoryThresholdResponse> {
    return fetchApi<InventoryThresholdResponse>(
      `/admin/inventory/${inventoryItemId}/threshold`,
      {
        method: 'PATCH',
        body: JSON.stringify(request),
      }
    );
  },

  /**
   * Lấy danh sách nguyên liệu kho phục vụ chọn định lượng BOM
   * Endpoint: GET /api/v1/inventory/items
   */
  async getInventoryItemsForBom(): Promise<InventoryItemStock[]> {
    return fetchApi<InventoryItemStock[]>('/inventory/items', {
      method: 'GET',
    });
  },
};
