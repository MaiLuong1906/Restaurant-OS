'use client';

import * as React from 'react';
import {
  Calculator,
  Lock,
  CheckCircle2,
  SlidersHorizontal,
  Plus,
  Trash2,
  X,
} from 'lucide-react';
import { formatVND } from '@/lib/utils';
import { AdminToast, useAdminToast, KpiCard } from '@/components/admin';
import {
  adminHrInventoryService,
  AdminPayrollSummaryDto,
  PayrollAdjustmentCategory,
  PayrollAdjustmentItemDto,
  PayrollEntryDto,
} from '@/services/adminHrInventoryService';

const ADJUSTMENT_CATEGORY_META: Record<
  PayrollAdjustmentCategory,
  { label: string; sign: '+' | '-'; badgeClass: string; amountClass: string }
> = {
  LATE_PENALTY: {
    label: 'Phạt đi trễ',
    sign: '-',
    badgeClass: 'bg-rose-50 text-rose-700 border-rose-200',
    amountClass: 'text-rose-700',
  },
  VIOLATION: {
    label: 'Phạt vi phạm',
    sign: '-',
    badgeClass: 'bg-red-50 text-red-700 border-red-200',
    amountClass: 'text-rose-700',
  },
  BONUS: {
    label: 'Thưởng nóng',
    sign: '+',
    badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    amountClass: 'text-emerald-700',
  },
  ADVANCE: {
    label: 'Tạm ứng',
    sign: '-',
    badgeClass: 'bg-amber-50 text-amber-800 border-amber-200',
    amountClass: 'text-amber-800',
  },
};

const QUICK_LOG_PRESETS: Array<{
  label: string;
  category: PayrollAdjustmentCategory;
  amountVnd: number;
  reason: string;
}> = [
  { label: 'Đi trễ (-50k)', category: 'LATE_PENALTY', amountVnd: 50000, reason: 'Đi trễ ca làm việc' },
  { label: 'Vi phạm (-100k)', category: 'VIOLATION', amountVnd: 100000, reason: 'Vi phạm nội quy trong ca' },
  { label: 'Thưởng nóng (+100k)', category: 'BONUS', amountVnd: 100000, reason: 'Thưởng nóng phục vụ xuất sắc' },
  { label: 'Tạm ứng (-500k)', category: 'ADVANCE', amountVnd: 500000, reason: 'Tạm ứng lương giữa tháng' },
];

