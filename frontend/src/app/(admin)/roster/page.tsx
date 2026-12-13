'use client';

import * as React from 'react';
import {
  ChevronLeft,
  ChevronRight,
  Zap,
  CheckCircle2,
  XCircle,
  Send,
  RefreshCw,
  CalendarDays,
} from 'lucide-react';
import { formatVND } from '@/lib/utils';
import { AdminToast, useAdminToast, KpiCard } from '@/components/admin';
import {
  adminHrInventoryService,
  AiRosterSuggestionDto,
  WeeklyRosterDto,
} from '@/services/adminHrInventoryService';

const SHIFT_OPTIONS = [
  { code: 'OFF', label: 'OFF', style: 'bg-stone-100 text-stone-500 border-stone-200' },
  { code: 'MORNING', label: 'Sáng (08–14)', style: 'bg-sky-50 text-sky-800 border-sky-200' },
  { code: 'AFTERNOON', label: 'Chiều (14–22)', style: 'bg-amber-50 text-amber-800 border-amber-200' },
  { code: 'NIGHT', label: 'Tối (17–23)', style: 'bg-indigo-50 text-indigo-800 border-indigo-200' },
  { code: 'SPLIT', label: 'Gãy (10–21)', style: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
];

const DAY_LABELS = ['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN'];

function addDays(dateStr: string, days: number): string {
  const d = new Date(`${dateStr}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}

function getMondayIso(date = new Date()): string {
  const d = new Date(Date.UTC(date.getFullYear(), date.getMonth(), date.getDate()));
  const day = d.getUTCDay();
  const diff = day === 0 ? -6 : 1 - day;
  d.setUTCDate(d.getUTCDate() + diff);
  return d.toISOString().slice(0, 10);
}

export default function AdminRosterPage() {
  const [weekStart, setWeekStart] = React.useState<string>(() => getMondayIso());
  const [roster, setRoster] = React.useState<WeeklyRosterDto | null>(null);
  const [deptFilter, setDeptFilter] = React.useState<string>('ALL');
  const [loading, setLoading] = React.useState(true);
  const [busy, setBusy] = React.useState(false);
  const [errorMsg, setErrorMsg] = React.useState<string | null>(null);
  const [aiPreview, setAiPreview] = React.useState<AiRosterSuggestionDto | null>(null);
  const { toastMsg, showToast } = useAdminToast(3500);

  const loadRoster = React.useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const data = await adminHrInventoryService.getWeeklyRoster(weekStart);
      setRoster(data);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Không thể tải lịch phân ca.');
    } finally {
      setLoading(false);
    }
  }, [weekStart]);

  React.useEffect(() => {
    void loadRoster();
  }, [loadRoster]);

  const weekDates = React.useMemo(() => {
    const start = roster?.weekStart ?? weekStart;
    return Array.from({ length: 7 }, (_, i) => addDays(start, i));
  }, [roster?.weekStart, weekStart]);

  const handleCycleShift = async (userId: string, shiftDate: string, currentType?: string) => {
    const currentIdx = SHIFT_OPTIONS.findIndex((o) => o.code === (currentType ?? 'OFF'));
    const nextOption = SHIFT_OPTIONS[(currentIdx + 1) % SHIFT_OPTIONS.length];
    try {
      await adminHrInventoryService.upsertWorkShift({
        userId,
        shiftDate,
        shiftType: nextOption.code,
      });
      await loadRoster();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể cập nhật ca.');
    }
  };

  const handleAiOptimizePreview = async () => {
    setBusy(true);
    try {
      const res = await adminHrInventoryService.suggestAiRoster(weekStart, false);
      setAiPreview(res);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể tạo gợi ý tối ưu lịch tuần.');
    } finally {
      setBusy(false);
    }
  };

  const handleConfirmApplyAiRoster = async () => {
    setBusy(true);
    try {
      const res = await adminHrInventoryService.suggestAiRoster(weekStart, true);
      setAiPreview(null);
      showToast(
        `Đã áp dụng ${res.suggestions.length} ca gợi ý (giữ nguyên ca đã ban hành) — ước tính tiết kiệm ${formatVND(res.estimatedLaborSavingsVnd)}!`
      );
      await loadRoster();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể áp dụng lịch gợi ý.');
    } finally {
      setBusy(false);
    }
  };

  const handlePublish = async () => {
    setBusy(true);
    try {
      const res = await adminHrInventoryService.publishRoster(weekStart);
      const warnCount = res.coverageWarnings?.length ?? 0;
      showToast(
        warnCount > 0
          ? `Đã ban hành ${res.publishedShifts} ca (từ hôm nay trở đi). Cảnh báo phủ ca: ${res.coverageWarnings?.[0]}`
          : `Đã ban hành lịch tuần (${res.publishedShifts} ca từ hôm nay trở đi) tới toàn bộ nhân sự!`
      );
      await loadRoster();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể ban hành lịch tuần.');
    } finally {
      setBusy(false);
    }
  };

  const handleLeaveAction = async (id: string, action: 'approve' | 'reject') => {
    setBusy(true);
    try {
      if (action === 'approve') {
        await adminHrInventoryService.approveLeave(id);
        showToast('Đã phê duyệt đơn xin nghỉ phép.');
      } else {
        await adminHrInventoryService.rejectLeave(id);
        showToast('Đã từ chối đơn xin nghỉ phép.');
      }
      await loadRoster();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Thao tác duyệt đơn thất bại.');
    } finally {
      setBusy(false);
    }
  };

  const handleSwapAction = async (id: string, action: 'approve' | 'reject') => {
    setBusy(true);
    try {
      if (action === 'approve') {
        await adminHrInventoryService.approveShiftSwap(id);
        showToast('Đã phê duyệt đổi ca & cập nhật lịch tuần.');
      } else {
        await adminHrInventoryService.rejectShiftSwap(id);
        showToast('Đã từ chối yêu cầu đổi ca.');
      }
      await loadRoster();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Thao tác đổi ca thất bại.');
    } finally {
      setBusy(false);
    }
  };

  const filteredStaff = React.useMemo(() => {
    const rows = roster?.staffRows ?? [];
    if (deptFilter === 'ALL') return rows;
    return rows.filter((r) => r.department === deptFilter);
  }, [roster, deptFilter]);

  return (
    <div className="p-4 sm:p-6 lg:p-8 max-w-7xl mx-auto space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Lịch Phân Ca Tuần & Phê Duyệt Nhân Sự</h1>
          <p className="text-sm text-ops-muted mt-0.5">
            Xếp lịch tuần trực tiếp trên DB, duyệt đơn nghỉ phép / đổi ca (UC_MGR_09) & gợi ý phân ca tuần heuristic (UC_OWN_09)
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            disabled={busy}
            onClick={() => void handleAiOptimizePreview()}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-indigo-600 hover:bg-indigo-700 text-white rounded-lg text-xs font-bold cursor-pointer"
          >
            <Zap className="h-3.5 w-3.5" />
            Gợi Ý Tối Ưu Lịch Tuần
          </button>
          <button
            type="button"
            disabled={busy}
            onClick={() => void handlePublish()}
            className="inline-flex items-center gap-1.5 px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
          >
            <Send className="h-3.5 w-3.5" />
            {roster?.allPublished ? 'Đã Ban Hành' : 'Ban Hành Lịch Tuần'}
          </button>
        </div>
      </div>

      {/* KPIs */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard title="Tổng Nhân Sự Hoạt Động" value={String(roster?.staffRows.length ?? 0)} />
        <KpiCard
          title="Tổng Ca Đã Xếp Trong Tuần"
          value={String(roster?.totalAssignedShifts ?? 0)}
          badge={{
            text: roster?.allPublished ? 'Đã ban hành' : 'Bản nháp',
            variant: roster?.allPublished ? 'success' : 'warning',
          }}
        />
        <KpiCard
          title="Đơn Xin Nghỉ Chờ Duyệt"
          value={String(roster?.pendingLeavesCount ?? 0)}
          badge={{ text: 'UC_MGR_09', variant: (roster?.pendingLeavesCount ?? 0) > 0 ? 'danger' : 'success' }}
        />
        <KpiCard
          title="Yêu Cầu Đổi Ca Chờ Duyệt"
          value={String(roster?.pendingSwapsCount ?? 0)}
          badge={{ text: 'Shift Swap', variant: (roster?.pendingSwapsCount ?? 0) > 0 ? 'warning' : 'success' }}
        />
      </div>

      {errorMsg && (
        <div className="p-4 rounded-xl bg-rose-50 border border-rose-200 text-rose-800 text-sm">{errorMsg}</div>
      )}

      {/* Weekly Roster Grid */}
      <div className="bg-white border border-ops-border rounded-xl p-5 space-y-4">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setWeekStart((w) => addDays(w, -7))}
              className="p-1.5 border border-ops-border rounded-lg hover:bg-ops-bg cursor-pointer"
            >
              <ChevronLeft className="h-4 w-4" />
            </button>
            <div className="flex items-center gap-1.5 px-3 py-1.5 bg-ops-bg border border-ops-border rounded-lg text-xs font-mono font-bold">
              <CalendarDays className="h-3.5 w-3.5 text-ops-brand" />
              {roster?.weekStart ?? weekStart} → {roster?.weekEnd ?? addDays(weekStart, 6)}
            </div>
            <button
              type="button"
              onClick={() => setWeekStart((w) => addDays(w, 7))}
              className="p-1.5 border border-ops-border rounded-lg hover:bg-ops-bg cursor-pointer"
            >
              <ChevronRight className="h-4 w-4" />
            </button>
            <button
              type="button"
              onClick={() => void loadRoster()}
              className="p-1.5 border border-ops-border rounded-lg hover:bg-ops-bg cursor-pointer"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} />
            </button>
          </div>

          <div className="flex items-center gap-1.5 text-xs">
            {['ALL', 'BOH', 'FOH', 'Cashier', 'Management'].map((d) => (
              <button
                key={d}
                type="button"
                onClick={() => setDeptFilter(d)}
                className={`px-2.5 py-1 rounded-lg font-semibold border cursor-pointer ${
                  deptFilter === d
                    ? 'bg-ops-ink text-white border-ops-ink'
                    : 'bg-white text-ops-muted border-ops-border hover:bg-ops-bg'
                }`}
              >
                {d === 'ALL' ? 'Tất cả' : d}
              </button>
            ))}
          </div>
        </div>

        <p className="text-[11px] text-ops-muted">
          Nhấn trực tiếp vào từng ô ngày để xoay vòng ca làm việc (OFF → Sáng → Chiều → Tối → Gãy).
        </p>

        <div className="overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs min-w-[820px]">
            <thead>
              <tr className="border-b border-ops-border text-ops-muted font-mono text-[11px]">
                <th className="py-2.5 px-3 w-52">Nhân sự</th>
                {weekDates.map((d, i) => (
                  <th key={d} className="py-2.5 px-2 text-center">
                    <div className="font-bold text-ops-ink">{DAY_LABELS[i]}</div>
                    <div className="text-[10px]">{d.slice(5)}</div>
                  </th>
                ))}
              </tr>
            </thead>
            <tbody className="divide-y divide-ops-border">
              {filteredStaff.map((row) => (
                <tr key={row.userId} className="hover:bg-ops-bg/40">
                  <td className="py-2.5 px-3">
                    <div className="font-bold text-ops-ink">{row.fullName}</div>
                    <div className="text-[11px] text-ops-muted">
                      {row.roleDisplayName} · {row.department}
                    </div>
                  </td>
                  {weekDates.map((dateStr) => {
                    const cell = row.shiftsByDate[dateStr];
                    const opt =
                      SHIFT_OPTIONS.find((o) => o.code === (cell?.shiftType ?? 'OFF')) ?? SHIFT_OPTIONS[0];
                    return (
                      <td key={dateStr} className="py-2 px-1.5 text-center">
                        <button
                          type="button"
                          onClick={() => void handleCycleShift(row.userId, dateStr, cell?.shiftType)}
                          className={`w-full py-1.5 px-1.5 rounded-lg border text-[11px] font-semibold transition-opacity hover:opacity-80 cursor-pointer ${opt.style}`}
                        >
                          {opt.label}
                        </button>
                      </td>
                    );
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {/* Approvals: Leaves & Shift Swaps */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        {/* Leave Requests */}
        <div className="bg-white border border-ops-border rounded-xl p-5 space-y-3">
          <h2 className="text-base font-bold text-ops-ink">Đơn Xin Nghỉ Phép Chi Nhánh</h2>
          {(roster?.leaveRequests ?? []).length === 0 ? (
            <p className="text-xs text-ops-muted py-6 text-center">Chưa có đơn xin nghỉ phép nào.</p>
          ) : (
            <div className="space-y-2.5 max-h-80 overflow-y-auto">
              {roster!.leaveRequests.map((l) => (
                <div key={l.id} className="p-3 rounded-lg border border-ops-border bg-ops-bg/60 space-y-2 text-xs">
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-bold text-ops-ink">
                      {l.staffName} · <span className="font-mono text-ops-brand">{l.type}</span>
                    </span>
                    <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-white border border-ops-border">
                      {l.status}
                    </span>
                  </div>
                  <div className="text-ops-muted">
                    {l.startDate} → {l.endDate} ({l.calendarDays ?? 1} ngày) · {l.reason}
                  </div>
                  {l.status === 'PENDING' && (
                    <div className="flex justify-end gap-2">
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void handleLeaveAction(l.id, 'reject')}
                        className="inline-flex items-center gap-1 px-2.5 py-1 bg-white border border-rose-200 text-rose-700 rounded text-[11px] font-bold cursor-pointer"
                      >
                        <XCircle className="h-3.5 w-3.5" />
                        Từ chối
                      </button>
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void handleLeaveAction(l.id, 'approve')}
                        className="inline-flex items-center gap-1 px-2.5 py-1 bg-emerald-700 text-white rounded text-[11px] font-bold cursor-pointer"
                      >
                        <CheckCircle2 className="h-3.5 w-3.5" />
                        Duyệt nghỉ
                      </button>
                    </div>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>

        {/* Shift Swaps */}
        <div className="bg-white border border-ops-border rounded-xl p-5 space-y-3">
          <h2 className="text-base font-bold text-ops-ink">Yêu Cầu Đổi Ca Nội Bộ</h2>
          {(roster?.shiftSwaps ?? []).length === 0 ? (
            <p className="text-xs text-ops-muted py-6 text-center">Chưa có yêu cầu đổi ca nào.</p>
          ) : (
            <div className="space-y-2.5 max-h-80 overflow-y-auto">
              {roster!.shiftSwaps.map((s) => (
                <div key={s.id} className="p-3 rounded-lg border border-ops-border bg-ops-bg/60 space-y-2 text-xs">
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-bold text-ops-ink">
                      {s.requesterName} ⇄ {s.targetUserName}
                    </span>
                    <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-white border border-ops-border">
                      {s.status}
                    </span>
                  </div>
                  <div className="text-ops-muted">
                    {s.requesterShiftDate} ({s.requesterShiftType}) ⇄ {s.targetShiftDate} ({s.targetShiftType})
                    {s.reason ? ` · ${s.reason}` : ''}
                  </div>
                  {s.status === 'PENDING_MANAGER' ? (
                    <div className="flex justify-end gap-2">
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void handleSwapAction(s.id, 'reject')}
                        className="inline-flex items-center gap-1 px-2.5 py-1 bg-white border border-rose-200 text-rose-700 rounded text-[11px] font-bold cursor-pointer"
                      >
                        <XCircle className="h-3.5 w-3.5" />
                        Từ chối
                      </button>
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void handleSwapAction(s.id, 'approve')}
                        className="inline-flex items-center gap-1 px-2.5 py-1 bg-emerald-700 text-white rounded text-[11px] font-bold cursor-pointer"
                      >
                        <CheckCircle2 className="h-3.5 w-3.5" />
                        Duyệt đổi ca
                      </button>
                    </div>
                  ) : s.status === 'PENDING_PEER' ? (
                    <div className="text-[11px] text-amber-700 font-medium text-right">
                      Đang chờ đồng nghiệp xác nhận trước khi Quản lý duyệt
                    </div>
                  ) : null}
                </div>
              ))}
            </div>
          )}
        </div>
      </div>

      {/* Modal Preview Gợi Ý Lịch Tuần trước khi áp dụng */}
      {aiPreview && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-2xl p-6 space-y-4 max-h-[85vh] overflow-y-auto">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <div>
                <h3 className="font-bold text-ops-ink">Xem Trước Gợi Ý Phân Ca Tuần ({aiPreview.weekStart})</h3>
                <p className="text-xs text-ops-muted mt-0.5">{aiPreview.strategySummary}</p>
              </div>
              <button type="button" onClick={() => setAiPreview(null)} className="text-ops-muted cursor-pointer">
                <XCircle className="h-5 w-5" />
              </button>
            </div>
            <div className="p-3 bg-indigo-50 border border-indigo-200 rounded-lg text-xs text-indigo-900 flex items-center justify-between">
              <span>Tổng số ca dự kiến bổ sung/điều chỉnh (không ghi đè ca đã ban hành):</span>
              <strong className="font-mono">
                {aiPreview.suggestions.length} ca · Tiết kiệm dự kiến {formatVND(aiPreview.estimatedLaborSavingsVnd)}
              </strong>
            </div>
            <div className="max-h-64 overflow-y-auto border border-ops-border rounded-lg divide-y divide-ops-border text-xs">
              {aiPreview.suggestions.length === 0 ? (
                <div className="p-4 text-center text-ops-muted">
                  Không có ca nháp nào cần bổ sung cho tuần này (các ca tương lai đã được ban hành hoặc đã nghỉ phép).
                </div>
              ) : (
                aiPreview.suggestions.map((sg, idx) => (
                  <div key={`${sg.userId}-${sg.shiftDate}-${idx}`} className="px-3 py-2 flex items-center justify-between gap-2">
                    <div>
                      <span className="font-semibold text-ops-ink">{sg.fullName}</span>
                      <span className="text-ops-muted ml-1.5">({sg.roleCode})</span>
                    </div>
                    <div className="font-mono text-ops-ink">
                      {sg.shiftDate} · <strong className="text-indigo-700">{sg.shiftType}</strong>
                    </div>
                  </div>
                ))
              )}
            </div>
            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setAiPreview(null)}
                className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
              >
                Đóng
              </button>
              {aiPreview.suggestions.length > 0 && (
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => void handleConfirmApplyAiRoster()}
                  className="px-4 py-2 bg-indigo-600 hover:bg-indigo-700 text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  {busy ? 'Đang áp dụng...' : `Xác Nhận Áp Dụng ${aiPreview.suggestions.length} Ca`}
                </button>
              )}
            </div>
          </div>
        </div>
      )}

      <AdminToast message={toastMsg} />
    </div>
  );
}
