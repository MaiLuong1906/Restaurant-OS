'use client';

import * as React from 'react';
import {
  Download,
  Plus,
  Trash2,
  X,
} from 'lucide-react';
import { formatVND } from '@/lib/utils';
import { AdminToast, useAdminToast, KpiCard } from '@/components/admin';
import {
  adminFinancePromoService,
  PnlReportDto,
} from '@/services/adminFinancePromoService';

function formatPnlLabelVi(label: string): string {
  return label
    .replace(/\s*\(Net Revenue\)/gi, '')
    .replace(/\s*\(COGS\)/gi, '')
    .replace(/\s*\(Labor\s*-\s*FINAL\)/gi, '')
    .replace(/\s*\(Labor\s*-\s*PROVISIONAL\)/gi, ' (Tạm tính)')
    .replace(/\bF&B\b/g, 'nhà hàng')
    .replace(/\bBOM\b/g, 'định lượng')
    .replace(/\bQuỹ Tip\b/g, 'Quỹ thưởng');
}

function formatPnlStatusVi(status: string): string {
  switch (status.trim().toUpperCase()) {
    case 'BENCHMARK':
      return 'Mốc chuẩn';
    case 'TỐT (DƯỚI TARGET)':
      return 'Tốt (Dưới định mức)';
    default:
      return status.replace(/TARGET/gi, 'định mức');
  }
}

function getCurrentMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
}

