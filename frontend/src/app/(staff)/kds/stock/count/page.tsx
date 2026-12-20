'use client';

import React, { useEffect, useState, useMemo, Suspense } from 'react';
import Link from 'next/link';
import { useRouter, useSearchParams } from 'next/navigation';
import { stockService } from '../../../../../lib/stockService';
import { useAuthStore } from '../../../../../stores/useAuthStore';
import {
  IngredientCountItem,
  IngredientCountResult,
  StockItemWithStatus,
} from '../../../../../types';
import { buildStockHref } from '../stock-helpers';

const REASON_OPTIONS = [
  'Hao hụt sơ chế',
  'Rơi đổ lúc phục vụ',
  'Cháy hỏng khi chế biến',
  'Nguyên liệu hết hạn',
  'Nhập kho ghi thiếu',
  'Lý do khác',
];

/** Lệch quá ngưỡng (10% số hệ thống hoặc 0,05 đơn vị) bắt buộc chọn lý do. */
export function varianceNeedsReason(theoretical: number, variance: number): boolean {
  return Math.abs(variance) > Math.max(Math.abs(theoretical) * 0.1, 0.05);
}

function fmt(n: number): string {
  return Number(n.toFixed(3)).toLocaleString('vi-VN', { maximumFractionDigits: 3 });
}

