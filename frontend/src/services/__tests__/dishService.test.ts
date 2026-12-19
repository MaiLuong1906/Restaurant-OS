import { describe, it, expect, vi, beforeEach } from 'vitest';

// Phải khai báo vi.mock trước import để Vitest hoist lên đầu file
vi.mock('../../lib/api-client', () => {
  class ApiError extends Error {
    code: string;
    status: number;
    details?: unknown;

    constructor(code: string, message: string, status: number, details?: unknown) {
      super(message);
      this.name = 'ApiError';
      this.code = code;
      this.status = status;
      this.details = details;
    }
  }
  return { fetchApi: vi.fn(), ApiError };
});

import { fetchApi } from '../../lib/api-client';
import { dishService } from '../dishService';
import { DishResponseDto } from '../../types/dish';
import { PageResponse } from '../../types/user';

const mockFetchApi = vi.mocked(fetchApi);

// Hàm tạo DishResponseDto hợp lệ cho tests
function makeDish(overrides: Partial<DishResponseDto> = {}): DishResponseDto {
  return {
    id: 'dish-1',
    name: 'Phở Bò Tái Nạm',
    price: 65000,
    category: 'MAIN',
    categoryId: 'cat-main-1',
    isAvailable: true,
    soldOutReason: null,
    imageUrl: null,
    isCombo: false,
    comboItems: [],
    createdAt: '2026-11-20T00:00:00Z',
    updatedAt: '2026-11-20T00:00:00Z',
    ...overrides,
  };
}

function makePageResponse(
  items: DishResponseDto[],
  overrides: Partial<PageResponse<DishResponseDto>> = {}
): PageResponse<DishResponseDto> {
  return {
    items,
    page: 0,
    size: 10,
    totalElements: items.length,
    totalPages: 1,
    isFirst: true,
    isLast: true,
    hasNext: false,
    hasPrevious: false,
    ...overrides,
  };
}

