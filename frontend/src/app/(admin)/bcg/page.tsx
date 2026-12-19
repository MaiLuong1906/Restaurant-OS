'use client';

import * as React from 'react';
import {
  Star,
  Coins,
  HelpCircle,
  AlertOctagon,
  Check,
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
  const { toastMsg, showToast } = useAdminToast(3500);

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

      <AdminToast message={toastMsg} />
    </div>
  );
}
