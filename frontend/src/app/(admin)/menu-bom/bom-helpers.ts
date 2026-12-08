import { BomEditableRow, BomStockStatus } from '@/types/bom';
import { InventoryItemStock } from '@/services/inventory';

export interface BomRowPreview {
  inventoryItemId: string;
  inventoryCode: string | null;
  inventoryName: string;
  unit: string;
  quantityRequired: number;
  wastageRate: number;
  effectiveQuantity: number;
  costPerUnit: number;
  lineCost: number;
  currentStock: number;
  minimumThreshold: number;
  stockStatus: BomStockStatus;
  maxServingsFromIngredient: number;
}

export interface BomSummaryPreview {
  rows: BomRowPreview[];
  totalCostVnd: number;
  grossProfitVnd: number;
  foodCostPercent: number;
  maxAvailableServings: number | null;
  hasLowStockWarning: boolean;
}

/**
 * Làm tròn số đến n chữ số thập phân (HALF_UP).
 */
function roundTo(value: number, decimals: number): number {
  const factor = Math.pow(10, decimals);
  return Math.round((value + Number.EPSILON) * factor) / factor;
}

/**
 * Tính lượng tiêu hao thực tế cho 1 suất ăn (đã cộng tỷ lệ hao hụt sơ chế %).
 */
export function calculateEffectiveQuantity(quantityRequired: number, wastageRate: number): number {
  if (!Number.isFinite(quantityRequired) || quantityRequired <= 0) return 0;
  const safeWastage = Number.isFinite(wastageRate) && wastageRate >= 0 ? wastageRate : 0;
  return roundTo(quantityRequired * (1 + safeWastage / 100), 3);
}

/**
 * Xác định trạng thái tồn kho dựa trên tồn hiện tại và ngưỡng an toàn.
 */
export function resolveBomStockStatus(currentStock: number, minimumThreshold: number): BomStockStatus {
  if (!Number.isFinite(currentStock) || currentStock <= 0) return 'out';
  if (Number.isFinite(minimumThreshold) && currentStock <= minimumThreshold) return 'low';
  return 'ok';
}

/**
 * Tính toán realtime bảng xem trước chi phí BOM, lãi gộp VND, Food Cost % và số suất tối đa.
 */
export function computeBomSummary(
  dishPrice: number,
  rows: BomEditableRow[],
  inventoryMap: Map<string, InventoryItemStock>
): BomSummaryPreview {
  let totalCostVnd = 0;
  let maxAvailableServings: number | null = null;
  let hasLowStockWarning = false;
  const previewRows: BomRowPreview[] = [];

  for (const row of rows) {
    const inv = inventoryMap.get(row.inventoryItemId);
    if (!inv) continue;

    const effectiveQuantity = calculateEffectiveQuantity(row.quantityRequired, row.wastageRate);
    const costPerUnit = inv.costPerUnit ?? 0;
    const lineCost = Math.round(effectiveQuantity * costPerUnit);
    totalCostVnd += lineCost;

    const currentStock = inv.currentStock ?? 0;
    const minimumThreshold = inv.minimumThreshold ?? 0;
    const stockStatus = resolveBomStockStatus(currentStock, minimumThreshold);
    if (stockStatus !== 'ok') {
      hasLowStockWarning = true;
    }

    const maxServings =
      effectiveQuantity > 0 && currentStock > 0
        ? Math.floor(currentStock / effectiveQuantity)
        : 0;
    maxAvailableServings =
      maxAvailableServings === null ? maxServings : Math.min(maxAvailableServings, maxServings);

    previewRows.push({
      inventoryItemId: inv.id,
      inventoryCode: inv.code ?? null,
      inventoryName: inv.name,
      unit: inv.unit,
      quantityRequired: row.quantityRequired,
      wastageRate: row.wastageRate,
      effectiveQuantity,
      costPerUnit,
      lineCost,
      currentStock,
      minimumThreshold,
      stockStatus,
      maxServingsFromIngredient: maxServings,
    });
  }

  const safePrice = Number.isFinite(dishPrice) && dishPrice > 0 ? dishPrice : 0;
  const grossProfitVnd = safePrice - totalCostVnd;
  const foodCostPercent = safePrice > 0 ? roundTo((totalCostVnd * 100) / safePrice, 2) : 0;

  return {
    rows: previewRows,
    totalCostVnd,
    grossProfitVnd,
    foodCostPercent,
    maxAvailableServings,
    hasLowStockWarning,
  };
}

/**
 * Validate danh sách dòng BOM trước khi gửi lên Backend.
 */
export function validateBomRows(rows: BomEditableRow[]): string | null {
  const seen = new Set<string>();
  for (const row of rows) {
    if (!row.inventoryItemId) {
      return 'Vui lòng chọn nguyên liệu cho tất cả các dòng';
    }
    if (seen.has(row.inventoryItemId)) {
      return 'Không được chọn trùng cùng một nguyên liệu trong công thức BOM';
    }
    seen.add(row.inventoryItemId);
    if (!Number.isFinite(row.quantityRequired) || row.quantityRequired < 0.001) {
      return 'Định lượng nguyên liệu phải lớn hơn hoặc bằng 0.001';
    }
    if (!Number.isFinite(row.wastageRate) || row.wastageRate < 0 || row.wastageRate > 100) {
      return 'Tỷ lệ hao hụt sơ chế phải nằm trong khoảng 0% đến 100%';
    }
  }
  return null;
}

/**
 * Phân loại màu sắc cảnh báo Food Cost % (F&B benchmark: <=30% tốt, 30-35% chú ý, >35% cao).
 */
export function getFoodCostTone(foodCostPercent: number): 'good' | 'warn' | 'high' {
  if (foodCostPercent > 35) return 'high';
  if (foodCostPercent > 30) return 'warn';
  return 'good';
}
