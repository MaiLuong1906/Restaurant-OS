'use client';

import * as React from 'react';
import {
  Star,
  Coins,
  HelpCircle,
  AlertOctagon,
  Check,
  ArrowRight,
  X,
  TrendingUp,
} from 'lucide-react';
import { formatVND } from '@/lib/utils';
import { AdminToast, useAdminToast, KpiCard, AdminPagination, useClientPagination } from '@/components/admin';
import {
  adminFinancePromoService,
  BcgDishAnalyticsDto,
  BcgMatrixDto,
} from '@/services/adminFinancePromoService';

const QUADRANT_META: Record<
  string,
  { title: string; badgeClass: string; icon: React.ComponentType<{ className?: string }> }
> = {
  STARS: { title: 'Chủ lực', badgeClass: 'bg-emerald-50 text-emerald-800 border-emerald-200', icon: Star },
  CASH_COWS: { title: 'Bán chạy', badgeClass: 'bg-sky-50 text-sky-800 border-sky-200', icon: Coins },
  PUZZLES: { title: 'Tiềm năng', badgeClass: 'bg-amber-50 text-amber-800 border-amber-300', icon: HelpCircle },
  DOGS: { title: 'Cần xem lại', badgeClass: 'bg-rose-50 text-rose-800 border-rose-200', icon: AlertOctagon },
};

const CATEGORY_VI: Record<string, string> = {
  MAIN: 'Món chính',
  APPETIZER: 'Khai vị',
  DRINK: 'Thức uống',
  DESSERT: 'Tráng miệng',
  SOUP: 'Món nước & Lẩu',
  COMBO: 'Combo',
};

