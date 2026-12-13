'use client';

import * as React from 'react';
import {
  Calculator,
  Lock,
  CheckCircle2,
  X,
  RefreshCw,
} from 'lucide-react';
import { formatVND } from '@/lib/utils';
import { AdminToast, useAdminToast, KpiCard } from '@/components/admin';
import {
  adminHrInventoryService,
  AdminPayrollSummaryDto,
} from '@/services/adminHrInventoryService';

function getCurrentMonthKey(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
}

export default function AdminPayrollPage() {
  const [month, setMonth] = React.useState<string>(() => getCurrentMonthKey());
  const [tipPoolInput, setTipPoolInput] = React.useState<string>('0');
  const [payroll, setPayroll] = React.useState<AdminPayrollSummaryDto | null>(null);
  const [loading, setLoading] = React.useState(true);
  const [busy, setBusy] = React.useState(false);
  const [errorMsg, setErrorMsg] = React.useState<string | null>(null);
  const [showPinModal, setShowPinModal] = React.useState(false);
  const [managerPin, setManagerPin] = React.useState('');
  const [approveNote, setApproveNote] = React.useState('');
  const { toastMsg, showToast } = useAdminToast(3500);

  const loadPayroll = React.useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const data = await adminHrInventoryService.getPayroll(month);
      setPayroll(data);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Không thể tải bảng lương.');
    } finally {
      setLoading(false);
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
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Bảng Lương Tự Động & Phân Bổ Quỹ Tip</h1>
          <p className="text-sm text-ops-muted mt-0.5">
            Tổng hợp giờ công từ lịch ca thực tế, chia Quỹ Tip theo tỷ lệ giờ làm & phát hành phiếu lương (UC_OWN_05)
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <input
            type="month"
            value={month}
            onChange={(e) => setMonth(e.target.value)}
            className="px-3 py-2 text-xs bg-white border border-ops-border rounded-lg font-mono font-bold"
          />
          <button
            type="button"
            onClick={() => void loadPayroll()}
            className="p-2 bg-white border border-ops-border rounded-lg hover:bg-ops-bg cursor-pointer"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
          {!payroll?.isLocked && (
            <>
              <button
                type="button"
                disabled={busy}
                onClick={() => void handleGenerate()}
                className="inline-flex items-center gap-1.5 px-4 py-2 bg-indigo-600 hover:bg-indigo-700 text-white rounded-lg text-xs font-bold cursor-pointer"
              >
                <Calculator className="h-3.5 w-3.5" />
                Tính Lương & Chia Tip
              </button>
              {entries.length > 0 && (
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => setShowPinModal(true)}
                  className="inline-flex items-center gap-1.5 px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  <Lock className="h-3.5 w-3.5" />
                  Phê Duyệt & Khóa Lương
                </button>
              )}
            </>
          )}
          {hasUnpaidFinalEntries && (
            <button
              type="button"
              disabled={busy}
              onClick={() => void handleMarkPaid()}
              className="inline-flex items-center gap-1.5 px-4 py-2 bg-emerald-700 hover:bg-emerald-800 text-white rounded-lg text-xs font-bold cursor-pointer"
            >
              <CheckCircle2 className="h-3.5 w-3.5" />
              Xác Nhận Đã Chi Trả
            </button>
          )}
        </div>
      </div>

      {/* Tip Pool Config */}
      {!payroll?.isLocked && (
        <div className="bg-white border border-ops-border rounded-xl p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div className="text-xs">
            <strong className="text-ops-ink">Tổng Quỹ Tip tập trung kỳ {month} (nhập tay, VND):</strong>
            <p className="text-ops-muted">
              Nhập số tiền quỹ Tip đã kiểm đếm trong kỳ; hệ thống phân bổ khớp 100% theo tỷ trọng giờ công thực tế (Largest-Remainder).
            </p>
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
        <KpiCard title="Tổng Quỹ Tip Đã Chia" value={formatVND(payroll?.totalTipPool ?? 0)} />
        <KpiCard
          title="Tổng Thực Lĩnh (Net Payroll)"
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
              <th className="py-2.5 px-3 text-right">Phụ cấp</th>
              <th className="py-2.5 px-3 text-right">Tiền Tip</th>
              <th className="py-2.5 px-3 text-right">BHXH / Khấu trừ</th>
              <th className="py-2.5 px-3 text-right">Thực lĩnh</th>
              <th className="py-2.5 px-3">Trạng thái</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-ops-border">
            {entries.length === 0 ? (
              <tr>
                <td colSpan={8} className="py-10 text-center text-ops-muted">
                  Chưa có bảng lương cho tháng {month}. Nhấn &quot;Tính Lương &amp; Chia Tip&quot; để khởi tạo tự động.
                </td>
              </tr>
            ) : (
              entries.map((e) => (
                <tr key={e.id} className="hover:bg-ops-bg/50">
                  <td className="py-3 px-3">
                    <div className="font-bold text-ops-ink">{e.staffName}</div>
                    <div className="text-[11px] text-ops-muted font-mono">
                      {e.employeeCode} · {e.roleCode}
                    </div>
                  </td>
                  <td className="py-3 px-3 text-right font-mono">{e.workedHours}h</td>
                  <td className="py-3 px-3 text-right font-mono">{formatVND(e.baseSalary)}</td>
                  <td className="py-3 px-3 text-right font-mono">{formatVND(e.allowance)}</td>
                  <td className="py-3 px-3 text-right font-mono font-bold text-emerald-700">
                    +{formatVND(e.tipAmount)}
                  </td>
                  <td className="py-3 px-3 text-right font-mono text-rose-700">
                    -{formatVND(e.bhxhAmount + e.deductions)}
                  </td>
                  <td className="py-3 px-3 text-right font-mono font-bold text-ops-ink">
                    {formatVND(e.netSalary)}
                  </td>
                  <td className="py-3 px-3">
                    <span
                      className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold border ${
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
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>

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
