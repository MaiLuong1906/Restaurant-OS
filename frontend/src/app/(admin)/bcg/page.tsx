'use client';

import * as React from 'react';
import {
  Star,
  Coins,
  HelpCircle,
  AlertOctagon,
  RefreshCw,
  Check,
} from 'lucide-react';
import { formatVND } from '@/lib/utils';
import { AdminToast, useAdminToast, KpiCard } from '@/components/admin';
import {
  adminFinancePromoService,
  BcgDishAnalyticsDto,
  BcgMatrixDto,
} from '@/services/adminFinancePromoService';

const QUADRANT_META: Record<
  string,
  { title: string; badgeClass: string; icon: React.ComponentType<{ className?: string }> }
> = {
  STARS: { title: 'Ngôi Sao (Stars)', badgeClass: 'bg-emerald-50 text-emerald-800 border-emerald-200', icon: Star },
  CASH_COWS: { title: 'Bò Sữa (Cash Cows)', badgeClass: 'bg-sky-50 text-sky-800 border-sky-200', icon: Coins },
  PUZZLES: { title: 'Dấu Hỏi (Puzzles)', badgeClass: 'bg-amber-50 text-amber-800 border-amber-300', icon: HelpCircle },
  DOGS: { title: 'Chó Mực (Dogs)', badgeClass: 'bg-rose-50 text-rose-800 border-rose-200', icon: AlertOctagon },
};