function getTodayLocalIso(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  const d = String(now.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function getCurrentMonthKey(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
}

export default function AdminPayrollPage() {
  const [month, setMonth] = React.useState<string>(() => getCurrentMonthKey());
  const [tipPoolInput, setTipPoolInput] = React.useState<string>('0');
  const [payroll, setPayroll] = React.useState<AdminPayrollSummaryDto | null>(null);
  const [adjustments, setAdjustments] = React.useState<PayrollAdjustmentItemDto[]>([]);
  const [busy, setBusy] = React.useState(false);
  const [errorMsg, setErrorMsg] = React.useState<string | null>(null);
  const [showPinModal, setShowPinModal] = React.useState(false);
  const [managerPin, setManagerPin] = React.useState('');
  const [approveNote, setApproveNote] = React.useState('');
  const [adjustingEntry, setAdjustingEntry] = React.useState<PayrollEntryDto | null>(null);
  const [adjustBonus, setAdjustBonus] = React.useState<string>('0');
  const [adjustDeductions, setAdjustDeductions] = React.useState<string>('0');
  const [adjustAdvance, setAdjustAdvance] = React.useState<string>('0');
  const [adjustNote, setAdjustNote] = React.useState<string>('');
  const [showQuickLogModal, setShowQuickLogModal] = React.useState(false);
  const [quickLogForm, setQuickLogForm] = React.useState<{
    staffId: string;
    workDate: string;
    category: PayrollAdjustmentCategory;
    amountVnd: string;
    reason: string;
  }>(() => ({
    staffId: '',
    workDate: getTodayLocalIso(),
    category: 'LATE_PENALTY',
    amountVnd: '50000',
    reason: '',
  }));
  const { toastMsg, showToast } = useAdminToast(3500);

  const loadPayroll = React.useCallback(async () => {
    setErrorMsg(null);
    try {
      const [data, adjList] = await Promise.all([
        adminHrInventoryService.getPayroll(month),
        adminHrInventoryService.getPayrollAdjustments(month),
      ]);
      setPayroll(data);
      setAdjustments(adjList);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Không thể tải bảng lương.');
    }
  }, [month]);

  React.useEffect(() => {
    void loadPayroll();
  }, [loadPayroll]);

  const handleGenerate = async () => {
    const tipPool = Number.parseInt(tipPoolInput.replace(/\D/g, ''), 10) || 0;
    setBusy(true);
    try {
      const data = await adminHrInventoryService.generatePayroll(month, tipPool);
      setPayroll(data);
      showToast(`Đã tính tự động bảng lương tháng ${month} & phân bổ Quỹ Tip ${formatVND(tipPool)}!`);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể tính bảng lương.');
    } finally {
      setBusy(false);
    }
  };

  const handleApprove = async (e: React.FormEvent) => {
    e.preventDefault();
    if (managerPin.trim().length < 4) {
      showToast('Vui lòng nhập mã PIN hợp lệ.');
      return;
    }
    setBusy(true);
    try {
      const data = await adminHrInventoryService.approvePayroll(month, managerPin.trim(), approveNote.trim() || undefined);
      setPayroll(data);
      setShowPinModal(false);
      setManagerPin('');
      showToast(`Đã chốt & phát hành phiếu lương tháng ${month} (FINAL — chờ xác nhận chi trả)!`);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Xác thực PIN hoặc chốt bảng lương thất bại.');
    } finally {
      setBusy(false);
    }
  };

  const handleOpenAdjustModal = (entry: PayrollEntryDto) => {
    setAdjustingEntry(entry);
    setAdjustBonus(String(entry.bonus ?? 0));
    setAdjustDeductions(String(entry.deductions ?? 0));
    setAdjustAdvance(String(entry.advanceAmount ?? 0));
    setAdjustNote(entry.paymentNote ?? '');
  };

  const handleSaveAdjustment = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!adjustingEntry) return;
    const bonus = Number.parseInt(adjustBonus.replace(/\D/g, ''), 10) || 0;
    const deductions = Number.parseInt(adjustDeductions.replace(/\D/g, ''), 10) || 0;
    const advanceAmount = Number.parseInt(adjustAdvance.replace(/\D/g, ''), 10) || 0;
    setBusy(true);
    try {
      const data = await adminHrInventoryService.adjustPayslip(adjustingEntry.id, {
        bonus,
        deductions,
        advanceAmount,
        note: adjustNote.trim() || undefined,
      });
      setPayroll(data);
      setAdjustingEntry(null);
      showToast(`Đã cập nhật điều chỉnh lương cho ${adjustingEntry.staffName}.`);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể cập nhật điều chỉnh phiếu lương.');
    } finally {
      setBusy(false);
    }
  };

  const handleOpenQuickLogModal = () => {
    const todayIso = getTodayLocalIso();
    const defaultWorkDate = todayIso.startsWith(month) ? todayIso : `${month}-01`;
    setQuickLogForm({
      staffId: entries[0]?.staffId ?? '',
      workDate: defaultWorkDate,
      category: 'LATE_PENALTY',
      amountVnd: '50000',
      reason: '',
    });
    setShowQuickLogModal(true);
  };

  const handleCreateQuickLog = async (e: React.FormEvent) => {
    e.preventDefault();
    const amountVnd = Number.parseInt(quickLogForm.amountVnd.replace(/\D/g, ''), 10) || 0;
    if (!quickLogForm.staffId || amountVnd < 1000 || !quickLogForm.reason.trim()) {
      showToast('Vui lòng chọn nhân sự, nhập số tiền (≥ 1.000đ) và lý do.');
      return;
    }
    setBusy(true);
    try {
      await adminHrInventoryService.createPayrollAdjustment({
        staffId: quickLogForm.staffId,
        workDate: quickLogForm.workDate,
        category: quickLogForm.category,
        amountVnd,
        reason: quickLogForm.reason.trim(),
      });
      setShowQuickLogModal(false);
      await loadPayroll();
      showToast('Đã ghi nhận thưởng/phạt và tự động ánh xạ sang bảng lương.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể ghi nhận thưởng/phạt.');
    } finally {
      setBusy(false);
    }
  };

  const handleDeleteQuickLog = async (adjustmentId: string) => {
    setBusy(true);
    try {
      await adminHrInventoryService.deletePayrollAdjustment(adjustmentId);
      await loadPayroll();
      showToast('Đã xóa bản ghi và cập nhật lại bảng lương.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể xóa bản ghi thưởng/phạt.');
    } finally {
      setBusy(false);
    }
  };

  const handleMarkPaid = async () => {
    setBusy(true);
    try {
      const data = await adminHrInventoryService.markPayrollPaid(month, 'Đã hoàn tất chi trả lương & quỹ Tip');
      setPayroll(data);
      showToast(`Đã xác nhận chi trả bảng lương & quỹ Tip tháng ${month}!`);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể xác nhận chi trả bảng lương.');
    } finally {
      setBusy(false);
    }
  };

  const entries = payroll?.entries ?? [];
  const hasUnpaidFinalEntries =
    Boolean(payroll?.isLocked) && entries.some((e) => e.paymentStatus !== 'PAID');

  return (
    <div className="p-4 sm:p-6 lg:p-8 max-w-7xl mx-auto space-y-6">
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-4">
        <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Bảng Lương &amp; Phân Bổ Quỹ Thưởng</h1>

        <div className="flex items-center gap-2 shrink-0 flex-wrap">
          <input
            type="month"
            value={month}
            onChange={(e) => setMonth(e.target.value)}
            className="px-3 py-2 text-xs bg-white border border-ops-border rounded-lg font-mono font-bold shrink-0"
          />
          {!payroll?.isLocked && (
            <>
              {entries.length > 0 && (
                <button
                  type="button"
                  disabled={busy}
                  onClick={handleOpenQuickLogModal}
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-white hover:bg-ops-bg text-ops-ink border border-ops-border rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
                >
                  <Plus className="h-3.5 w-3.5" />
                  Ghi Nhận Thưởng / Phạt
                </button>
              )}
              <button
                type="button"
                disabled={busy}
                onClick={() => void handleGenerate()}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-indigo-600 hover:bg-indigo-700 text-white rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
              >
                <Calculator className="h-3.5 w-3.5" />
                Tính Lương
              </button>
              {entries.length > 0 && (
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => setShowPinModal(true)}
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
                >
                  <Lock className="h-3.5 w-3.5" />
                  Duyệt &amp; Khóa
                </button>
              )}
            </>
          )}
          {hasUnpaidFinalEntries && (
            <button
              type="button"
              disabled={busy}
              onClick={() => void handleMarkPaid()}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-emerald-700 hover:bg-emerald-800 text-white rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
            >
              <CheckCircle2 className="h-3.5 w-3.5" />
              Đã Chi Trả
            </button>
          )}
        </div>
      </div>

      {/* Cấu hình Quỹ Thưởng */}
      {!payroll?.isLocked && (
        <div className="bg-white border border-ops-border rounded-xl p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div className="text-xs">
            <strong className="text-ops-ink">Tổng Quỹ Thưởng kỳ {month} (VND)</strong>
          </div>
          <input
            type="number"
            min={0}
            step={100000}
            placeholder="0"
            value={tipPoolInput}
            onChange={(e) => setTipPoolInput(e.target.value)}
            className="w-full sm:w-52 px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm font-bold text-right"
          />
        </div>
      )}

      {/* KPIs */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard
          title="Trạng Thái Kỳ Lương"
          value={payroll?.isLocked ? 'ĐÃ PHÊ DUYỆT' : 'DỰ TÍNH'}
          badge={{
            text: `${payroll?.staffCount ?? 0} nhân sự`,
            variant: payroll?.isLocked ? 'success' : 'warning',
          }}
        />
        <KpiCard title="Tổng Giờ Công Toàn Quán" value={`${payroll?.totalWorkedHours ?? 0} giờ`} />
        <KpiCard title="Tổng Quỹ Thưởng Đã Chia" value={formatVND(payroll?.totalTipPool ?? 0)} />
        <KpiCard
          title="Tổng Thực Lĩnh"
          value={formatVND(payroll?.totalNetPayroll ?? 0)}
          badge={{ text: 'VND', variant: 'success' }}
        />
      </div>

      {errorMsg && (
        <div className="p-4 rounded-xl bg-rose-50 border border-rose-200 text-rose-800 text-sm">{errorMsg}</div>
      )}

      {/* Table */}
      <div className="bg-white border border-ops-border rounded-xl p-5 overflow-x-auto">
        <table className="w-full text-left border-collapse text-xs min-w-[880px]">
          <thead>
            <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
              <th className="py-2.5 px-3">Nhân sự</th>
              <th className="py-2.5 px-3 text-right">Giờ công</th>
              <th className="py-2.5 px-3 text-right">Lương cơ bản</th>
              <th className="py-2.5 px-3 text-right">Phụ cấp &amp; Thưởng</th>
              <th className="py-2.5 px-3 text-right">Tiền Tip</th>
              <th className="py-2.5 px-3 text-right">Khấu trừ &amp; Phạt</th>
              <th className="py-2.5 px-3 text-right">Thực lĩnh</th>
              <th className="py-2.5 px-3">Trạng thái</th>
              {!payroll?.isLocked && <th className="py-2.5 px-3 text-right">Thao tác</th>}
            </tr>
          </thead>
          <tbody className="divide-y divide-ops-border">
            {entries.length === 0 ? (
              <tr>
                <td colSpan={payroll?.isLocked ? 8 : 9} className="py-10 text-center text-ops-muted">
                  Chưa có bảng lương cho tháng {month}. Nhấn &quot;Tính Lương&quot; để khởi tạo tự động.
                </td>
              </tr>
            ) : (
              entries.map((e) => {
                const totalDeductions = e.bhxhAmount + e.deductions + e.advanceAmount;
                return (
                  <tr key={e.id} className="hover:bg-ops-bg/50">
                    <td className="py-3 px-3">
                      <div className="font-bold text-ops-ink">{e.staffName}</div>
                      <div className="text-[11px] text-ops-muted font-mono">
                        {e.employeeCode} · {e.roleCode}
                      </div>
                      {e.paymentNote && (
                        <div className="text-[11px] text-amber-800 italic mt-0.5 max-w-[220px] truncate" title={e.paymentNote}>
                          “{e.paymentNote}”
                        </div>
                      )}
                    </td>
                    <td className="py-3 px-3 text-right font-mono">{e.workedHours}h</td>
                    <td className="py-3 px-3 text-right font-mono">{formatVND(e.baseSalary)}</td>
                    <td className="py-3 px-3 text-right font-mono">
                      <div>{formatVND(e.allowance)}</div>
                      {e.bonus > 0 && (
                        <div className="text-[11px] text-emerald-700 font-semibold">
                          Thưởng +{formatVND(e.bonus)}
                        </div>
                      )}
                    </td>
                    <td className="py-3 px-3 text-right font-mono font-bold text-emerald-700">
                      +{formatVND(e.tipAmount)}
                    </td>
                    <td className="py-3 px-3 text-right font-mono text-rose-700">
                      <div>-{formatVND(totalDeductions)}</div>
                      {(e.deductions > 0 || e.advanceAmount > 0) && (
                        <div className="text-[10px] text-rose-600">
                          {e.deductions > 0 ? `Phạt ${formatVND(e.deductions)}` : ''}
                          {e.deductions > 0 && e.advanceAmount > 0 ? ' · ' : ''}
                          {e.advanceAmount > 0 ? `Ứng ${formatVND(e.advanceAmount)}` : ''}
                        </div>
                      )}
                    </td>
                    <td className="py-3 px-3 text-right font-mono font-bold text-ops-ink">
                      {formatVND(e.netSalary)}
                    </td>
                    <td className="py-3 px-3">
                      <span
                        className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold border whitespace-nowrap ${
                          e.status === 'FINAL'
                            ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                            : 'bg-amber-50 text-amber-800 border-amber-300'
                        }`}
                      >
                        {e.status === 'FINAL' && <CheckCircle2 className="h-3 w-3" />}
                        {e.status === 'FINAL'
                          ? e.paymentStatus === 'PAID'
                            ? 'Đã chốt · Đã chi trả'
                            : 'Đã chốt · Chờ chi trả'
                          : 'Dự tính'}
                      </span>
                    </td>
                    {!payroll?.isLocked && (
                      <td className="py-3 px-3 text-right">
                        {e.status !== 'FINAL' && (
                          <button
                            type="button"
                            disabled={busy}
                            onClick={() => handleOpenAdjustModal(e)}
                            className="inline-flex items-center gap-1 px-2.5 py-1.5 bg-white hover:bg-ops-bg border border-ops-border rounded-lg text-[11px] font-semibold text-ops-ink whitespace-nowrap cursor-pointer"
                          >
                            <SlidersHorizontal className="h-3 w-3" />
                            Điều chỉnh
                          </button>
                        )}
                      </td>
                    )}
                  </tr>
                );
              })
            )}
          </tbody>
        </table>
      </div>

      {/* Sổ ghi nhận nhanh Thưởng / Phạt trong tháng */}
      <div className="bg-white border border-ops-border rounded-xl p-5 space-y-3">
        <div className="flex items-center justify-between gap-2">
          <h2 className="text-base font-bold text-ops-ink">
            Sổ Ghi Nhận Thưởng / Phạt Đi Trễ Kỳ {month} ({adjustments.length})
          </h2>
          {!payroll?.isLocked && entries.length > 0 && (
            <button
              type="button"
              disabled={busy}
              onClick={handleOpenQuickLogModal}
              className="inline-flex items-center gap-1 px-3 py-1.5 bg-ops-bg hover:bg-stone-200/70 text-ops-ink border border-ops-border rounded-lg text-xs font-semibold whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Plus className="h-3.5 w-3.5" />
              Thêm ghi nhận
            </button>
          )}
        </div>

        {adjustments.length === 0 ? (
          <p className="text-xs text-ops-muted py-4 text-center">
            Chưa có ghi nhận thưởng nóng, phạt đi trễ hoặc tạm ứng nào trong tháng {month}.
          </p>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            {adjustments.map((item) => {
              const meta = ADJUSTMENT_CATEGORY_META[item.category] ?? ADJUSTMENT_CATEGORY_META.VIOLATION;
              return (
                <div
                  key={item.id}
                  className="p-3 rounded-lg border border-ops-border bg-ops-bg/50 flex items-start justify-between gap-3 text-xs"
                >
                  <div className="space-y-1 min-w-0">
                    <div className="flex items-center gap-2 flex-wrap">
                      <span className="font-bold text-ops-ink">{item.staffName}</span>
                      <span className="font-mono text-[11px] text-ops-muted">{item.workDate}</span>
                      <span className={`px-2 py-0.5 rounded-full text-[10px] font-bold border ${meta.badgeClass}`}>
                        {meta.label}
                      </span>
                    </div>
                    <div className={`font-mono font-bold ${meta.amountClass}`}>
                      {meta.sign}{formatVND(item.amountVnd)}
                    </div>
                    <div className="text-ops-muted">{item.reason}</div>
                  </div>
                  {!payroll?.isLocked && (
                    <button
                      type="button"
                      disabled={busy}
                      title="Xóa bản ghi"
                      onClick={() => void handleDeleteQuickLog(item.id)}
                      className="p-1.5 rounded-lg text-ops-muted hover:text-rose-600 hover:bg-rose-50 cursor-pointer shrink-0"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* Modal Ghi nhận nhanh Thưởng / Phạt trong ca */}
      {showQuickLogModal && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <div>
                <h3 className="font-bold text-ops-ink">Ghi Nhận Nhanh Thưởng / Phạt Trong Ca</h3>
                <p className="text-xs text-ops-muted">
                  Tự động cộng dồn vào bảng lương &amp; hiển thị lý do trên phiếu lương nhân viên.
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowQuickLogModal(false)}
                className="text-ops-muted cursor-pointer"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div className="flex flex-wrap gap-1.5">
              {QUICK_LOG_PRESETS.map((p) => (
                <button
                  key={p.label}
                  type="button"
                  onClick={() =>
                    setQuickLogForm((prev) => ({
                      ...prev,
                      category: p.category,
                      amountVnd: String(p.amountVnd),
                      reason: p.reason,
                    }))
                  }
                  className="px-2.5 py-1 rounded-full bg-ops-bg hover:bg-stone-200/80 border border-ops-border text-[11px] font-semibold text-ops-ink cursor-pointer"
                >
                  {p.label}
                </button>
              ))}
            </div>

            <form onSubmit={(e) => void handleCreateQuickLog(e)} className="space-y-3">
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Nhân sự</label>
                <select
                  required
                  value={quickLogForm.staffId}
                  onChange={(e) => setQuickLogForm((p) => ({ ...p, staffId: e.target.value }))}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                >
                  <option value="">— Chọn nhân sự —</option>
                  {entries.map((entry) => (
                    <option key={entry.staffId} value={entry.staffId}>
                      {entry.staffName} ({entry.employeeCode})
                    </option>
                  ))}
                </select>
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-semibold text-ops-ink mb-1">Ngày phát sinh</label>
                  <input
                    type="date"
                    required
                    value={quickLogForm.workDate}
                    onChange={(e) => setQuickLogForm((p) => ({ ...p, workDate: e.target.value }))}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold text-ops-ink mb-1">Phân loại</label>
                  <select
                    value={quickLogForm.category}
                    onChange={(e) =>
                      setQuickLogForm((p) => ({
                        ...p,
                        category: e.target.value as PayrollAdjustmentCategory,
                      }))
                    }
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  >
                    <option value="LATE_PENALTY">Phạt đi trễ</option>
                    <option value="VIOLATION">Phạt vi phạm</option>
                    <option value="BONUS">Thưởng nóng</option>
                    <option value="ADVANCE">Tạm ứng</option>
                  </select>
                </div>
              </div>

              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Số tiền (VND)</label>
                <input
                  type="number"
                  required
                  min={1000}
                  step={1000}
                  value={quickLogForm.amountVnd}
                  onChange={(e) => setQuickLogForm((p) => ({ ...p, amountVnd: e.target.value }))}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm text-right"
                />
              </div>

              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Lý do chi tiết</label>
                <textarea
                  required
                  rows={2}
                  value={quickLogForm.reason}
                  onChange={(e) => setQuickLogForm((p) => ({ ...p, reason: e.target.value }))}
                  placeholder="VD: Đi trễ ca sáng 20 phút không báo trước"
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                />
              </div>

              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setShowQuickLogModal(false)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={busy}
                  className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer disabled:opacity-50"
                >
                  {busy ? 'Đang lưu...' : 'Lưu ghi nhận'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Modal Điều chỉnh Thưởng / Phạt / Tạm ứng */}
      {adjustingEntry && (() => {
        const previewBonus = Number.parseInt(adjustBonus.replace(/\D/g, ''), 10) || 0;
        const previewDeductions = Number.parseInt(adjustDeductions.replace(/\D/g, ''), 10) || 0;
        const previewAdvance = Number.parseInt(adjustAdvance.replace(/\D/g, ''), 10) || 0;
        const previewNet = Math.max(
          0,
          adjustingEntry.baseSalary +
            adjustingEntry.allowance +
            previewBonus +
            adjustingEntry.tipAmount -
            adjustingEntry.bhxhAmount -
            previewDeductions -
            previewAdvance
        );
        return (
          <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
            <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
              <div className="flex items-center justify-between border-b border-ops-border pb-3">
                <div>
                  <h3 className="font-bold text-ops-ink">Điều Chỉnh Phiếu Lương</h3>
                  <p className="text-xs text-ops-muted">
                    {adjustingEntry.staffName} ({adjustingEntry.employeeCode}) · Kỳ {month}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => setAdjustingEntry(null)}
                  className="text-ops-muted cursor-pointer"
                >
                  <X className="h-4 w-4" />
                </button>
              </div>
              <form onSubmit={(e) => void handleSaveAdjustment(e)} className="space-y-3">
                <div>
                  <label className="block text-xs font-semibold text-ops-ink mb-1">
                    Thưởng (VND)
                  </label>
                  <input
                    type="number"
                    min={0}
                    step={1000}
                    value={adjustBonus}
                    onChange={(e) => setAdjustBonus(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm text-right"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold text-ops-ink mb-1">
                    Trừ phạt / Đi trễ / Vi phạm (VND)
                  </label>
                  <input
                    type="number"
                    min={0}
                    step={1000}
                    value={adjustDeductions}
                    onChange={(e) => setAdjustDeductions(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm text-right"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold text-ops-ink mb-1">
                    Tạm ứng đã nhận (VND)
                  </label>
                  <input
                    type="number"
                    min={0}
                    step={1000}
                    value={adjustAdvance}
                    onChange={(e) => setAdjustAdvance(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm text-right"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold text-ops-ink mb-1">
                    Ghi chú lý do (hiển thị trên phiếu lương nhân viên)
                  </label>
                  <textarea
                    rows={2}
                    value={adjustNote}
                    onChange={(e) => setAdjustNote(e.target.value)}
                    placeholder="VD: Thưởng chuyên cần 300k; trừ đi trễ 2 buổi (100k)"
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  />
                </div>

                <div className="p-3 bg-ops-bg rounded-lg border border-ops-border flex items-center justify-between text-xs">
                  <span className="text-ops-muted font-semibold">Thực lĩnh mới dự kiến:</span>
                  <span className="font-mono text-base font-bold text-ops-brand">
                    {formatVND(previewNet)}
                  </span>
                </div>

                <div className="flex justify-end gap-2 pt-2">
                  <button
                    type="button"
                    onClick={() => setAdjustingEntry(null)}
                    className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                  >
                    Hủy
                  </button>
                  <button
                    type="submit"
                    disabled={busy}
                    className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer disabled:opacity-50"
                  >
                    {busy ? 'Đang lưu...' : 'Lưu điều chỉnh'}
                  </button>
                </div>
              </form>
            </div>
          </div>
        );
      })()}

      {/* Modal Approve Payroll */}
      {showPinModal && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">Xác Nhận PIN & Phát Hành Bảng Lương {month}</h3>
              <button type="button" onClick={() => setShowPinModal(false)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleApprove} className="space-y-3">
              <div className="p-3 bg-ops-bg rounded-lg text-xs">
                Tổng chi trả: <strong className="font-mono text-ops-brand">{formatVND(payroll?.totalNetPayroll ?? 0)}</strong> cho{' '}
                <strong>{payroll?.staffCount ?? 0}</strong> nhân sự. Sau khi chốt, phiếu lương sẽ hiển thị ngay trên Cổng nhân viên.
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Ghi chú phát hành</label>
                <input
                  type="text"
                  value={approveNote}
                  onChange={(e) => setApproveNote(e.target.value)}
                  placeholder="VD: Chuyển khoản ngày 05 hàng tháng"
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                />
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Mã PIN Chủ quán</label>
                <input
                  type="password"
                  maxLength={6}
                  value={managerPin}
                  onChange={(e) => setManagerPin(e.target.value.replace(/\D/g, ''))}
                  placeholder="••••"
                  className="w-full px-3 py-2.5 bg-ops-bg border border-ops-border rounded-lg font-mono text-center text-lg tracking-[0.4em]"
                  required
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setShowPinModal(false)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={busy}
                  className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  {busy ? 'Đang chốt...' : 'Phê Duyệt & Phát Hành'}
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
