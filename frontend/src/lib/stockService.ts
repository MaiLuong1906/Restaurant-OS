import {
  DishBom,
  PrepBatch,
  StockCountItemInput,
  StockCountSession,
  StockItem,
  StockItemStatus,
  StockItemWithStatus,
  YieldAndMax,
  RecordStockCountResult,
  IngredientCountItem,
  IngredientCountInput,
  IngredientCountResult,
} from '../types';
import {
  MOCK_STOCK_ITEMS,
  kdsService,
  deepClone,
  createNotFoundError,
  createValidationError,
} from '../services/mock';
import { fetchApi } from './api-client';
import { generateIdempotencyKey } from './utils';

interface ApiStockItemDto {
  id: string;
  name: string;
  portions?: number | null;
  manualOut?: boolean | null;
  autoOut?: boolean | null;
  bom?: DishBom | number | null;
  status?: string | null;
  batchCooked?: boolean | null;
  meta?: StockItem['meta'];
}

function isDishBom(value: unknown): value is DishBom {
  return (
    typeof value === 'object' &&
    value !== null &&
    'rawKg' in value &&
    'preppedKg' in value &&
    'grams' in value &&
    typeof (value as DishBom).rawKg === 'number' &&
    typeof (value as DishBom).preppedKg === 'number' &&
    typeof (value as DishBom).grams === 'number'
  );
}

export function normalizeApiStockStatus(
  rawStatus: string | null | undefined,
  item: StockItem
): StockItemStatus {
  const normalized = (rawStatus || '').trim().toLowerCase();
  if (normalized === 'out' || normalized === 'hết') {
    return 'out';
  }
  if (normalized === 'low' || normalized === 'sắp hết') {
    return 'low';
  }
  if (normalized === 'ok' || normalized === 'đủ') {
    return 'ok';
  }
  return deriveStockStatus(item);
}

export function normalizeApiStockItem(raw: ApiStockItemDto): StockItemWithStatus {
  const baseItem: StockItem = {
    id: String(raw.id),
    name: raw.name,
    portions: typeof raw.portions === 'number' ? raw.portions : 0,
    manualOut: Boolean(raw.manualOut),
    autoOut: Boolean(raw.autoOut),
    batchCooked: Boolean(raw.batchCooked),
    bom: isDishBom(raw.bom) ? raw.bom : null,
    ...(raw.meta ? { meta: raw.meta } : {}),
  };

  return {
    ...baseItem,
    status: normalizeApiStockStatus(raw.status, baseItem),
  };
}

export function calculateYieldAndMax(
  rawKg: number,
  preppedKg: number,
  gramsPerPortion: number
): YieldAndMax {
  if (
    !Number.isFinite(rawKg) ||
    !Number.isFinite(preppedKg) ||
    !Number.isFinite(gramsPerPortion) ||
    rawKg <= 0 ||
    preppedKg < 0 ||
    gramsPerPortion <= 0
  ) {
    throw createValidationError(
      'Thông số sơ chế không hợp lệ (rawKg > 0, preppedKg >= 0, gramsPerPortion > 0)'
    );
  }

  const yieldPercent = Math.round((preppedKg / rawKg) * 100);
  const maxPortions = Math.floor((preppedKg * 1000) / gramsPerPortion);

  return {
    yieldPercent,
    maxPortions,
  };
}

export function deriveStockStatus(item: StockItem): StockItemStatus {
  if (item.manualOut || item.autoOut || item.portions === 0) {
    return 'out';
  }
  if (item.portions <= 3) {
    return 'low';
  }
  return 'ok';
}


const UUID_PATTERN = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/gi;

/** Lỗi hiển thị cho bếp: giữ thông điệp nghiệp vụ, bỏ mã định danh kỹ thuật. */
export function friendlyStockError(err: unknown, fallback: string): Error {
  const raw = err instanceof Error ? err.message : '';
  const cleaned = raw
    .replace(UUID_PATTERN, '')
    .replace(/StockItem/g, 'món')
    .replace(/\s*:\s*$/, '')
    .replace(/\s{2,}/g, ' ')
    .trim();
  if (!cleaned || /không tìm thấy món/i.test(cleaned)) {
    return new Error(fallback);
  }
  return new Error(cleaned);
}