export default function AdminBcgPage() {
  const [days, setDays] = React.useState<number>(30);
  const [quadrantFilter, setQuadrantFilter] = React.useState<string>('ALL');
  const [matrix, setMatrix] = React.useState<BcgMatrixDto | null>(null);
  const [loading, setLoading] = React.useState(true);
  const [applyingId, setApplyingId] = React.useState<string | null>(null);
  const { toastMsg, showToast } = useAdminToast(3500);

  const loadMatrix = React.useCallback(async () => {
    setLoading(true);
    try {
      const data = await adminFinancePromoService.getBcgMatrix(days);
      setMatrix(data);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể tải dữ liệu phân tích BCG.');
    } finally {
      setLoading(false);
    }
  }, [days, showToast]);

  React.useEffect(() => {
    void loadMatrix();
  }, [loadMatrix]);

  const handleApplyPrice = async (dish: BcgDishAnalyticsDto) => {
    const confirmed = window.confirm(
      `Xác nhận cập nhật giá bán món "${dish.dishName}" từ ${formatVND(dish.sellingPriceVnd)} sang ${formatVND(dish.suggestedPriceVnd)}?`
    );
    if (!confirmed) return;
    setApplyingId(dish.dishId);
    try {
      await adminFinancePromoService.applySuggestedPrice(dish.dishId, dish.suggestedPriceVnd);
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

  return (
    <div className="p-4 sm:p-6 lg:p-8 max-w-7xl mx-auto space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Phân Tích Ma Trận Thực Đơn BCG</h1>
          <p className="text-sm text-ops-muted mt-0.5">
            Phân loại tự động từ doanh số thực tế &amp; biên lợi nhuận BOM ({days} ngày gần nhất — UC_OWN_07)
          </p>
        </div>

        <div className="flex items-center gap-2">
          <select
            value={days}
            onChange={(e) => setDays(Number(e.target.value))}
            className="px-3 py-2 text-xs bg-white border border-ops-border rounded-lg font-semibold"
          >
            <option value={7}>7 ngày gần nhất</option>
            <option value={30}>30 ngày gần nhất</option>
            <option value={90}>90 ngày gần nhất</option>
          </select>
          <button
            type="button"
            onClick={() => void loadMatrix()}
            className="p-2 bg-white border border-ops-border rounded-lg hover:bg-ops-bg cursor-pointer"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
        </div>
      </div>

      {/* 4 Quadrant KPIs */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard
          title="Ngôi Sao (Stars)"
          value={String(matrix?.starsCount ?? 0)}
          badge={{ text: 'Lãi cao · Bán chạy', variant: 'success' }}
          subtext={`Ngưỡng TB: ≥ ${matrix?.avgPopularityUnits ?? 0} suất & ≥ ${matrix?.avgMarginPercent ?? 0}% lãi`}
        />
        <KpiCard
          title="Bò Sữa (Cash Cows)"
          value={String(matrix?.cashCowsCount ?? 0)}
          badge={{ text: 'Tối ưu giá / BOM', variant: 'warning' }}
        />
        <KpiCard
          title="Dấu Hỏi (Puzzles)"
          value={String(matrix?.puzzlesCount ?? 0)}
          badge={{ text: 'Đẩy quảng bá / Combo', variant: 'warning' }}
        />
        <KpiCard
          title="Chó Mực (Dogs)"
          value={String(matrix?.dogsCount ?? 0)}
          badge={{ text: 'Cân nhắc loại bỏ', variant: 'danger' }}
        />
      </div>

      {/* Filter pills */}
      <div className="flex flex-wrap gap-2">
        {['ALL', 'STARS', 'CASH_COWS', 'PUZZLES', 'DOGS'].map((q) => (
          <button
            key={q}
            type="button"
            onClick={() => setQuadrantFilter(q)}
            className={`px-3 py-1.5 rounded-lg text-xs font-bold border cursor-pointer ${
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
        <table className="w-full text-left border-collapse text-xs min-w-[920px]">
          <thead>
            <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
              <th className="py-2.5 px-3">Món ăn</th>
              <th className="py-2.5 px-3">Nhóm BCG</th>
              <th className="py-2.5 px-3 text-right">Giá bán / BOM</th>
              <th className="py-2.5 px-3 text-right">Biên lãi</th>
              <th className="py-2.5 px-3 text-right">Sản lượng</th>
              <th className="py-2.5 px-3 text-right">Doanh thu</th>
              <th className="py-2.5 px-3">Đề xuất chiến lược</th>
              <th className="py-2.5 px-3 text-right">Áp dụng giá</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-ops-border">
            {dishes.length === 0 ? (
              <tr>
                <td colSpan={8} className="py-10 text-center text-ops-muted">
                  Chưa có dữ liệu món ăn phù hợp.
                </td>
              </tr>
            ) : (
              dishes.map((d) => {
                const meta = QUADRANT_META[d.quadrant] ?? QUADRANT_META.DOGS;
                const Icon = meta.icon;
                const hasPriceChange = d.suggestedPriceVnd !== d.sellingPriceVnd;
                return (
                  <tr key={d.dishId} className="hover:bg-ops-bg/50">
                    <td className="py-3 px-3">
                      <div className="font-bold text-ops-ink">{d.dishName}</div>
                      <div className="text-[11px] text-ops-muted">{d.category}</div>
                    </td>
                    <td className="py-3 px-3">
                      <span className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-bold border ${meta.badgeClass}`}>
                        <Icon className="h-3 w-3" />
                        {meta.title}
                      </span>
                    </td>
                    <td className="py-3 px-3 text-right font-mono">
                      <div className="font-bold text-ops-ink">{formatVND(d.sellingPriceVnd)}</div>
                      <div className="text-[10px] text-ops-muted">BOM: {formatVND(d.bomUnitCostVnd)}</div>
                    </td>
                    <td className="py-3 px-3 text-right font-mono font-bold text-emerald-700">{d.marginPercent}%</td>
                    <td className="py-3 px-3 text-right font-mono">{d.unitsSold} suất</td>
                    <td className="py-3 px-3 text-right font-mono font-bold text-ops-ink">
                      {formatVND(d.totalRevenueVnd)}
                    </td>
                    <td className="py-3 px-3 text-ops-muted max-w-xs">{d.recommendation}</td>
                    <td className="py-3 px-3 text-right">
                      {hasPriceChange ? (
                        <button
                          type="button"
                          disabled={applyingId === d.dishId}
                          onClick={() => void handleApplyPrice(d)}
                          className="inline-flex items-center gap-1 px-2.5 py-1 bg-ops-brand hover:bg-ops-brand-dark text-white rounded text-[11px] font-bold cursor-pointer"
                        >
                          <Check className="h-3 w-3" />
                          {formatVND(d.suggestedPriceVnd)}
                        </button>
                      ) : (
                        <span className="text-ops-muted text-[11px]">Giữ nguyên</span>
                      )}
                    </td>
                  </tr>
                );
              })
            )}
          </tbody>
        </table>
      </div>

      <AdminToast message={toastMsg} />
    </div>
  );
}