export default function AdminBcgPage() {
  const [days, setDays] = React.useState<number>(30);
  const [quadrantFilter, setQuadrantFilter] = React.useState<string>('ALL');
  const [matrix, setMatrix] = React.useState<BcgMatrixDto | null>(null);
  const [applyingId, setApplyingId] = React.useState<string | null>(null);
  const [confirmDish, setConfirmDish] = React.useState<BcgDishAnalyticsDto | null>(null);
  const { toastMsg, showToast } = useAdminToast(3500);

  React.useEffect(() => {
    if (!confirmDish) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && !applyingId) {
        setConfirmDish(null);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [confirmDish, applyingId]);

  const loadMatrix = React.useCallback(async () => {
    try {
      const data = await adminFinancePromoService.getBcgMatrix(days);
      setMatrix(data);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể tải dữ liệu phân tích BCG.');
    }  }, [days, showToast]);

  React.useEffect(() => {
    void loadMatrix();
  }, [loadMatrix]);

  const handleApplyPrice = (dish: BcgDishAnalyticsDto) => {
    setConfirmDish(dish);
  };

  const handleConfirmApplyPrice = async () => {
    if (!confirmDish) return;
    const dish = confirmDish;
    setApplyingId(dish.dishId);
    try {
      await adminFinancePromoService.applySuggestedPrice(dish.dishId, dish.suggestedPriceVnd);
      setConfirmDish(null);
      showToast(`Đã áp dụng giá mới ${formatVND(dish.suggestedPriceVnd)} cho món "${dish.dishName}"!`);
      void loadMatrix();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể cập nhật giá món.');
    } finally {
      setApplyingId(null);
    }
  };

  const dishes = React.useMemo(() => {
    const list = matrix?.dishes ?? [];
    if (quadrantFilter === 'ALL') return list;
    return list.filter((d) => d.quadrant === quadrantFilter);
  }, [matrix, quadrantFilter]);

  const bcgPagination = useClientPagination(dishes, 10);

  return (
    <div className="p-4 sm:p-6 lg:p-8 max-w-7xl mx-auto space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Phân Tích Hiệu Quả Thực Đơn</h1>

        <div className="flex items-center gap-2 shrink-0">
          <select
            value={days}
            onChange={(e) => setDays(Number(e.target.value))}
            className="px-3 py-2 text-xs bg-white border border-ops-border rounded-lg font-semibold"
          >
            <option value={7}>7 ngày gần nhất</option>
            <option value={30}>30 ngày gần nhất</option>
            <option value={90}>90 ngày gần nhất</option>
          </select>
        </div>
      </div>

      {/* 4 Nhóm phân loại */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard
          title="Chủ lực"
          value={String(matrix?.starsCount ?? 0)}
          badge={{ text: 'Lãi cao · Bán chạy', variant: 'success' }}
        />
        <KpiCard
          title="Bán chạy"
          value={String(matrix?.cashCowsCount ?? 0)}
          badge={{ text: 'Tối ưu giá vốn', variant: 'warning' }}
        />
        <KpiCard
          title="Tiềm năng"
          value={String(matrix?.puzzlesCount ?? 0)}
          badge={{ text: 'Cần đẩy bán', variant: 'warning' }}
        />
        <KpiCard
          title="Cần xem lại"
          value={String(matrix?.dogsCount ?? 0)}
          badge={{ text: 'Bán chậm · Lãi thấp', variant: 'danger' }}
        />
      </div>

      {/* Filter pills */}
      <div className="flex flex-wrap gap-2">
        {['ALL', 'STARS', 'CASH_COWS', 'PUZZLES', 'DOGS'].map((q) => (
          <button
            key={q}
            type="button"
            onClick={() => setQuadrantFilter(q)}
            className={`px-3 py-1.5 rounded-lg text-xs font-bold border whitespace-nowrap cursor-pointer ${
              quadrantFilter === q
                ? 'bg-ops-brand text-white border-ops-brand'
                : 'bg-white text-ops-muted border-ops-border hover:bg-ops-bg'
            }`}
          >
            {q === 'ALL' ? 'Tất cả món' : QUADRANT_META[q].title}
          </button>
        ))}
      </div>

      {/* Table */}
      <div className="bg-white border border-ops-border rounded-xl p-5 overflow-x-auto">
        <table className="w-full text-left border-collapse text-xs min-w-[960px]">
          <thead>
            <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
              <th className="py-2.5 px-3">Món ăn</th>
              <th className="py-2.5 px-3 whitespace-nowrap">Phân nhóm</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">Giá bán / Vốn</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">Biên lãi</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">Sản lượng</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">Doanh thu</th>
              <th className="py-2.5 px-3">Đề xuất</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">Áp dụng giá</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-ops-border">
            {bcgPagination.pageItems.length === 0 ? (
              <tr>
                <td colSpan={8} className="py-10 text-center text-ops-muted">
                  Chưa có dữ liệu món ăn phù hợp.
                </td>
              </tr>
            ) : (
              bcgPagination.pageItems.map((d) => {
                const meta = QUADRANT_META[d.quadrant] ?? QUADRANT_META.DOGS;
                const Icon = meta.icon;
                const hasPriceChange = d.suggestedPriceVnd !== d.sellingPriceVnd;
                return (
                  <tr key={d.dishId} className="hover:bg-ops-bg/50">
                    <td className="py-3 px-3 min-w-[160px]">
                      <div className="font-bold text-ops-ink">{d.dishName}</div>
                      <div className="text-[11px] text-ops-muted">
                        {CATEGORY_VI[d.category?.toUpperCase()] ?? d.category}
                      </div>
                    </td>
                    <td className="py-3 px-3 whitespace-nowrap">
                      <span className={`inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-bold border whitespace-nowrap ${meta.badgeClass}`}>
                        <Icon className="h-3 w-3 shrink-0" />
                        {meta.title}
                      </span>
                    </td>
                    <td className="py-3 px-3 text-right font-mono whitespace-nowrap">
                      <div className="font-bold text-ops-ink">{formatVND(d.sellingPriceVnd)}</div>
                      <div className="text-[10px] text-ops-muted">Vốn: {formatVND(d.bomUnitCostVnd)}</div>
                    </td>
                    <td className="py-3 px-3 text-right font-mono font-bold text-emerald-700 whitespace-nowrap">{d.marginPercent}%</td>
                    <td className="py-3 px-3 text-right font-mono whitespace-nowrap">{d.unitsSold} suất</td>
                    <td className="py-3 px-3 text-right font-mono font-bold text-ops-ink whitespace-nowrap">
                      {formatVND(d.totalRevenueVnd)}
                    </td>
                    <td className="py-3 px-3 text-ops-muted max-w-[240px]">{d.recommendation}</td>
                    <td className="py-3 px-3 text-right whitespace-nowrap">
                      {hasPriceChange ? (
                        <button
                          type="button"
                          disabled={applyingId === d.dishId}
                          onClick={() => void handleApplyPrice(d)}
                          className="inline-flex items-center gap-1 px-2.5 py-1 bg-ops-brand hover:bg-ops-brand-dark text-white rounded text-[11px] font-bold whitespace-nowrap cursor-pointer"
                        >
                          <Check className="h-3 w-3 shrink-0" />
                          {formatVND(d.suggestedPriceVnd)}
                        </button>
                      ) : (
                        <span className="text-ops-muted text-[11px] whitespace-nowrap">Giữ nguyên</span>
                      )}
                    </td>
                  </tr>
                );
              })
            )}
          </tbody>
        </table>
        <AdminPagination
          page={bcgPagination.page}
          totalPages={bcgPagination.totalPages}
          totalItems={bcgPagination.totalItems}
          pageSize={bcgPagination.pageSize}
          onPageChange={bcgPagination.setPage}
          onPageSizeChange={bcgPagination.setPageSize}
          itemLabel="món ăn"
        />
      </div>

      {/* Modal xác nhận cập nhật giá bán đề xuất */}
      {confirmDish && (() => {
        const deltaVnd = confirmDish.suggestedPriceVnd - confirmDish.sellingPriceVnd;
        const deltaPct =
          confirmDish.sellingPriceVnd > 0
            ? ((deltaVnd / confirmDish.sellingPriceVnd) * 100).toFixed(1)
            : '0.0';
        const isIncrease = deltaVnd >= 0;
        const isSaving = applyingId === confirmDish.dishId;

        return (
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="bcg-confirm-price-title"
            className="fixed inset-0 z-50 bg-stone-900/50 backdrop-blur-[2px] flex items-center justify-center p-4"
            onClick={() => {
              if (!isSaving) setConfirmDish(null);
            }}
          >
            <div
              className="bg-white border border-ops-border rounded-2xl shadow-2xl w-full max-w-md overflow-hidden"
              onClick={(e) => e.stopPropagation()}
            >
              {/* Header */}
              <div className="flex items-start justify-between gap-3 px-6 pt-5 pb-4 border-b border-ops-border bg-[#FFF8F6]">
                <div className="flex items-center gap-3">
                  <div className="h-10 w-10 rounded-xl bg-ops-brand/10 text-ops-brand flex items-center justify-center shrink-0">
                    <TrendingUp className="h-5 w-5" />
                  </div>
                  <div>
                    <h3
                      id="bcg-confirm-price-title"
                      className="text-base font-bold text-ops-ink leading-tight"
                    >
                      Xác nhận cập nhật giá bán
                    </h3>
                    <p className="text-xs text-ops-muted mt-0.5">
                      Áp dụng ngay lên thực đơn khách hàng &amp; POS
                    </p>
                  </div>
                </div>
                <button
                  type="button"
                  disabled={isSaving}
                  onClick={() => setConfirmDish(null)}
                  aria-label="Đóng"
                  className="p-1.5 rounded-lg text-ops-muted hover:bg-stone-200/70 hover:text-ops-ink transition-colors cursor-pointer disabled:opacity-40"
                >
                  <X className="h-4 w-4" />
                </button>
              </div>

              {/* Body */}
              <div className="px-6 py-5 space-y-4">
                <div className="text-sm text-ops-ink">
                  Bạn có chắc muốn điều chỉnh giá bán của món{' '}
                  <strong className="font-bold text-ops-brand">&ldquo;{confirmDish.dishName}&rdquo;</strong>?
                </div>

                {/* Price comparison card */}
                <div className="rounded-xl border border-ops-border bg-stone-50/80 p-4 flex items-center justify-between gap-3">
                  <div className="space-y-0.5">
                    <div className="text-[11px] font-semibold uppercase tracking-wide text-ops-muted">
                      Giá hiện tại
                    </div>
                    <div className="font-mono text-base font-bold text-stone-600 line-through decoration-stone-400">
                      {formatVND(confirmDish.sellingPriceVnd)}
                    </div>
                  </div>

                  <div className="h-8 w-8 rounded-full bg-white border border-ops-border flex items-center justify-center text-ops-muted shrink-0">
                    <ArrowRight className="h-4 w-4" />
                  </div>

                  <div className="space-y-0.5 text-right">
                    <div className="text-[11px] font-semibold uppercase tracking-wide text-ops-muted">
                      Giá mới đề xuất
                    </div>
                    <div className="font-mono text-base font-extrabold text-ops-brand">
                      {formatVND(confirmDish.suggestedPriceVnd)}
                    </div>
                  </div>
                </div>

                <div className="flex items-center justify-between text-xs px-1">
                  <span className="text-ops-muted">Mức chênh lệch:</span>
                  <span
                    className={`font-mono font-bold px-2 py-0.5 rounded-full border ${
                      isIncrease
                        ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                        : 'bg-amber-50 text-amber-800 border-amber-200'
                    }`}
                  >
                    {isIncrease ? '+' : ''}
                    {formatVND(deltaVnd)} ({isIncrease ? '+' : ''}
                    {deltaPct}%)
                  </span>
                </div>
              </div>

              {/* Footer */}
              <div className="px-6 py-4 bg-stone-50/70 border-t border-ops-border flex items-center justify-end gap-2.5">
                <button
                  type="button"
                  disabled={isSaving}
                  onClick={() => setConfirmDish(null)}
                  className="px-4 py-2 rounded-lg border border-ops-border bg-white hover:bg-stone-100 text-xs font-bold text-ops-ink transition-colors cursor-pointer disabled:opacity-50"
                >
                  Hủy bỏ
                </button>
                <button
                  type="button"
                  disabled={isSaving}
                  onClick={() => void handleConfirmApplyPrice()}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-ops-brand hover:bg-ops-brand-dark text-white text-xs font-bold shadow-xs transition-colors cursor-pointer disabled:opacity-50"
                >
                  <Check className="h-3.5 w-3.5" />
                  {isSaving ? 'Đang cập nhật...' : 'Xác nhận áp dụng'}
                </button>
              </div>
            </div>
          </div>
        );
      })()}

      <AdminToast message={toastMsg} />
    </div>
  );
}