export interface StockServiceOptions {
  live?: boolean;
}

export class StockService {
  private items: StockItem[];
  private prepBatches: PrepBatch[] = [];
  private countHistory: RecordStockCountResult[] = [];
  private readonly liveOverride?: boolean;

  constructor(options?: StockServiceOptions) {
    this.items = deepClone(MOCK_STOCK_ITEMS as StockItem[]);
    this.liveOverride = options?.live;
  }

  private isLiveMode(): boolean {
    return this.liveOverride ?? process.env.NEXT_PUBLIC_KDS_MODE === 'live';
  }

  /**
   * Reset helper phục vụ cho test isolate
   */
  reset(): void {
    this.items = deepClone(MOCK_STOCK_ITEMS as StockItem[]);
    this.prepBatches = [];
    this.countHistory = [];
  }

  /**
   * Danh sách tồn kho theo món kèm trạng thái phái sinh
   */
  async getStockItems(): Promise<StockItemWithStatus[]> {
    if (this.isLiveMode()) {
      const data = await fetchApi<ApiStockItemDto[]>('/kds/stock');
      return (data || []).map(normalizeApiStockItem);
    }

    return this.items.map((item) => ({
      ...deepClone(item),
      status: deriveStockStatus(item),
    }));
  }

  async getStockItemById(dishId: string): Promise<StockItemWithStatus> {
    if (this.isLiveMode()) {
      const data = await fetchApi<ApiStockItemDto>(
        `/kds/stock/${encodeURIComponent(dishId)}`
      );
      return normalizeApiStockItem(data);
    }

    const item = this.items.find((i) => i.id === dishId);
    if (!item) {
      throw createNotFoundError('StockItem', dishId);
    }
    return {
      ...deepClone(item),
      status: deriveStockStatus(item),
    };
  }

  /**
   * Danh sách mẻ sơ chế trong ca hiện tại
   */
  async getPrepBatches(): Promise<PrepBatch[]> {
    if (this.isLiveMode()) {
      const data = await fetchApi<PrepBatch[]>('/kds/prep-batches');
      return data || [];
    }

    return deepClone(this.prepBatches);
  }

