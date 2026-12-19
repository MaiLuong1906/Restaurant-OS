import { describe, it, expect } from 'vitest';
import {
  calculateEffectiveQuantity,
  computeBomSummary,
  getFoodCostTone,
  resolveBomStockStatus,
  validateBomRows,
} from '../bom-helpers';
import { InventoryItemStock } from '@/services/inventory';

function makeInv(overrides: Partial<InventoryItemStock>): InventoryItemStock {
  return {
    id: 'inv-1',
    code: 'NL-01',
    name: 'Thịt bò',
    unit: 'kg',
    currentStock: 5,
    minimumThreshold: 1,
    costPerUnit: 200000,
    totalValue: 1000000,
    status: 'ok',
    preferredSupplierId: null,
    preferredSupplierName: null,
    ...overrides,
  };
}

describe('bom-helpers', () => {
  it('calculateEffectiveQuantity tính chính xác lượng thực dùng sau hao hụt sơ chế', () => {
    expect(calculateEffectiveQuantity(0.1, 10)).toBe(0.11);
    expect(calculateEffectiveQuantity(0.2, 5)).toBe(0.21);
    expect(calculateEffectiveQuantity(0.15, 0)).toBe(0.15);
    expect(calculateEffectiveQuantity(0, 10)).toBe(0);
  });

  it('resolveBomStockStatus phân loại đúng out / low / ok', () => {
    expect(resolveBomStockStatus(0, 1)).toBe('out');
    expect(resolveBomStockStatus(0.5, 1)).toBe('low');
    expect(resolveBomStockStatus(1, 1)).toBe('low');
    expect(resolveBomStockStatus(2, 1)).toBe('ok');
  });

  it('computeBomSummary tính chính xác tổng giá vốn VND, lãi gộp, Food Cost % và suất tối đa', () => {
    const invMap = new Map<string, InventoryItemStock>([
      ['beef', makeInv({ id: 'beef', name: 'Thịt bò', currentStock: 1.1, minimumThreshold: 0.5, costPerUnit: 200000 })],
      ['noodle', makeInv({ id: 'noodle', name: 'Bánh phở', currentStock: 0.6, minimumThreshold: 1.0, costPerUnit: 20000 })],
    ]);

    const summary = computeBomSummary(
      65000,
      [
        { inventoryItemId: 'beef', quantityRequired: 0.1, wastageRate: 10 }, // 0.11kg -> 22,000đ -> 10 suất
        { inventoryItemId: 'noodle', quantityRequired: 0.15, wastageRate: 0 }, // 0.15kg -> 3,000đ -> 4 suất (low)
      ],
      invMap
    );

    expect(summary.totalCostVnd).toBe(25000);
    expect(summary.grossProfitVnd).toBe(40000);
    expect(summary.foodCostPercent).toBe(38.46);
    expect(summary.maxAvailableServings).toBe(4);
    expect(summary.hasLowStockWarning).toBe(true);
  });

  it('validateBomRows chặn trùng nguyên liệu, định lượng < 0.001 và hao hụt ngoài [0, 100]', () => {
    expect(validateBomRows([])).toBeNull();
    expect(
      validateBomRows([
        { inventoryItemId: 'a', quantityRequired: 0.1, wastageRate: 5 },
        { inventoryItemId: 'a', quantityRequired: 0.2, wastageRate: 0 },
      ])
    ).toContain('trùng');
    expect(
      validateBomRows([{ inventoryItemId: 'a', quantityRequired: 0, wastageRate: 0 }])
    ).toContain('0.001');
    expect(
      validateBomRows([{ inventoryItemId: 'a', quantityRequired: 0.1, wastageRate: 120 }])
    ).toContain('100%');
    expect(
      validateBomRows([{ inventoryItemId: 'a', quantityRequired: 0.1, wastageRate: 10 }])
    ).toBeNull();
  });

  it('getFoodCostTone phân loại đúng ngưỡng benchmark F&B', () => {
    expect(getFoodCostTone(25)).toBe('good');
    expect(getFoodCostTone(32)).toBe('warn');
    expect(getFoodCostTone(38.5)).toBe('high');
  });
});