describe('dishService', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  // =========================================================================
  // 1. validateComboItems
  // =========================================================================
  describe('validateComboItems', () => {
    it('báo lỗi khi danh sách combo rỗng', () => {
      const result = dishService.validateComboItems([]);
      expect(result.valid).toBe(false);
      expect(result.error).toContain('2 suất');
    });

    it('báo lỗi khi tổng số suất thành phần nhỏ hơn 2 (1 món x 1 suất)', () => {
      const result = dishService.validateComboItems([{ dishId: 'dish-1', quantity: 1 }]);
      expect(result.valid).toBe(false);
      expect(result.error).toContain('2 suất');
    });

    it('trả về valid: true khi có 1 món với số lượng >= 2 (Combo 2 suất cùng món)', () => {
      const result = dishService.validateComboItems([{ dishId: 'dish-1', quantity: 2 }]);
      expect(result).toEqual({ valid: true });
    });

    it('trả về valid: true khi các món hợp lệ (dishId duy nhất, tổng suất >= 2)', () => {
      const result = dishService.validateComboItems([
        { dishId: 'dish-1', quantity: 1 },
        { dishId: 'dish-2', quantity: 2 },
      ]);
      expect(result).toEqual({ valid: true });
    });

    it('báo lỗi khi combo tự chứa chính nó (trùng selfDishId)', () => {
      const result = dishService.validateComboItems(
        [
          { dishId: 'dish-self', quantity: 1 },
          { dishId: 'dish-2', quantity: 1 },
        ],
        'dish-self'
      );
      expect(result.valid).toBe(false);
      expect(result.error).toContain('chính nó');
    });

    it('báo lỗi khi có hai món trùng dishId', () => {
      const result = dishService.validateComboItems([
        { dishId: 'dish-1', quantity: 1 },
        { dishId: 'dish-1', quantity: 2 },
      ]);
      expect(result.valid).toBe(false);
      expect(result.error).toContain('bị trùng món');
      expect(result.error).toContain('dish-1');
    });

    it('báo lỗi khi quantity = 0', () => {
      const result = dishService.validateComboItems([{ dishId: 'dish-1', quantity: 0 }]);
      expect(result.valid).toBe(false);
      expect(result.error).toContain('>= 1');
    });

    it('báo lỗi khi quantity âm', () => {
      expect(dishService.validateComboItems([{ dishId: 'dish-2', quantity: -3 }]).valid).toBe(false);
    });

    it('báo lỗi khi quantity là NaN hoặc undefined', () => {
      expect(dishService.validateComboItems([{ dishId: 'dish-1', quantity: Number.NaN }]).valid).toBe(false);
      expect(
        dishService.validateComboItems([{ dishId: 'dish-1', quantity: undefined as unknown as number }]).valid
      ).toBe(false);
    });
  });

  // =========================================================================
  // 2. calculateComboFinancials
  // =========================================================================
  describe('calculateComboFinancials', () => {
    it('tính chính xác tổng giá vốn và số tiền khách tiết kiệm', () => {
      const items = [
        { dishPrice: 50000, quantity: 2 }, // 100,000
        { dishPrice: 30000, quantity: 1 }, // 30,000
      ];
      const result = dishService.calculateComboFinancials(110000, items);
      expect(result.totalCost).toBe(130000);
      expect(result.savings).toBe(20000);
    });

    it('trả về savings = 0 khi giá combo >= tổng giá gốc (không âm)', () => {
      const result = dishService.calculateComboFinancials(50000, [{ dishPrice: 40000, quantity: 1 }]);
      expect(result.totalCost).toBe(40000);
      expect(result.savings).toBe(0);
    });

    it('xử lý an toàn khi dishPrice undefined', () => {
      const result = dishService.calculateComboFinancials(50000, [{ dishPrice: undefined, quantity: 2 }]);
      expect(result.totalCost).toBe(0);
      expect(result.savings).toBe(0);
    });
  });

  // =========================================================================
  // 3. getAllDishesPaged
  // =========================================================================
  describe('getAllDishesPaged', () => {
    it('gọi đúng endpoint với query params category, search, isAvailable, page, size', async () => {
      const mockResponse = makePageResponse([makeDish()]);
      mockFetchApi.mockResolvedValueOnce(mockResponse);

      const result = await dishService.getAllDishesPaged({
        category: 'MAIN',
        search: 'phở',
        isAvailable: true,
        page: 0,
        size: 10,
      });

      expect(mockFetchApi).toHaveBeenCalledWith(
        '/admin/dishes?category=MAIN&search=ph%E1%BB%9F&isAvailable=true&page=0&size=10'
      );
      expect(result).toEqual(mockResponse);
    });

    it('bỏ qua category khi giá trị là ALL', async () => {
      mockFetchApi.mockResolvedValueOnce(makePageResponse([]));

      await dishService.getAllDishesPaged({ category: 'ALL', page: 0 });

      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes?page=0');
    });

    it('chuẩn hóa tự động (Array fallback) khi backend trả về mảng thay vì PageResponse', async () => {
      const rawArray = [makeDish({ id: 'd1' }), makeDish({ id: 'd2' }), makeDish({ id: 'd3' })];
      mockFetchApi.mockResolvedValueOnce(rawArray);

      const result = await dishService.getAllDishesPaged({ page: 0, size: 2 });

      expect(result.items).toHaveLength(3);
      expect(result.totalElements).toBe(3);
      expect(result.totalPages).toBe(2); // Math.ceil(3 / 2) = 2
    });
  });

  // =========================================================================
  // 4. CRUD operations
  // =========================================================================
  describe('getCategories', () => {
    it('gọi GET /admin/dishes/categories', async () => {
      mockFetchApi.mockResolvedValueOnce(['MAIN', 'DRINK', 'COMBO']);
      const res = await dishService.getCategories();
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes/categories');
      expect(res).toEqual(['MAIN', 'DRINK', 'COMBO']);
    });

    it('trả về mảng rỗng nếu backend trả về dữ liệu không phải mảng', async () => {
      mockFetchApi.mockResolvedValueOnce(null);
      expect(await dishService.getCategories()).toEqual([]);
    });
  });

  describe('getDishById', () => {
    it('gọi GET /admin/dishes/{id}', async () => {
      const dish = makeDish({ id: 'dish-123' });
      mockFetchApi.mockResolvedValueOnce(dish);
      const res = await dishService.getDishById('dish-123');
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes/dish-123');
      expect(res).toEqual(dish);
    });
  });

  describe('createDish', () => {
    it('gọi POST /admin/dishes kèm body JSON', async () => {
      const payload = { name: 'Món Mới', price: 55000, category: 'APPETIZER' as const, isCombo: false };
      mockFetchApi.mockResolvedValueOnce({ id: 'new-id', ...payload });
      await dishService.createDish(payload);
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes', {
        method: 'POST',
        body: JSON.stringify(payload),
      });
    });
  });

  describe('updateDish', () => {
    it('gọi PUT /admin/dishes/{id} kèm body JSON', async () => {
      const payload = { name: 'Tên Đã Sửa', price: 60000, category: 'MAIN' as const, isCombo: false };
      mockFetchApi.mockResolvedValueOnce({ id: 'dish-1', ...payload });
      await dishService.updateDish('dish-1', payload);
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes/dish-1', {
        method: 'PUT',
        body: JSON.stringify(payload),
      });
    });
  });

  describe('deleteDish', () => {
    it('gọi DELETE /admin/dishes/{id}', async () => {
      mockFetchApi.mockResolvedValueOnce(undefined);
      await dishService.deleteDish('dish-1');
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes/dish-1', { method: 'DELETE' });
    });
  });

  describe('toggleAvailability', () => {
    it('gọi PATCH /dishes/{id}/availability', async () => {
      const payload = { isAvailable: false, soldOutReason: 'Bếp báo tạm hết' };
      mockFetchApi.mockResolvedValueOnce({ id: 'dish-1', isAvailable: false });
      await dishService.toggleAvailability('dish-1', payload);
      expect(mockFetchApi).toHaveBeenCalledWith('/dishes/dish-1/availability', {
        method: 'PATCH',
        body: JSON.stringify(payload),
      });
    });
  });

  describe('getNonComboDishes', () => {
    it('lọc bỏ các món có isCombo = true', async () => {
      const dishes = [
        makeDish({ id: '1', name: 'Món Lẻ 1', isCombo: false }),
        makeDish({ id: '2', name: 'Combo Đặc Biệt', isCombo: true }),
        makeDish({ id: '3', name: 'Món Lẻ 2', isCombo: false }),
      ];
      mockFetchApi.mockResolvedValueOnce(makePageResponse(dishes, { totalElements: 3 }));

      const res = await dishService.getNonComboDishes();
      expect(res).toHaveLength(2);
      expect(res.map((d) => d.id)).toEqual(['1', '3']);
    });
  });

  describe('optionGroups & customizations', () => {
    const sampleOptions = [
      {
        id: 'grp-1',
        name: 'Kích Cỡ',
        isRequired: true,
        items: [
          { id: 'opt-1', name: 'Size Nhỏ', extraPrice: 0, isDefault: true },
          { id: 'opt-2', name: 'Size Lớn', extraPrice: 20000 },
        ],
      },
    ];

    it('createDish gửi đúng options trong body và nhận optionGroups từ server', async () => {
      const payload = {
        name: 'Trà Sữa Oolong',
        price: 45000,
        category: 'DRINK',
        options: sampleOptions,
      };

      mockFetchApi.mockResolvedValueOnce(
        makeDish({
          id: 'dish-tea',
          name: payload.name,
          price: payload.price,
          category: payload.category,
          optionGroups: sampleOptions,
        })
      );

      const res = await dishService.createDish(payload);
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes', {
        method: 'POST',
        body: JSON.stringify(payload),
      });
      expect(res.name).toBe('Trà Sữa Oolong');
      expect(res.optionGroups).toHaveLength(1);
      expect(res.optionGroups?.[0].name).toBe('Kích Cỡ');
    });

    it('updateDish gửi options mới trong body và trả về optionGroups', async () => {
      const payload = {
        name: 'Trà Sữa Oolong Đậm Vị',
        options: sampleOptions,
      };

      mockFetchApi.mockResolvedValueOnce(
        makeDish({
          id: 'dish-tea',
          name: payload.name,
          optionGroups: sampleOptions,
        })
      );

      const res = await dishService.updateDish('dish-tea', payload);
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes/dish-tea', {
        method: 'PUT',
        body: JSON.stringify(payload),
      });
      expect(res.optionGroups).toHaveLength(1);
    });

    it('updateDish gửi options: [] để xóa toàn bộ tùy chọn', async () => {
      const payload = {
        options: [],
      };

      mockFetchApi.mockResolvedValueOnce(
        makeDish({
          id: 'dish-tea',
          optionGroups: [],
        })
      );

      const res = await dishService.updateDish('dish-tea', payload);
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes/dish-tea', {
        method: 'PUT',
        body: JSON.stringify(payload),
      });
      expect(res.optionGroups).toEqual([]);
    });

    it('getDishById trả về optionGroups từ server không qua cache', async () => {
      mockFetchApi.mockResolvedValueOnce(
        makeDish({
          id: 'dish-tea',
          optionGroups: sampleOptions,
        })
      );

      const res = await dishService.getDishById('dish-tea');
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes/dish-tea');
      expect(res.optionGroups).toHaveLength(1);
      expect(res.optionGroups?.[0].items).toHaveLength(2);
    });
  });

  // =========================================================================
  // 8. BOM Recipe & Inventory Threshold APIs (UC_OWN_03)
  // =========================================================================
  describe('BOM Recipe APIs', () => {
    it('getDishBom gọi GET /admin/dishes/{dishId}/bom', async () => {
      const mockBom = {
        dishId: 'dish-pho',
        dishName: 'Phở Bò',
        dishPrice: 65000,
        isAvailable: true,
        isCombo: false,
        autoStockoutLock: true,
        ingredients: [],
        totalCostVnd: 0,
        grossProfitVnd: 65000,
        foodCostPercent: 0,
        maxAvailableServings: null,
        hasLowStockWarning: false,
        updatedAt: null,
      };
      mockFetchApi.mockResolvedValueOnce(mockBom);

      const res = await dishService.getDishBom('dish-pho');
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes/dish-pho/bom', {
        method: 'GET',
      });
      expect(res.dishId).toBe('dish-pho');
    });

    it('updateDishBom gọi PUT /admin/dishes/{dishId}/bom với đúng payload', async () => {
      const payload = {
        autoStockoutLock: true,
        ingredients: [
          { inventoryItemId: 'inv-beef', quantityRequired: 0.15, wastageRate: 5 },
        ],
      };
      mockFetchApi.mockResolvedValueOnce({ dishId: 'dish-pho', ...payload });

      await dishService.updateDishBom('dish-pho', payload);
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/dishes/dish-pho/bom', {
        method: 'PUT',
        body: JSON.stringify(payload),
      });
    });

    it('updateInventoryThreshold gọi PATCH /admin/inventory/{id}/threshold với đúng payload', async () => {
      const payload = { minimumThreshold: 2.5 };
      mockFetchApi.mockResolvedValueOnce({
        inventoryItemId: 'inv-beef',
        name: 'Thịt bò',
        unit: 'kg',
        currentStock: 5,
        minimumThreshold: 2.5,
        stockStatus: 'ok',
        updatedAt: '2026-12-08T00:00:00Z',
      });

      const res = await dishService.updateInventoryThreshold('inv-beef', payload);
      expect(mockFetchApi).toHaveBeenCalledWith('/admin/inventory/inv-beef/threshold', {
        method: 'PATCH',
        body: JSON.stringify(payload),
      });
      expect(res.minimumThreshold).toBe(2.5);
    });

    it('getInventoryItemsForBom gọi GET /inventory/items', async () => {
      mockFetchApi.mockResolvedValueOnce([{ id: 'inv-beef', name: 'Thịt bò' }]);

      const res = await dishService.getInventoryItemsForBom();
      expect(mockFetchApi).toHaveBeenCalledWith('/inventory/items', {
        method: 'GET',
      });
      expect(res).toHaveLength(1);
    });
  });
});