  /**
   * Nhập thêm số phần sau sơ chế (đầu ca hoặc giữa ca)
   */
  async addPortions(
    dishId: string,
    quantity: number,
    preppedKg?: number,
    rawKg?: number,
    idempotencyKey?: string
  ): Promise<StockItemWithStatus> {
    if (!Number.isInteger(quantity) || quantity <= 0) {
      throw createValidationError('Số phần nhập thêm phải là số nguyên dương lớn hơn 0');
    }

    if (this.isLiveMode()) {
      const batch = await fetchApi<PrepBatch>('/kds/prep-batches', {
        method: 'POST',
        headers: {
          'X-Idempotency-Key': idempotencyKey || generateIdempotencyKey(),
        },
        body: JSON.stringify({
          dishId,
          portions: quantity,
        }),
      });

      try {
        return await this.getStockItemById(dishId);
      } catch {
        const fallbackItem: StockItem = {
          id: batch.dishId || dishId,
          name: batch.dishName || '',
          portions: batch.portions,
          manualOut: false,
          autoOut: false,
          bom: null,
        };
        return {
          ...fallbackItem,
          status: deriveStockStatus(fallbackItem),
        };
      }
    }

    const item = this.items.find((i) => i.id === dishId);
    if (!item) {
      throw createNotFoundError('StockItem', dishId);
    }

    if (item.bom) {
      const effectivePreppedKg = preppedKg !== undefined ? preppedKg : item.bom.preppedKg;
      const effectiveRawKg = rawKg !== undefined ? rawKg : item.bom.rawKg;

      const { maxPortions } = calculateYieldAndMax(
        effectiveRawKg,
        effectivePreppedKg,
        item.bom.grams
      );

      if (item.portions + quantity > maxPortions) {
        throw createValidationError(
          `Vượt quá số phần tối đa (${maxPortions} phần) tính từ kg đã lọc (${effectivePreppedKg} kg). Tối đa chỉ có thể nhập thêm ${Math.max(
            0,
            maxPortions - item.portions
          )} phần.`
        );
      }

      // Cập nhật lại số kg thực tế trong BOM nếu có truyền vào
      if (preppedKg !== undefined) item.bom.preppedKg = preppedKg;
      if (rawKg !== undefined) item.bom.rawKg = rawKg;
    }

    item.portions += quantity;

    this.prepBatches.unshift({
      id: `prep-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      dishId: item.id,
      dishName: item.name,
      portions: quantity,
      createdAt: new Date().toISOString(),
    });

    // Tự động gỡ cờ hết món nếu có
    const wasOut = item.manualOut || item.autoOut;
    item.manualOut = false;
    item.autoOut = false;

    // Đồng bộ sang kdsService nếu đang ở trạng thái hết món
    if (wasOut) {
      try {
        await kdsService.reopenDish(
          dishId,
          item.portions,
          `reopen-from-stock-${dishId}-${Date.now()}`
        );
      } catch {
        // kdsService có thể chưa có món này nếu là món độc lập, bỏ qua lỗi đồng bộ
      }
    }

    return {
      ...deepClone(item),
      status: deriveStockStatus(item),
    };
  }

  /**
   * Báo hết món thủ công (nối sang kdsService.markSoldOut)
   */
  async markSoldOut(dishId: string, idempotencyKey?: string): Promise<StockItemWithStatus> {
    if (this.isLiveMode()) {
      try {
        await fetchApi(`/dishes/${encodeURIComponent(dishId)}/availability`, {
          method: 'PATCH',
          headers: {
            'X-Idempotency-Key':
              idempotencyKey || `soldout-from-stock-${dishId}-${Date.now()}`,
          },
          body: JSON.stringify({
            isAvailable: false,
            soldOutReason: 'Bếp báo hết món',
          }),
        });
        return await this.getStockItemById(dishId);
      } catch (err) {
        throw friendlyStockError(
          err,
          'Không báo hết món được. Vui lòng tải lại trang rồi thử lại.'
        );
      }
    }

    const item = this.items.find((i) => i.id === dishId);
    if (!item) {
      throw new Error('Không tìm thấy món trong tồn kho. Vui lòng tải lại trang rồi thử lại.');
    }

    item.manualOut = true;

    try {
      await kdsService.markSoldOut(
        dishId,
        idempotencyKey || `soldout-from-stock-${dishId}-${Date.now()}`
      );
    } catch {
      // Bỏ qua nếu dishId không tồn tại trong mockKdsService cũ
    }

    return {
      ...deepClone(item),
      status: deriveStockStatus(item),
    };
  }

  /**
   * Mở bán lại món (nối sang kdsService.reopenDish)
   */
  async reopenDish(
    dishId: string,
    quantity: number,
    idempotencyKey?: string
  ): Promise<StockItemWithStatus> {
    if (!Number.isInteger(quantity) || quantity <= 0) {
      throw createValidationError('Số lượng mở bán lại phải là số nguyên dương lớn hơn 0');
    }

    if (this.isLiveMode()) {
      try {
        await fetchApi(`/dishes/${encodeURIComponent(dishId)}/availability`, {
          method: 'PATCH',
          headers: {
            'X-Idempotency-Key':
              idempotencyKey || `reopen-from-stock-${dishId}-${Date.now()}`,
          },
          body: JSON.stringify({
            isAvailable: true,
            soldOutReason: null,
          }),
        });
        return await this.getStockItemById(dishId);
      } catch (err) {
        throw friendlyStockError(
          err,
          'Không mở bán lại món được. Vui lòng tải lại trang rồi thử lại.'
        );
      }
    }

    const item = this.items.find((i) => i.id === dishId);
    if (!item) {
      throw new Error('Không tìm thấy món trong tồn kho. Vui lòng tải lại trang rồi thử lại.');
    }

    if (item.bom) {
      const { maxPortions } = calculateYieldAndMax(
        item.bom.rawKg,
        item.bom.preppedKg,
        item.bom.grams
      );
      if (quantity > maxPortions) {
        throw createValidationError(
          `Số phần mở bán lại (${quantity}) vượt quá tối đa (${maxPortions})`
        );
      }
    }

    item.portions = quantity;
    item.manualOut = false;
    item.autoOut = false;

    try {
      await kdsService.reopenDish(
        dishId,
        quantity,
        idempotencyKey || `reopen-from-stock-${dishId}-${Date.now()}`
      );
    } catch {
      // Bỏ qua nếu dishId không tồn tại trong mockKdsService cũ
    }

    return {
      ...deepClone(item),
      status: deriveStockStatus(item),
    };
  }

  /**
   * Kiểm đếm cuối ca — đối chiếu hệ thống với số thực tế
   */
  async recordStockCount(
    counts: Record<string, number>,
    reasons: Record<string, string>,
    countedBy?: string
  ): Promise<RecordStockCountResult> {
    if (this.isLiveMode()) {
      const payloadItems: StockCountItemInput[] = [];

      for (const [itemId, actualPortions] of Object.entries(counts)) {
        if (!Number.isInteger(actualPortions) || actualPortions < 0) {
          throw createValidationError('Số lượng đếm thực tế phải là số nguyên không âm');
        }

        const rawReason = reasons[itemId];
        const trimmedReason = rawReason !== undefined ? rawReason.trim() : '';
        if (rawReason !== undefined && trimmedReason.length > 0) {
          if (trimmedReason.length < 5 || trimmedReason.length > 200) {
            throw createValidationError('Lý do chênh lệch phải từ 5 đến 200 ký tự');
          }
        } else if (rawReason !== undefined && rawReason !== '') {
          throw createValidationError('Lý do chênh lệch phải từ 5 đến 200 ký tự');
        }

        payloadItems.push({
          itemId,
          actualPortions,
          ...(trimmedReason ? { reason: trimmedReason } : {}),
        });
      }

      if (payloadItems.length === 0) {
        throw createValidationError('Danh sách kiểm kho không được để trống');
      }

      const session = await fetchApi<StockCountSession>('/kds/stock-counts', {
        method: 'POST',
        headers: {
          'X-Idempotency-Key': generateIdempotencyKey(),
        },
        body: JSON.stringify({
          items: payloadItems,
          countedBy: countedBy?.trim() || 'KDS Staff',
        }),
      });

      const sessionItems = session.items || [];
      return {
        countedAt: session.countedAt,
        totalDishes: sessionItems.length,
        discrepanciesCount: sessionItems.filter((i) => i.variance !== 0).length,
        items: sessionItems.map((i) => ({
          dishId: String(i.itemId),
          dishName: String(i.itemId),
          systemPortions: i.theoreticalPortions,
          countedPortions: i.actualPortions,
          difference: i.variance,
          reason: i.reason || undefined,
          countedAt: session.countedAt,
        })),
      };
    }

    const snapshots: {
      dishId: string;
      dishName: string;
      systemPortions: number;
      countedPortions: number;
      difference: number;
      reason?: string;
    }[] = [];

    const unexplainedDishes: string[] = [];
    const invalidLengthDishes: string[] = [];

    for (const [dishId, countVal] of Object.entries(counts)) {
      const item = this.items.find((i) => i.id === dishId);
      if (!item) {
        throw createNotFoundError('StockItem', dishId);
      }
      if (!Number.isInteger(countVal) || countVal < 0) {
        throw createValidationError(
          `Số lượng đếm thực tế của món ${item.name} phải là số nguyên không âm`
        );
      }

      const diff = countVal - item.portions;
      const reason = reasons[dishId]?.trim();

      if (diff !== 0) {
        if (!reason) {
          unexplainedDishes.push(item.name);
        } else if (reason.length < 5 || reason.length > 200) {
          invalidLengthDishes.push(item.name);
        }
      }

      snapshots.push({
        dishId: item.id,
        dishName: item.name,
        systemPortions: item.portions,
        countedPortions: countVal,
        difference: diff,
        reason: reason || undefined,
      });
    }

    if (unexplainedDishes.length > 0) {
      throw createValidationError(
        `Chưa ghi lý do chênh lệch cho các món: ${unexplainedDishes.join(', ')}. Bắt buộc phải có lý do khi phát sinh thừa/thiếu.`
      );
    }

    if (invalidLengthDishes.length > 0) {
      throw createValidationError(
        `Lý do chênh lệch phải từ 5 đến 200 ký tự cho các món: ${invalidLengthDishes.join(', ')}.`
      );
    }

    // Áp dụng số lượng đếm thực tế
    const nowIso = new Date().toISOString();
    for (const snapshot of snapshots) {
      const item = this.items.find((i) => i.id === snapshot.dishId)!;
      item.portions = snapshot.countedPortions;
      if (item.portions === 0) {
        item.autoOut = true;
      }
    }

    const result: RecordStockCountResult = {
      countedAt: nowIso,
      totalDishes: snapshots.length,
      discrepanciesCount: snapshots.filter((s) => s.difference !== 0).length,
      items: snapshots.map((s) => ({ ...s, countedAt: nowIso })),
    };

    this.countHistory.push(deepClone(result));
    return deepClone(result);
  }

  /**
   * Lịch sử phiên kiểm kho trong ca
   */

  /** Kiểm đếm cuối ca bếp: nguyên liệu + bán thành phẩm kèm số hệ thống. */
  async getIngredientCountItems(): Promise<IngredientCountItem[]> {
    if (this.isLiveMode()) {
      const data = await fetchApi<IngredientCountItem[]>('/kds/ingredient-counts/items');
      return data || [];
    }
    return [];
  }

  async recordIngredientCount(
    items: IngredientCountInput[],
    countedBy?: string
  ): Promise<IngredientCountResult> {
    if (this.isLiveMode()) {
      try {
        return await fetchApi<IngredientCountResult>('/kds/ingredient-counts', {
          method: 'POST',
          body: JSON.stringify({ items, countedBy: countedBy?.trim() || 'Bếp chính' }),
        });
      } catch (err) {
        throw friendlyStockError(err, 'Không ghi nhận kiểm đếm nguyên liệu được. Vui lòng thử lại.');
      }
    }
    return {
      countedAt: new Date().toISOString(),
      countedBy: countedBy || 'Bếp chính',
      totalItems: items.length,
      discrepancies: 0,
      items: [],
      dishPortions: [],
    };
  }

  /** Bếp chỉnh trực tiếp số phần còn lại của món (tăng/giảm). */
  async adjustDishPortions(
    dishId: string,
    portions: number,
    reason?: string
  ): Promise<{ dishName: string; oldPortions: number; newPortions: number; status: string }> {
    if (this.isLiveMode()) {
      try {
        return await fetchApi(`/kds/stock/${encodeURIComponent(dishId)}/portions`, {
          method: 'PATCH',
          body: JSON.stringify({ portions, reason: reason?.trim() || undefined }),
        });
      } catch (err) {
        throw friendlyStockError(err, 'Không chỉnh số phần được. Vui lòng thử lại.');
      }
    }
    const item = this.items.find((i) => i.id === dishId);
    const oldPortions = item?.portions ?? 0;
    if (item) item.portions = portions;
    return {
      dishName: item?.name ?? '',
      oldPortions,
      newPortions: portions,
      status: portions === 0 ? 'hết' : 'đủ',
    };
  }

  async getStockCounts(): Promise<StockCountSession[]> {
    if (this.isLiveMode()) {
      const data = await fetchApi<StockCountSession[]>('/kds/stock-counts');
      return data || [];
    }

    return this.countHistory.map((entry, idx) => ({
      id: `mock-count-${idx + 1}`,
      countedAt: entry.countedAt,
      countedBy: 'KDS Staff',
      items: entry.items.map((item) => ({
        itemId: item.dishId,
        theoreticalPortions: item.systemPortions,
        actualPortions: item.countedPortions,
        variance: item.difference,
        reason: item.reason ?? null,
      })),
    }));
  }

  getCountHistory(): RecordStockCountResult[] {
    return deepClone(this.countHistory);
  }
}

export const stockService = new StockService();