export default function AdminPnlPage() {
  const [period, setPeriod] = React.useState<'month' | 'quarter' | 'year'>('month');
  const [report, setReport] = React.useState<PnlReportDto | null>(null);
  const [expenseModal, setExpenseModal] = React.useState(false);
  const [expMonth, setExpMonth] = React.useState(() => getCurrentMonth());
  const [expCategory, setExpCategory] = React.useState('RENT');
  const [expTitle, setExpTitle] = React.useState('');
  const [expAmount, setExpAmount] = React.useState('');
  const [expNotes, setExpNotes] = React.useState('');
  const [submitting, setSubmitting] = React.useState(false);
  const { toastMsg, showToast } = useAdminToast(3500);

  const loadReport = React.useCallback(async () => {
    try {
      const data = await adminFinancePromoService.getPnlReport(period);
      setReport(data);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể tải báo cáo P&L.');
    }  }, [period, showToast]);

  React.useEffect(() => {
    void loadReport();
  }, [loadReport]);

  const handleExport = async () => {
    try {
      await adminFinancePromoService.downloadPnlCsv(period);
      showToast('Đã xuất báo cáo P&L định dạng CSV chuẩn Excel!');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Xuất báo cáo thất bại.');
    }
  };

  const handleAddExpense = async (e: React.FormEvent) => {
    e.preventDefault();
    const amount = Number.parseInt(expAmount.replace(/\D/g, ''), 10);
    if (!expTitle.trim() || Number.isNaN(amount) || amount < 0) {
      showToast('Vui lòng nhập đầy đủ tên khoản chi và số tiền VND.');
      return;
    }
    setSubmitting(true);
    try {
      await adminFinancePromoService.createExpense({
        periodMonth: expMonth,
        category: expCategory,
        title: expTitle.trim(),
        amountVnd: amount,
        notes: expNotes.trim() || undefined,
      });
      setExpenseModal(false);
      setExpTitle('');
      setExpAmount('');
      setExpNotes('');
      showToast('Đã ghi nhận chi phí vận hành & cập nhật P&L!');
      void loadReport();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể lưu chi phí.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleDeleteExpense = async (id: string) => {
    try {
      await adminFinancePromoService.deleteExpense(id);
      showToast('Đã xóa khoản chi phí.');
      void loadReport();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể xóa chi phí.');
    }
  };

  return (
    <div className="p-4 sm:p-6 lg:p-8 max-w-7xl mx-auto space-y-6">
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-4">
        <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Báo Cáo Lãi Lỗ &amp; Giá Vốn</h1>

        <div className="flex items-center gap-2 shrink-0 flex-wrap">
          <div className="inline-flex bg-white border border-ops-border rounded-lg p-1 text-xs font-semibold shrink-0">
            {(
              [
                { id: 'month', label: 'Tháng này' },
                { id: 'quarter', label: 'Quý này' },
                { id: 'year', label: 'Năm nay' },
              ] as const
            ).map((p) => (
              <button
                key={p.id}
                type="button"
                onClick={() => setPeriod(p.id)}
                className={`px-3 py-1.5 rounded-md whitespace-nowrap cursor-pointer ${
                  period === p.id ? 'bg-ops-brand text-white' : 'text-ops-muted hover:text-ops-ink'
                }`}
              >
                {p.label}
              </button>
            ))}
          </div>
          <button
            type="button"
            onClick={() => setExpenseModal(true)}
            className="inline-flex items-center gap-1.5 px-3 py-2 bg-white border border-ops-border hover:bg-ops-bg rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Plus className="h-3.5 w-3.5" />
            Chi phí cố định
          </button>
          <button
            type="button"
            onClick={() => void handleExport()}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Download className="h-3.5 w-3.5" />
            Xuất CSV
          </button>
        </div>
      </div>

      {/* KPIs */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard
          title="Doanh Thu Thuần"
          value={formatVND(report?.netRevenueVnd ?? 0)}
          badge={{ text: `${report?.completedBillsCount ?? 0} hóa đơn`, variant: 'success' }}
          subtext={`Gộp: ${formatVND(report?.grossRevenueVnd ?? 0)} · Giảm giá: ${formatVND(report?.discountTotalVnd ?? 0)}`}
        />
        <KpiCard
          title="Giá Vốn Hàng Bán"
          value={formatVND(report?.totalFoodCostVnd ?? 0)}
          badge={{
            text: `${report?.foodCostPercent ?? 0}%`,
            variant: (report?.foodCostPercent ?? 0) <= 32 ? 'success' : 'danger',
          }}
          subtext={`Tỷ lệ hủy & hao hụt: ${report?.voidLossRatioPercent ?? 0}%`}
        />
        <KpiCard
          title="Lợi Nhuận Gộp"
          value={formatVND(report?.grossProfitVnd ?? 0)}
          subtext={`Chi phí nhân công: ${formatVND(report?.laborCostVnd ?? 0)} (${report?.laborCostPercent ?? 0}%)`}
        />
        <KpiCard
          title="Lợi Nhuận Ròng"
          value={formatVND(report?.ebitdaVnd ?? 0)}
          badge={{
            text: `${report?.ebitdaPercent ?? 0}%`,
            variant: (report?.ebitdaVnd ?? 0) >= 0 ? 'success' : 'danger',
          }}
          subtext={`Chi phí cố định: ${formatVND(report?.operatingExpensesVnd ?? 0)}`}
        />
      </div>

      {/* Bảng cấu trúc Lãi Lỗ */}
      <div className="bg-white border border-ops-border rounded-xl p-5 space-y-4">
        <h2 className="text-base font-bold text-ops-ink">Cấu Trúc Lãi Lỗ</h2>
        <div className="overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs min-w-[760px]">
            <thead>
              <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
                <th className="py-2.5 px-3">Hạng mục tài chính</th>
                <th className="py-2.5 px-3 text-right">Số tiền (VND)</th>
                <th className="py-2.5 px-3 text-right">Tỷ trọng</th>
                <th className="py-2.5 px-3 text-right">Định mức</th>
                <th className="py-2.5 px-3">Đánh giá</th>
                <th className="py-2.5 px-3">Diễn giải</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-ops-border">
              {(report?.waterfall ?? []).map((line) => (
                <tr key={line.code} className="hover:bg-ops-bg/50">
                  <td className="py-3 px-3 font-bold text-ops-ink">{formatPnlLabelVi(line.label)}</td>
                  <td className="py-3 px-3 text-right font-mono font-bold text-ops-ink whitespace-nowrap">
                    {formatVND(line.amountVnd)}
                  </td>
                  <td className="py-3 px-3 text-right font-mono whitespace-nowrap">{line.percentOfRevenue}%</td>
                  <td className="py-3 px-3 text-right font-mono text-ops-muted whitespace-nowrap">{line.targetPercent}%</td>
                  <td className="py-3 px-3 whitespace-nowrap">
                    <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-stone-100 border border-stone-200">
                      {formatPnlStatusVi(line.status)}
                    </span>
                  </td>
                  <td className="py-3 px-3 text-ops-muted">{line.details}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {/* Fixed Operating Expenses */}
      <div className="bg-white border border-ops-border rounded-xl p-5 space-y-3">
        <div className="flex items-center justify-between">
          <h2 className="text-base font-bold text-ops-ink">Chi Phí Vận Hành Cố Định Trong Kỳ</h2>
          <span className="text-xs font-mono text-ops-muted">{report?.expenses.length ?? 0} khoản</span>
        </div>
        {(report?.expenses ?? []).length === 0 ? (
          <p className="text-xs text-ops-muted py-6 text-center">
            Chưa khai báo chi phí cố định (thuê mặt bằng, điện nước, marketing) cho kỳ này.
          </p>
        ) : (
          <div className="divide-y divide-ops-border text-xs">
            {report!.expenses.map((ex) => (
              <div key={ex.id} className="py-2.5 flex items-center justify-between gap-3">
                <div>
                  <span className="font-mono text-[10px] px-1.5 py-0.5 rounded bg-ops-bg border border-ops-border mr-2">
                    {ex.category} · {ex.periodMonth}
                  </span>
                  <strong className="text-ops-ink">{ex.title}</strong>
                  {ex.notes && <span className="text-ops-muted ml-2">({ex.notes})</span>}
                </div>
                <div className="flex items-center gap-3">
                  <span className="font-mono font-bold text-ops-ink">{formatVND(ex.amountVnd)}</span>
                  <button
                    type="button"
                    onClick={() => void handleDeleteExpense(ex.id)}
                    className="text-rose-600 hover:text-rose-800 cursor-pointer"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Modal Add Operating Expense */}
      {expenseModal && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">Thêm Chi Phí Vận Hành Cố Định</h3>
              <button type="button" onClick={() => setExpenseModal(false)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleAddExpense} className="space-y-3">
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-semibold mb-1">Kỳ tháng</label>
                  <input
                    type="month"
                    value={expMonth}
                    onChange={(e) => setExpMonth(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs font-mono"
                    required
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Nhóm chi phí</label>
                  <select
                    value={expCategory}
                    onChange={(e) => setExpCategory(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  >
                    <option value="RENT">Thuê mặt bằng</option>
                    <option value="UTILITIES">Điện / Nước / Gas</option>
                    <option value="MARKETING">Marketing / Quảng cáo</option>
                    <option value="OTHER">Vận hành khác</option>
                  </select>
                </div>
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">Tên khoản chi</label>
                <input
                  type="text"
                  value={expTitle}
                  onChange={(e) => setExpTitle(e.target.value)}
                  placeholder="VD: Tiền thuê mặt bằng tháng này"
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  required
                />
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">Số tiền (VND)</label>
                <input
                  type="number"
                  min={0}
                  step={10000}
                  value={expAmount}
                  onChange={(e) => setExpAmount(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm font-bold"
                  required
                />
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">Ghi chú</label>
                <input
                  type="text"
                  value={expNotes}
                  onChange={(e) => setExpNotes(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setExpenseModal(false)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting}
                  className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  Lưu Chi Phí
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      <AdminToast message={toastMsg} />
    </div>
  );
}
