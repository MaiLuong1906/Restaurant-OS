'use client';

import * as React from 'react';
import {
  AlertTriangle,
  Check,
  Loader2,
  Lock,
  Plus,
  RotateCcw,
  Save,
  SlidersHorizontal,
  Trash2,
  UtensilsCrossed,
  X,
} from 'lucide-react';
import { formatVND } from '@/lib/utils';
import { ApiError } from '@/lib/api-client';
import { dishService } from '@/services/dishService';
import { InventoryItemStock } from '@/services/inventory';
import {
  BomEditableRow,
  DishBomResponse,
  InventoryStockRealtimeEvent,
} from '@/types/bom';
import { DishResponseDto } from '@/types/dish';
import {
  computeBomSummary,
  getFoodCostTone,
  validateBomRows,
} from '../bom-helpers';

export interface DishBomEditorProps {
  dish: DishResponseDto;
  canEditBom: boolean;
  latestStockEvent?: InventoryStockRealtimeEvent | null;
  reconnectSyncTick?: number;
  onNotify?: (message: string, type: 'success' | 'error') => void;
}

function formatQty(val: number): string {
  if (!Number.isFinite(val)) return '0';
  return Number(val.toFixed(3)).toString();
}

export function DishBomEditor({
  dish,
  canEditBom,
  latestStockEvent,
  reconnectSyncTick = 0,
  onNotify,
}: DishBomEditorProps) {
  const [bomData, setBomData] = React.useState<DishBomResponse | null>(null);
  const [inventoryItems, setInventoryItems] = React.useState<InventoryItemStock[]>([]);
  const [rows, setRows] = React.useState<BomEditableRow[]>([]);
  const [autoStockoutLock, setAutoStockoutLock] = React.useState<boolean>(true);
  const [isLoading, setIsLoading] = React.useState<boolean>(true);
  const [isSaving, setIsSaving] = React.useState<boolean>(false);
  const [loadError, setLoadError] = React.useState<string | null>(null);
  const [validationError, setValidationError] = React.useState<string | null>(null);

  // Chỉnh sửa nhanh ngưỡng tồn kho an toàn ngay trên dòng
  const [editingThresholdId, setEditingThresholdId] = React.useState<string | null>(null);
  const [thresholdDraft, setThresholdDraft] = React.useState<string>('');
  const [isSavingThreshold, setIsSavingThreshold] = React.useState<boolean>(false);

  const loadBomAndInventory = React.useCallback(async () => {
    setIsLoading(true);
    setLoadError(null);
    setValidationError(null);
    setEditingThresholdId(null);
    try {
      const [bomRes, invRes] = await Promise.all([
        dishService.getDishBom(dish.id),
        dishService.getInventoryItemsForBom(),
      ]);
      setBomData(bomRes);
      setInventoryItems(invRes);
      setAutoStockoutLock(bomRes.autoStockoutLock);
      setRows(
        bomRes.ingredients.map((ing) => ({
          inventoryItemId: ing.inventoryItemId,
          quantityRequired: ing.quantityRequired,
          wastageRate: ing.wastageRate,
        }))
      );
    } catch (err) {
      const msg =
        err instanceof ApiError
          ? err.message
          : 'Không thể tải dữ liệu công thức BOM. Vui lòng thử lại.';
      setLoadError(msg);
    } finally {
      setIsLoading(false);
    }
  }, [dish.id]);

  React.useEffect(() => {
    loadBomAndInventory();
  }, [loadBomAndInventory]);

  // Cập nhật realtime tồn kho / ngưỡng an toàn từ STOMP mà không ghi đè định lượng người dùng đang sửa
  React.useEffect(() => {
    if (!latestStockEvent) return;
    setInventoryItems((prev) =>
      prev.map((item) =>
        item.id === latestStockEvent.inventoryItemId
          ? {
            ...item,
            currentStock: latestStockEvent.currentStock,
            minimumThreshold: latestStockEvent.minimumThreshold,
            status: latestStockEvent.stockStatus,
          }
          : item
      )
    );
  }, [latestStockEvent]);

  const inventoryMap = React.useMemo(() => {
    const map = new Map<string, InventoryItemStock>();
    for (const item of inventoryItems) {
      map.set(item.id, item);
    }
    return map;
  }, [inventoryItems]);

  const summary = React.useMemo(
    () => computeBomSummary(dish.price, rows, inventoryMap),
    [dish.price, rows, inventoryMap]
  );

  // Kiểm tra xem có thay đổi chưa lưu so với bomData từ server không
  const hasChanges = React.useMemo(() => {
    if (!bomData) return false;
    if (autoStockoutLock !== bomData.autoStockoutLock) return true;
    if (rows.length !== bomData.ingredients.length) return true;
    const serverById = new Map(
      bomData.ingredients.map((ing) => [ing.inventoryItemId, ing])
    );
    for (const row of rows) {
      const orig = serverById.get(row.inventoryItemId);
      if (!orig) return true;
      if (
        Math.abs(orig.quantityRequired - row.quantityRequired) > 1e-6 ||
        Math.abs(orig.wastageRate - row.wastageRate) > 1e-6
      ) {
        return true;
      }
    }
    return false;
  }, [bomData, rows, autoStockoutLock]);

  // Reconnect REST Sync: đồng bộ lại tồn kho (và BOM nếu người dùng chưa sửa dở) khi WebSocket kết nối lại
  const hasChangesRef = React.useRef(false);
  hasChangesRef.current = hasChanges;
  const dishIdRef = React.useRef(dish.id);
  dishIdRef.current = dish.id;

  React.useEffect(() => {
    if (reconnectSyncTick <= 0) return;
    let cancelled = false;
    const targetDishId = dishIdRef.current;

    dishService
      .getInventoryItemsForBom()
      .then((freshInv) => {
        if (!cancelled) {
          setInventoryItems(freshInv);
        }
      })
      .catch(() => {});

    if (!hasChangesRef.current) {
      dishService
        .getDishBom(targetDishId)
        .then((freshBom) => {
          if (cancelled || hasChangesRef.current || dishIdRef.current !== targetDishId) {
            return;
          }
          setBomData(freshBom);
          setAutoStockoutLock(freshBom.autoStockoutLock);
          setRows(
            freshBom.ingredients.map((ing) => ({
              inventoryItemId: ing.inventoryItemId,
              quantityRequired: ing.quantityRequired,
              wastageRate: ing.wastageRate,
            }))
          );
        })
        .catch(() => {});
    }

    return () => {
      cancelled = true;
    };
  }, [reconnectSyncTick]);

  const handleAddRow = () => {
    const usedIds = new Set(rows.map((r) => r.inventoryItemId));
    const nextInv = inventoryItems.find((item) => !usedIds.has(item.id));
    if (!nextInv) return;
    setValidationError(null);
    setRows((prev) => [
      ...prev,
      {
        inventoryItemId: nextInv.id,
        quantityRequired: 0.1,
        wastageRate: 0,
      },
    ]);
  };

  const handleRemoveRow = (index: number) => {
    setValidationError(null);
    setRows((prev) => prev.filter((_, idx) => idx !== index));
  };

  const handleRowChange = (
    index: number,
    field: keyof BomEditableRow,
    value: string | number
  ) => {
    setValidationError(null);
    setRows((prev) => {
      const next = [...prev];
      next[index] = { ...next[index], [field]: value };
      return next;
    });
  };

  const handleReset = () => {
    if (!bomData) return;
    setValidationError(null);
    setAutoStockoutLock(bomData.autoStockoutLock);
    setRows(
      bomData.ingredients.map((ing) => ({
        inventoryItemId: ing.inventoryItemId,
        quantityRequired: ing.quantityRequired,
        wastageRate: ing.wastageRate,
      }))
    );
  };

  const handleSaveBom = async () => {
    const err = validateBomRows(rows);
    if (err) {
      setValidationError(err);
      return;
    }

    setIsSaving(true);
    setValidationError(null);
    try {
      const updated = await dishService.updateDishBom(dish.id, {
        autoStockoutLock,
        ingredients: rows.map((r) => ({
          inventoryItemId: r.inventoryItemId,
          quantityRequired: Number(r.quantityRequired),
          wastageRate: Number(r.wastageRate),
        })),
      });
      setBomData(updated);
      setAutoStockoutLock(updated.autoStockoutLock);
      setRows(
        updated.ingredients.map((ing) => ({
          inventoryItemId: ing.inventoryItemId,
          quantityRequired: ing.quantityRequired,
          wastageRate: ing.wastageRate,
        }))
      );
      onNotify?.(`Đã lưu công thức BOM cho "${dish.name}"`, 'success');
    } catch (e) {
      const msg = e instanceof ApiError ? e.message : 'Lỗi khi lưu công thức BOM';
      setValidationError(msg);
      onNotify?.(msg, 'error');
    } finally {
      setIsSaving(false);
    }
  };

  const startEditThreshold = (inv: InventoryItemStock) => {
    setEditingThresholdId(inv.id);
    setThresholdDraft(String(inv.minimumThreshold ?? 0));
  };

  const handleSaveThreshold = async (inventoryItemId: string) => {
    const trimmed = thresholdDraft.trim();
    if (!trimmed) {
      onNotify?.('Ngưỡng tồn kho tối thiểu không được để trống', 'error');
      return;
    }
    const parsed = Number(trimmed);
    if (!Number.isFinite(parsed) || parsed < 0) {
      onNotify?.('Ngưỡng tồn kho tối thiểu phải là số không âm', 'error');
      return;
    }
    setIsSavingThreshold(true);
    try {
      const updated = await dishService.updateInventoryThreshold(inventoryItemId, {
        minimumThreshold: parsed,
      });
      setInventoryItems((prev) =>
        prev.map((item) =>
          item.id === inventoryItemId
            ? {
              ...item,
              minimumThreshold: updated.minimumThreshold,
              status: updated.stockStatus,
            }
            : item
        )
      );
      setEditingThresholdId(null);
      onNotify?.(
        `Đã cập nhật ngưỡng an toàn "${updated.name}" thành ${formatQty(updated.minimumThreshold)} ${updated.unit}`,
        'success'
      );
    } catch (e) {
      const msg = e instanceof ApiError ? e.message : 'Lỗi cập nhật ngưỡng tồn kho';
      onNotify?.(msg, 'error');
    } finally {
      setIsSavingThreshold(false);
    }
  };

  if (isLoading) {
    return (
      <div className="flex-1 flex flex-col items-center justify-center py-12 text-stone-400">
        <Loader2 className="w-6 h-6 animate-spin mb-2 text-ops-brand" />
        <p className="text-xs font-mono uppercase tracking-wider">Đang tải công thức BOM...</p>
      </div>
    );
  }

  if (loadError) {
    return (
      <div className="flex-1 flex flex-col items-center justify-center py-10 px-4 border border-rose-200 bg-rose-50/60 rounded-xl text-center">
        <AlertTriangle className="w-6 h-6 text-rose-500 mb-2" />
        <p className="text-xs font-semibold text-rose-700 mb-3">{loadError}</p>
        <button
          type="button"
          onClick={loadBomAndInventory}
          className="px-3 py-1.5 bg-white border border-rose-200 hover:bg-rose-50 text-rose-700 rounded-lg font-mono text-xs font-bold uppercase cursor-pointer transition-colors"
        >
          Thử lại
        </button>
      </div>
    );
  }

  const foodCostTone = getFoodCostTone(summary.foodCostPercent);
  const foodCostColor =
    foodCostTone === 'high'
      ? 'text-rose-600'
      : foodCostTone === 'warn'
        ? 'text-amber-600'
        : 'text-emerald-700';

  return (
    <div className="flex-1 flex flex-col min-h-0 space-y-3">
      {/* Header BOM + Action Buttons */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <span className="font-mono text-xs uppercase tracking-wider font-bold text-stone-500">
            Công Thức Định Lượng BOM ({rows.length} nguyên liệu)
          </span>
          {!canEditBom && (
            <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-stone-100 text-stone-500 border border-stone-200 font-mono text-[10px] font-bold uppercase">
              <Lock className="w-3 h-3" />
              Chỉ xem
            </span>
          )}
        </div>

        {canEditBom && (
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={handleAddRow}
              disabled={rows.length >= inventoryItems.length || isSaving}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 bg-stone-100 hover:bg-stone-200 text-stone-700 border border-stone-200 rounded-lg font-mono text-xs font-bold uppercase cursor-pointer transition-colors disabled:opacity-40"
            >
              <Plus className="w-3.5 h-3.5" />
              Thêm Nguyên Liệu
            </button>

            {hasChanges && (
              <button
                type="button"
                onClick={handleReset}
                disabled={isSaving}
                className="inline-flex items-center gap-1 px-2.5 py-1.5 bg-white hover:bg-stone-100 text-stone-600 border border-stone-200 rounded-lg font-mono text-xs font-bold uppercase cursor-pointer transition-colors disabled:opacity-40"
              >
                <RotateCcw className="w-3.5 h-3.5" />
                Hủy
              </button>
            )}

            <button
              type="button"
              onClick={handleSaveBom}
              disabled={!hasChanges || isSaving}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 bg-ops-brand hover:bg-ops-brand/90 text-white rounded-lg font-mono text-xs font-bold uppercase cursor-pointer transition-colors disabled:opacity-40"
            >
              {isSaving ? (
                <Loader2 className="w-3.5 h-3.5 animate-spin" />
              ) : (
                <Save className="w-3.5 h-3.5" />
              )}
              Lưu BOM
            </button>
          </div>
        )}
      </div>

      {/* KPI Summary Cards */}
      <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5">
        <div className="p-2.5 rounded-xl bg-stone-50 border border-stone-200">
          <p className="font-mono text-[10px] uppercase tracking-wider text-stone-500 font-bold">
            Tổng Giá Vốn
          </p>
          <p className="font-mono text-sm font-extrabold text-stone-900 mt-0.5">
            {formatVND(summary.totalCostVnd)}
          </p>
        </div>

        <div className="p-2.5 rounded-xl bg-stone-50 border border-stone-200">
          <p className="font-mono text-[10px] uppercase tracking-wider text-stone-500 font-bold">
            Lợi Nhuận Gộp
          </p>
          <p
            className={`font-mono text-sm font-extrabold mt-0.5 ${summary.grossProfitVnd < 0 ? 'text-rose-600' : 'text-emerald-700'
              }`}
          >
            {formatVND(summary.grossProfitVnd)}
          </p>
        </div>

        <div className="p-2.5 rounded-xl bg-stone-50 border border-stone-200">
          <p className="font-mono text-[10px] uppercase tracking-wider text-stone-500 font-bold">
            Food Cost %
          </p>
          <p className={`font-mono text-sm font-extrabold mt-0.5 ${foodCostColor}`}>
            {summary.foodCostPercent.toFixed(2)}%
          </p>
        </div>

        <div
          className={`p-2.5 rounded-xl border ${summary.hasLowStockWarning
            ? 'bg-amber-50 border-amber-200'
            : 'bg-stone-50 border-stone-200'
            }`}
        >
          <p className="font-mono text-[10px] uppercase tracking-wider text-stone-500 font-bold">
            Suất Tối Đa
          </p>
          <p className="font-mono text-sm font-extrabold text-stone-900 mt-0.5">
            {summary.maxAvailableServings === null
              ? '—'
              : `${summary.maxAvailableServings} suất`}
          </p>
        </div>
      </div>

      {/* Auto Stockout Lock Toggle */}
      <div className="flex items-center justify-between gap-3 px-3 py-2 rounded-xl bg-stone-50 border border-stone-200">
        <div className="min-w-0">
          <p className="text-xs font-bold text-stone-800">
            Tự động khóa hết món khi thiếu nguyên liệu
          </p>
        </div>
        <button
          type="button"
          role="switch"
          aria-checked={autoStockoutLock}
          disabled={!canEditBom || isSaving}
          onClick={() => setAutoStockoutLock((prev) => !prev)}
          className={`relative inline-flex h-5 w-9 shrink-0 items-center rounded-full transition-colors ${autoStockoutLock ? 'bg-ops-brand' : 'bg-stone-300'
            } ${canEditBom ? 'cursor-pointer' : 'opacity-60 cursor-not-allowed'}`}
        >
          <span
            className={`inline-block h-3.5 w-3.5 transform rounded-full bg-white transition-transform ${autoStockoutLock ? 'translate-x-4.5' : 'translate-x-1'
              }`}
          />
        </button>
      </div>

      {/* Validation Error Banner */}
      {validationError && (
        <div className="flex items-center gap-2 px-3 py-2 rounded-xl bg-rose-50 border border-rose-200 text-rose-700 text-xs font-semibold">
          <AlertTriangle className="w-4 h-4 shrink-0" />
          <span>{validationError}</span>
        </div>
      )}

      {/* BOM Ingredients Table */}
      {rows.length === 0 ? (
        <div className="flex-1 flex flex-col items-center justify-center border-2 border-dashed border-stone-200 rounded-xl py-10 px-4 text-center">
          <UtensilsCrossed className="w-8 h-8 text-stone-300 mb-2" />
          <p className="text-sm font-semibold text-stone-500">
            Chưa có định lượng nguyên liệu cho món này
          </p>
          <p className="text-xs text-stone-400 mt-1">
            {canEditBom
              ? 'Bấm "Thêm Nguyên Liệu" để thiết lập công thức BOM và tự động trừ kho từ KDS.'
              : 'Chủ nhà hàng chưa thiết lập công thức BOM cho món này.'}
          </p>
        </div>
      ) : (
        <div className="overflow-x-auto border border-stone-200 rounded-xl">
          <table className="w-full text-left border-collapse text-xs">
            <thead>
              <tr className="bg-stone-50 border-b border-stone-200 font-mono text-[10px] text-stone-500 uppercase tracking-wider">
                <th className="py-2.5 px-3">Nguyên liệu</th>
                <th className="py-2.5 px-2 text-center w-24">Định lượng</th>
                <th className="py-2.5 px-2 text-center w-20">Hao hụt %</th>
                <th className="py-2.5 px-2 text-right">Thực dùng</th>
                <th className="py-2.5 px-2 text-right">Giá vốn</th>
                <th className="py-2.5 px-3 text-right w-[156px] min-w-[156px]">Tồn / Ngưỡng</th>
                {canEditBom && <th className="py-2.5 px-2 w-12" />}
              </tr>
            </thead>
            <tbody className="divide-y divide-stone-100">
              {rows.map((row, index) => {
                const usedIds = new Set(
                  rows.map((r, i) => (i !== index ? r.inventoryItemId : ''))
                );
                const inv = inventoryMap.get(row.inventoryItemId);
                const preview = summary.rows.find(
                  (p) => p.inventoryItemId === row.inventoryItemId
                );

                const statusBadge =
                  preview?.stockStatus === 'out'
                    ? 'bg-rose-100 text-rose-700 border-rose-200'
                    : preview?.stockStatus === 'low'
                      ? 'bg-amber-100 text-amber-700 border-amber-200'
                      : 'bg-emerald-50 text-emerald-700 border-emerald-200';

                const isEditingThr = editingThresholdId === row.inventoryItemId;

                return (
                  <tr key={`${row.inventoryItemId}-${index}`} className="hover:bg-stone-50/70">
                    {/* Ingredient Selector */}
                    <td className="py-2.5 px-3 min-w-[160px]">
                      {canEditBom ? (
                        <select
                          value={row.inventoryItemId}
                          onChange={(e) =>
                            handleRowChange(index, 'inventoryItemId', e.target.value)
                          }
                          className="w-full px-2 py-1.5 bg-white border border-stone-200 rounded-lg text-xs font-semibold text-stone-900 focus:outline-none focus:border-ops-brand"
                        >
                          {inventoryItems
                            .filter(
                              (it) => it.id === row.inventoryItemId || !usedIds.has(it.id)
                            )
                            .map((it) => (
                              <option key={it.id} value={it.id}>
                                {it.name} ({it.unit})
                              </option>
                            ))}
                        </select>
                      ) : (
                        <div>
                          <strong className="text-stone-900 font-semibold block">
                            {inv?.name ?? 'Nguyên liệu'}
                          </strong>
                          <span className="text-[11px] text-stone-400">
                            Đơn vị: {inv?.unit ?? '—'}
                          </span>
                        </div>
                      )}
                    </td>

                    {/* Quantity Required */}
                    <td className="py-2.5 px-2 text-center">
                      {canEditBom ? (
                        <div className="inline-flex items-center gap-1">
                          <input
                            type="number"
                            step="0.001"
                            min="0.001"
                            value={row.quantityRequired}
                            onChange={(e) =>
                              handleRowChange(
                                index,
                                'quantityRequired',
                                parseFloat(e.target.value) || 0
                              )
                            }
                            className="w-20 px-2 py-1 bg-white border border-stone-200 rounded-lg font-mono text-xs font-bold text-center text-stone-900 focus:outline-none focus:border-ops-brand"
                          />
                          <span className="text-[10px] font-mono text-stone-400">
                            {inv?.unit}
                          </span>
                        </div>
                      ) : (
                        <span className="font-mono font-bold text-stone-800">
                          {formatQty(row.quantityRequired)} {inv?.unit}
                        </span>
                      )}
                    </td>

                    {/* Wastage Rate % */}
                    <td className="py-2.5 px-2 text-center">
                      {canEditBom ? (
                        <input
                          type="number"
                          step="0.5"
                          min="0"
                          max="100"
                          value={row.wastageRate}
                          onChange={(e) =>
                            handleRowChange(
                              index,
                              'wastageRate',
                              Math.max(0, Math.min(100, parseFloat(e.target.value) || 0))
                            )
                          }
                          className="w-16 px-2 py-1 bg-white border border-stone-200 rounded-lg font-mono text-xs font-bold text-center text-stone-900 focus:outline-none focus:border-ops-brand"
                        />
                      ) : (
                        <span className="font-mono text-stone-700">
                          {row.wastageRate}%
                        </span>
                      )}
                    </td>

                    {/* Effective Quantity */}
                    <td className="py-2.5 px-2 text-right font-mono text-stone-700 whitespace-nowrap">
                      {preview ? `${formatQty(preview.effectiveQuantity)} ${preview.unit}` : '—'}
                    </td>

                    {/* Line Cost VND */}
                    <td className="py-2.5 px-2 text-right font-mono font-bold text-stone-900 whitespace-nowrap">
                      {preview ? formatVND(preview.lineCost) : '—'}
                    </td>

                    {/* Current Stock / Minimum Threshold */}
                    <td className="py-2.5 px-3 text-right whitespace-nowrap w-[156px] min-w-[156px]">
                      {inv && (
                        <div className="flex flex-col items-stretch gap-1.5 w-[132px] ml-auto">
                          <span
                            className={`px-2.5 py-1 rounded-md border font-mono text-xs font-bold text-center ${statusBadge}`}
                          >
                            {formatQty(inv.currentStock)} / {formatQty(inv.minimumThreshold)}{' '}
                            {inv.unit}
                          </span>

                          {canEditBom && !isEditingThr && (
                            <button
                              type="button"
                              onClick={() => startEditThreshold(inv)}
                              className="inline-flex items-center justify-center gap-1.5 px-2.5 py-1 rounded-md border border-stone-200 bg-white text-xs font-mono font-semibold text-stone-600 hover:border-ops-brand hover:text-ops-brand hover:bg-stone-50 cursor-pointer transition-colors"
                              title="Chỉnh ngưỡng tồn kho an toàn"
                            >
                              <SlidersHorizontal className="w-3.5 h-3.5 shrink-0" />
                              Sửa ngưỡng
                            </button>
                          )}

                          {canEditBom && isEditingThr && (
                            <div className="flex items-center justify-between gap-1">
                              <input
                                type="number"
                                step="0.1"
                                min="0"
                                value={thresholdDraft}
                                onChange={(e) => setThresholdDraft(e.target.value)}
                                className="w-[70px] px-2 py-1 bg-white border border-ops-brand rounded-md font-mono text-xs font-bold text-right text-stone-900 focus:outline-none"
                              />
                              <div className="inline-flex items-center gap-1">
                                <button
                                  type="button"
                                  disabled={isSavingThreshold}
                                  onClick={() => handleSaveThreshold(inv.id)}
                                  className="p-1.5 bg-emerald-600 text-white rounded-md hover:bg-emerald-700 cursor-pointer disabled:opacity-40"
                                  title="Lưu ngưỡng"
                                >
                                  <Check className="w-3.5 h-3.5" />
                                </button>
                                <button
                                  type="button"
                                  disabled={isSavingThreshold}
                                  onClick={() => setEditingThresholdId(null)}
                                  className="p-1.5 bg-stone-200 text-stone-700 rounded-md hover:bg-stone-300 cursor-pointer"
                                  title="Hủy"
                                >
                                  <X className="w-3.5 h-3.5" />
                                </button>
                              </div>
                            </div>
                          )}
                        </div>
                      )}
                    </td>

                    {/* Remove Button */}
                    {canEditBom && (
                      <td className="py-2.5 px-2 text-center w-12">
                        <button
                          type="button"
                          onClick={() => handleRemoveRow(index)}
                          className="p-2 text-stone-400 hover:text-rose-600 hover:bg-rose-50 rounded-lg transition-colors cursor-pointer"
                          title="Xóa nguyên liệu"
                        >
                          <Trash2 className="w-4 h-4" />
                        </button>
                      </td>
                    )}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