function StockCountContent() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const stockBackHref = buildStockHref('/kds/stock', searchParams.get('from'));
  const staffUser = useAuthStore((s) => s.staffUser);

  const [items, setItems] = useState<IngredientCountItem[]>([]);
  const [batchDishes, setBatchDishes] = useState<StockItemWithStatus[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [countedMap, setCountedMap] = useState<Record<string, string>>({});
  const [reasonsMap, setReasonsMap] = useState<Record<string, string>>({});
  const [actionsMap, setActionsMap] = useState<Record<string, 'CARRY_FORWARD' | 'DISCARD'>>({});
  const [expiryMap, setExpiryMap] = useState<Record<string, string>>({});
  const [batchCountedMap, setBatchCountedMap] = useState<Record<string, string>>({});
  const [submitting, setSubmitting] = useState(false);
  const [result, setResult] = useState<IngredientCountResult | null>(null);

  useEffect(() => {
    let active = true;
    Promise.all([
      stockService.getIngredientCountItems(),
      stockService.getStockItems().catch(() => [] as StockItemWithStatus[]),
    ])
      .then(([data, stockItems]) => {
        if (!active) return;
        setItems(data);
        const batch = stockItems.filter((i) => i.batchCooked);
        setBatchDishes(batch);
        const counted: Record<string, string> = {};
        const actions: Record<string, 'CARRY_FORWARD' | 'DISCARD'> = {};
        for (const item of data) {
          counted[item.id] = String(item.theoreticalStock);
          actions[item.id] = 'CARRY_FORWARD';
        }
        setCountedMap(counted);
        setActionsMap(actions);
        const batchCounted: Record<string, string> = {};
        for (const dish of batch) batchCounted[dish.id] = String(dish.portions);
        setBatchCountedMap(batchCounted);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setError(err instanceof Error ? err.message : 'Lỗi tải danh sách kiểm đếm');
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, []);

  const rows = useMemo(
    () =>
      items.map((item) => {
        const raw = countedMap[item.id] ?? '';
        const actual = raw === '' ? NaN : Number(raw.replace(',', '.'));
        const variance = Number.isFinite(actual) ? actual - item.theoreticalStock : 0;
        return { item, actual, variance, needsReason: varianceNeedsReason(item.theoreticalStock, variance) };
      }),
    [items, countedMap]
  );

  const hasInvalid = rows.some((r) => !Number.isFinite(r.actual) || r.actual < 0);
  const missingReason = rows.some(
    (r) => r.needsReason && !(reasonsMap[r.item.id] || '').trim()
  );
  const discrepant = rows.filter((r) => Math.abs(r.variance) > 0.0005).length;

  const groups = useMemo(
    () => [
      { key: 'RAW', title: 'Nguyên liệu', rows: rows.filter((r) => r.item.itemType !== 'PREPPED') },
      { key: 'PREPPED', title: 'Bán thành phẩm', rows: rows.filter((r) => r.item.itemType === 'PREPPED') },
    ],
    [rows]
  );

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (hasInvalid || missingReason || submitting) return;
    setSubmitting(true);
    setError(null);
    try {
      const countedBy = staffUser?.fullName || 'Bếp chính';
      const res = await stockService.recordIngredientCount(
        rows.map((r) => ({
          inventoryItemId: r.item.id,
          actualStock: r.actual,
          reason: (reasonsMap[r.item.id] || '').trim() || undefined,
          actionOnExcess: actionsMap[r.item.id] || 'CARRY_FORWARD',
          expiresAt: expiryMap[r.item.id] || undefined,
        })),
        countedBy
      );
      // Thành phẩm làm sẵn (nếu có) đếm theo phần qua luồng kiểm đếm phần hiện có.
      if (batchDishes.length > 0) {
        const counts: Record<string, number> = {};
        const reasons: Record<string, string> = {};
        for (const dish of batchDishes) {
          const actual = parseInt(batchCountedMap[dish.id] || '0', 10);
          counts[dish.id] = Number.isFinite(actual) ? actual : dish.portions;
          if (counts[dish.id] !== dish.portions) reasons[dish.id] = 'Kiểm đếm cuối ca bếp';
        }
        await stockService.recordStockCount(counts, reasons, countedBy);
      }
      setResult(res);
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : 'Lỗi khi ghi nhận kiểm đếm');
      setSubmitting(false);
    }
  };

  return (
    <div className="min-h-screen bg-[#F6F4F0] text-[#141210] p-4 md:p-6 pb-24 font-sans select-none">
      <div className="flex flex-wrap items-center justify-between gap-3 pb-4 mb-6 border-b border-[#E9E4DC]">
        <div className="flex items-center gap-3">
          <Link
            href={stockBackHref}
            className="min-h-[48px] min-w-[48px] px-3.5 py-2 rounded-[8px] bg-[#FFFFFF] hover:bg-[#F6F4F0] text-[#2B2118] border border-[#E9E4DC] flex items-center justify-center font-bold text-sm shadow-[0_1px_3px_rgba(0,0,0,0.08)]"
            aria-label="Quay lại Tồn kho"
          >
            ← Tồn kho
          </Link>
          <div>
            <h1 className="text-xl md:text-2xl font-bold tracking-tight">Kiểm đếm cuối ca</h1>
            <p className="text-xs text-[#7A6A58]">
              Đếm nguyên liệu và bán thành phẩm; món nấu theo order không đếm theo phần nấu sẵn.
            </p>
          </div>
        </div>
        <span className="text-xs px-3 py-1.5 rounded-[8px] font-semibold bg-[#FFFFFF] border border-[#E9E4DC] text-[#7A6A58]">
          Ca tối · Bếp chính
        </span>
      </div>

      {loading && <div className="py-12 text-center text-[#7A6A58] text-sm animate-pulse">Đang tải dữ liệu kiểm đếm...</div>}
      {error && (
        <div className="p-4 mb-6 rounded-[8px] bg-[#D14B3A]/10 border border-[#D14B3A]/30 text-[#D14B3A] text-sm">{error}</div>
      )}

      {result && (
        <div className="max-w-xl mx-auto bg-[#FFFFFF] border border-[#E9E4DC] rounded-[8px] p-6 text-center space-y-5 shadow-[0_1px_3px_rgba(0,0,0,0.08)]">
          <div className="w-16 h-16 bg-[#5F7F5E]/15 text-[#5F7F5E] rounded-full flex items-center justify-center text-3xl mx-auto">✓</div>
          <div>
            <h2 className="text-2xl font-bold">Đã ghi nhận kiểm đếm!</h2>
            <p className="text-sm text-[#7A6A58] mt-1">
              {result.totalItems} dòng nguyên liệu/bán thành phẩm · {result.discrepancies} dòng lệch.
              Số phần món có công thức đã tính lại từ nguyên liệu.
            </p>
          </div>
          {result.dishPortions.length > 0 && (
            <div className="text-left space-y-1.5">
              {result.dishPortions.map((d) => (
                <p key={d.dishId} className="text-sm flex justify-between gap-3">
                  <span>{d.dishName}</span>
                  <span className={`font-bold tabular-nums ${d.isAvailable ? 'text-[#5F7F5E]' : 'text-[#D14B3A]'}`}>
                    {d.portions} phần{d.isAvailable ? '' : ' · đã khóa'}
                  </span>
                </p>
              ))}
            </div>
          )}
          <button
            type="button"
            onClick={() => router.push(stockBackHref)}
            className="w-full min-h-[48px] px-6 py-3.5 rounded-[8px] bg-[#8C1D2C] hover:bg-[#6F1623] text-[#FFFFFF] font-bold text-base"
          >
            Quay về Tồn kho
          </button>
        </div>
      )}

      {!loading && !result && (
        <form onSubmit={handleSubmit} className="max-w-3xl mx-auto space-y-6">
          <div className="p-4 rounded-[8px] bg-[#FFFFFF] border border-[#E9E4DC] text-xs md:text-sm text-[#7A6A58]">
            <span className="font-bold text-[#2B2118]">Số hệ thống</span> = tồn đầu ca + nhập − tiêu hao
            theo công thức món − hủy. Lệch quá ngưỡng (10% hoặc 0,05 đơn vị) bắt buộc chọn lý do.
            Phần thừa chọn chuyển ca sau hoặc hủy.
          </div>

          {groups.map(
            (group) =>
              group.rows.length > 0 && (
                <section key={group.key} className="space-y-3">
                  <h2 className="text-sm font-extrabold uppercase tracking-wider text-[#8C1D2C]">
                    {group.title} · {group.rows.length}
                  </h2>
                  {group.rows.map(({ item, variance, needsReason }) => {
                    const hasDiff = Math.abs(variance) > 0.0005;
                    return (
                      <div
                        key={item.id}
                        className={`p-4 md:p-5 rounded-[8px] border bg-[#FFFFFF] shadow-[0_1px_3px_rgba(0,0,0,0.08)] ${
                          needsReason ? 'border-[#D14B3A]/50' : hasDiff ? 'border-[#D9A441]/50' : 'border-[#E9E4DC]'
                        }`}
                      >
                        <div className="flex flex-wrap items-center justify-between gap-3">
                          <div>
                            <h3 className="font-bold text-base md:text-lg">{item.name}</h3>
                            <p className="text-xs text-[#7A6A58]">
                              Hệ thống:{' '}
                              <span className="font-bold text-[#141210] tabular-nums">
                                {fmt(item.theoreticalStock)} {item.unit}
                              </span>{' '}
                              (đầu ca {fmt(item.openingStock)} + nhập {fmt(item.importedToday)} − tiêu hao{' '}
                              {fmt(item.consumedToday)} − hủy {fmt(item.wastedToday)})
                            </p>
                            <p className="text-xs text-[#7A6A58]">
                              Ngưỡng tối thiểu {fmt(item.minimumThreshold)} {item.unit}
                              {item.shelfLifeHours ? ` · hạn dùng tham khảo ${item.shelfLifeHours} giờ` : ''}
                            </p>
                          </div>
                          <div className="flex items-center gap-2">
                            <label htmlFor={`count-${item.id}`} className="text-xs font-semibold text-[#7A6A58]">
                              Thực tế:
                            </label>
                            <input
                              id={`count-${item.id}`}
                              type="number"
                              inputMode="decimal"
                              min={0}
                              step="any"
                              value={countedMap[item.id] ?? ''}
                              onChange={(e) => setCountedMap((p) => ({ ...p, [item.id]: e.target.value }))}
                              className="w-24 min-h-[48px] bg-[#FFFFFF] border border-[#E9E4DC] focus:border-[#8C1D2C] rounded-[8px] px-2 text-center text-lg font-extrabold tabular-nums focus:outline-none"
                            />
                            <span className="text-sm font-bold text-[#7A6A58]">{item.unit}</span>
                            <span
                              className={`text-xs px-3 py-1.5 rounded-full font-bold border tabular-nums ${
                                needsReason
                                  ? 'bg-[#D14B3A]/10 text-[#D14B3A] border-[#D14B3A]/30'
                                  : hasDiff
                                    ? 'bg-[#D9A441]/15 text-[#9A7414] border-[#D9A441]/40'
                                    : 'bg-[#5F7F5E]/15 text-[#5F7F5E] border-[#5F7F5E]/30'
                              }`}
                            >
                              {hasDiff ? `${variance > 0 ? '+' : ''}${fmt(variance)} ${item.unit}` : 'Khớp'}
                            </span>
                          </div>
                        </div>

                        <div className="grid grid-cols-1 md:grid-cols-3 gap-3 pt-3 mt-3 border-t border-[#E9E4DC]">
                          <label className="text-xs font-semibold text-[#7A6A58]">
                            Hạn dùng
                            <input
                              type="date"
                              value={expiryMap[item.id] || ''}
                              onChange={(e) => setExpiryMap((p) => ({ ...p, [item.id]: e.target.value }))}
                              className="mt-1 w-full min-h-[48px] bg-[#F6F4F0] border border-[#E9E4DC] rounded-[8px] px-3 text-sm text-[#141210] focus:outline-none focus:border-[#8C1D2C]"
                            />
                          </label>
                          <label className="text-xs font-semibold text-[#7A6A58]">
                            Phần thừa
                            <select
                              value={actionsMap[item.id] || 'CARRY_FORWARD'}
                              onChange={(e) =>
                                setActionsMap((p) => ({
                                  ...p,
                                  [item.id]: e.target.value as 'CARRY_FORWARD' | 'DISCARD',
                                }))
                              }
                              className="mt-1 w-full min-h-[48px] bg-[#F6F4F0] border border-[#E9E4DC] rounded-[8px] px-3 text-sm text-[#141210] focus:outline-none focus:border-[#8C1D2C]"
                            >
                              <option value="CARRY_FORWARD">Chuyển ca sau</option>
                              <option value="DISCARD">Hủy phần thừa</option>
                            </select>
                          </label>
                          <label className={`text-xs font-semibold ${needsReason ? 'text-[#D14B3A]' : 'text-[#7A6A58]'}`}>
                            {needsReason ? '* Lý do lệch (bắt buộc)' : 'Lý do lệch (nếu có)'}
                            <select
                              value={reasonsMap[item.id] || ''}
                              onChange={(e) => setReasonsMap((p) => ({ ...p, [item.id]: e.target.value }))}
                              className="mt-1 w-full min-h-[48px] bg-[#F6F4F0] border border-[#E9E4DC] rounded-[8px] px-3 text-sm text-[#141210] focus:outline-none focus:border-[#8C1D2C]"
                            >
                              <option value="">Chọn lý do</option>
                              {REASON_OPTIONS.map((r) => (
                                <option key={r} value={r}>
                                  {r}
                                </option>
                              ))}
                            </select>
                          </label>
                        </div>
                      </div>
                    );
                  })}
                </section>
              )
          )}

          <section className="space-y-3">
            <h2 className="text-sm font-extrabold uppercase tracking-wider text-[#8C1D2C]">
              Thành phẩm làm sẵn · {batchDishes.length}
            </h2>
            {batchDishes.length === 0 ? (
              <p className="text-sm text-[#7A6A58] bg-[#FFFFFF] border border-[#E9E4DC] rounded-[8px] p-4">
                Ca này chưa có món nấu sẵn theo mẻ nên không đếm theo phần.
              </p>
            ) : (
              batchDishes.map((dish) => (
                <div key={dish.id} className="p-4 rounded-[8px] border border-[#E9E4DC] bg-[#FFFFFF] flex items-center justify-between gap-3">
                  <div>
                    <h3 className="font-bold">{dish.name}</h3>
                    <p className="text-xs text-[#7A6A58]">Hệ thống: {dish.portions} phần</p>
                  </div>
                  <div className="flex items-center gap-2">
                    <input
                      type="number"
                      inputMode="numeric"
                      min={0}
                      step={1}
                      value={batchCountedMap[dish.id] ?? ''}
                      onChange={(e) => setBatchCountedMap((p) => ({ ...p, [dish.id]: e.target.value }))}
                      className="w-20 min-h-[48px] border border-[#E9E4DC] rounded-[8px] px-2 text-center text-lg font-extrabold tabular-nums focus:outline-none focus:border-[#8C1D2C]"
                    />
                    <span className="text-sm font-bold text-[#7A6A58]">phần</span>
                  </div>
                </div>
              ))
            )}
          </section>

          {missingReason && (
            <div className="p-3.5 rounded-[8px] bg-[#D14B3A]/10 border border-[#D14B3A]/30 text-[#D14B3A] text-xs md:text-sm font-medium">
              Có dòng lệch quá ngưỡng chưa chọn lý do. Chọn lý do trước khi xác nhận.
            </div>
          )}
          <p className="text-xs text-[#7A6A58]">{rows.length} dòng kiểm đếm · {discrepant} dòng lệch</p>
          <button
            type="submit"
            disabled={submitting || hasInvalid || missingReason || rows.length === 0}
            className="w-full min-h-[48px] py-3.5 px-6 rounded-[8px] bg-[#8C1D2C] hover:bg-[#6F1623] text-[#FFFFFF] font-bold text-base disabled:opacity-40 disabled:cursor-not-allowed"
          >
            {submitting ? 'Đang ghi nhận kiểm đếm...' : 'Xác nhận kiểm đếm'}
          </button>
        </form>
      )}
    </div>
  );
}

export default function StockCountPage() {
  return (
    <Suspense
      fallback={
        <div className="min-h-screen bg-[#F6F4F0] text-[#7A6A58] p-6 flex items-center justify-center text-sm">
          Đang tải dữ liệu kiểm đếm...
        </div>
      }
    >
      <StockCountContent />
    </Suspense>
  );
}
