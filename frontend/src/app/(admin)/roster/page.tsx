'use client';

import * as React from 'react';
import {
  ChevronLeft,
  ChevronRight,
  Zap,
  CheckCircle2,
  XCircle,
  Send,
  CalendarDays,
  Plus,
  Trash2,
  ClipboardPenLine,
  X,
} from 'lucide-react';
import { formatVND } from '@/lib/utils';
import { AdminToast, useAdminToast, KpiCard } from '@/components/admin';
import {
  AdminOpenShiftDto,
  AdminShiftRegistrationDto,
  adminHrInventoryService,
  AiRosterSuggestionDto,
  PayrollAdjustmentCategory,
  WeeklyRosterDto,
} from '@/services/adminHrInventoryService';

const SHIFT_OPTIONS = [
  { code: 'OFF', label: 'Nghỉ', style: 'bg-stone-100 text-stone-500 border-stone-200' },
  { code: 'MORNING', label: 'Sáng (08–14)', style: 'bg-sky-50 text-sky-800 border-sky-200' },
  { code: 'AFTERNOON', label: 'Chiều (14–22)', style: 'bg-amber-50 text-amber-800 border-amber-200' },
  { code: 'NIGHT', label: 'Tối (17–23)', style: 'bg-indigo-50 text-indigo-800 border-indigo-200' },
  { code: 'SPLIT', label: 'Gãy (10–21)', style: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
];

const DEPT_LABELS: Record<string, string> = {
  ALL: 'Tất cả',
  BOH: 'Bếp',
  FOH: 'Phục vụ',
  Cashier: 'Thu ngân',
  Management: 'Quản lý',
};

const ROLE_LABELS_VI: Record<string, string> = {
  OWNER: 'Chủ quán',
  MANAGER: 'Quản lý',
  CASHIER: 'Thu ngân',
  WAITER: 'Phục vụ',
  CHEF: 'Đầu bếp',
  STAFF: 'Nhân viên',
};

const SHIFT_TIME_RANGES: Record<string, [number, number]> = {
  MORNING: [8, 14],
  AFTERNOON: [14, 22],
  NIGHT: [17, 23],
  SPLIT: [10, 21],
};

function doShiftCodesOverlap(a: string, b: string): boolean {
  if (a === b) return false;
  const ra = SHIFT_TIME_RANGES[a];
  const rb = SHIFT_TIME_RANGES[b];
  if (!ra || !rb) return false;
  return ra[0] < rb[1] && ra[1] > rb[0];
}

function formatShiftTypeVi(code: string): string {
  return SHIFT_OPTIONS.find((o) => o.code === code)?.label ?? code;
}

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

function getTodayLocalIso(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  const d = String(now.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export default function AdminRosterPage() {
  const [weekStart, setWeekStart] = React.useState<string>(() => getMondayIso());
  const [roster, setRoster] = React.useState<WeeklyRosterDto | null>(null);
  const [openShifts, setOpenShifts] = React.useState<AdminOpenShiftDto[]>([]);
  const [shiftRegistrations, setShiftRegistrations] = React.useState<AdminShiftRegistrationDto[]>([]);
  const [deptFilter, setDeptFilter] = React.useState<string>('ALL');
  const [busy, setBusy] = React.useState(false);
  const [errorMsg, setErrorMsg] = React.useState<string | null>(null);
  const [aiPreview, setAiPreview] = React.useState<AiRosterSuggestionDto | null>(null);
  const { toastMsg, showToast } = useAdminToast(3500);

  const loadRoster = React.useCallback(async () => {
    setErrorMsg(null);
    try {
      const [data, openList, regList] = await Promise.all([
        adminHrInventoryService.getWeeklyRoster(weekStart),
        adminHrInventoryService.getOpenShifts(weekStart),
        adminHrInventoryService.getShiftRegistrations(weekStart),
      ]);
      setRoster(data);
      setOpenShifts(openList);
      setShiftRegistrations(regList);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Không thể tải lịch phân ca.');
    }
  }, [weekStart]);

  React.useEffect(() => {
    void loadRoster();
  }, [loadRoster]);

  const weekDates = React.useMemo(() => {
    const start = roster?.weekStart ?? weekStart;
    return Array.from({ length: 7 }, (_, i) => addDays(start, i));
  }, [roster?.weekStart, weekStart]);

  const [editingDay, setEditingDay] = React.useState<{
    userId: string;
    fullName: string;
    shiftDate: string;
    selectedTypes: string[];
  } | null>(null);

  const [openShiftModalOpen, setOpenShiftModalOpen] = React.useState(false);
  const [quickLogModalOpen, setQuickLogModalOpen] = React.useState(false);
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

  const handleOpenQuickLogModal = () => {
    setQuickLogForm({
      staffId: roster?.staffRows[0]?.userId ?? '',
      workDate: getTodayLocalIso(),
      category: 'LATE_PENALTY',
      amountVnd: '50000',
      reason: '',
    });
    setQuickLogModalOpen(true);
  };

  const handleSubmitQuickLog = async (e: React.FormEvent) => {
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
      setQuickLogModalOpen(false);
      showToast('Đã ghi nhận lỗi/thưởng trong ca & tự động ánh xạ sang bảng lương tháng.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể ghi nhận lỗi/thưởng.');
    } finally {
      setBusy(false);
    }
  };

  // Tự động đồng bộ đơn đăng ký ca / nghỉ phép / đổi ca khi quay lại tab hoặc định kỳ 15s lúc tab đang mở
  React.useEffect(() => {
    const syncIfVisible = () => {
      if (document.visibilityState === 'visible' && !busy && !editingDay && !openShiftModalOpen) {
        void loadRoster();
      }
    };
    window.addEventListener('focus', syncIfVisible);
    document.addEventListener('visibilitychange', syncIfVisible);
    const intervalId = window.setInterval(syncIfVisible, 15000);
    return () => {
      window.removeEventListener('focus', syncIfVisible);
      document.removeEventListener('visibilitychange', syncIfVisible);
      window.clearInterval(intervalId);
    };
  }, [loadRoster, busy, editingDay, openShiftModalOpen]);
  const [openShiftForm, setOpenShiftForm] = React.useState<{
    dateKey: string;
    shiftType: string;
    role: string;
    slotsTotal: number;
    zone: string;
    note: string;
  }>(() => ({
    dateKey: getTodayLocalIso(),
    shiftType: 'AFTERNOON',
    role: 'WAITER',
    slotsTotal: 2,
    zone: 'Sảnh chính',
    note: '',
  }));

  const handleOpenCreateOpenShiftModal = () => {
    setOpenShiftForm({
      dateKey: getTodayLocalIso(),
      shiftType: 'AFTERNOON',
      role: 'WAITER',
      slotsTotal: 2,
      zone: 'Sảnh chính',
      note: '',
    });
    setOpenShiftModalOpen(true);
  };

  const handleCreateOpenShift = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    try {
      await adminHrInventoryService.createOpenShift({
        dateKey: openShiftForm.dateKey,
        shiftType: openShiftForm.shiftType,
        role: openShiftForm.role,
        slotsTotal: Number(openShiftForm.slotsTotal) || 1,
        zone: openShiftForm.zone.trim() || 'Sảnh chính',
        note: openShiftForm.note.trim() || undefined,
      });
      setOpenShiftModalOpen(false);
      await loadRoster();
      showToast('Đã mở ca trống mới để nhân viên đăng ký.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể mở ca trống mới.');
    } finally {
      setBusy(false);
    }
  };

  const handleDeleteOpenShift = async (openShiftId: string) => {
    setBusy(true);
    try {
      await adminHrInventoryService.deleteOpenShift(openShiftId);
      await loadRoster();
      showToast('Đã xóa ca trống.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể xóa ca trống.');
    } finally {
      setBusy(false);
    }
  };

  const handleRegistrationAction = async (id: string, action: 'approve' | 'reject') => {
    setBusy(true);
    try {
      if (action === 'approve') {
        await adminHrInventoryService.approveShiftRegistration(id);
        showToast('Đã phê duyệt đăng ký ca & tự động cập nhật lên lịch tuần.');
      } else {
        await adminHrInventoryService.rejectShiftRegistration(id);
        showToast('Đã từ chối đăng ký ca & hoàn trả chỗ trống.');
      }
      await loadRoster();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Thao tác duyệt đăng ký ca thất bại.');
    } finally {
      setBusy(false);
    }
  };

  const handleOpenDayEditor = (
    userId: string,
    fullName: string,
    shiftDate: string,
    existingTypes: string[]
  ) => {
    setEditingDay({
      userId,
      fullName,
      shiftDate,
      selectedTypes: existingTypes.filter((t) => t !== 'OFF'),
    });
  };

  const handleToggleDayShiftType = (code: string) => {
    setEditingDay((prev) => {
      if (!prev) return null;
      if (prev.selectedTypes.includes(code)) {
        return { ...prev, selectedTypes: prev.selectedTypes.filter((t) => t !== code) };
      }
      const conflicting = prev.selectedTypes.find((t) => doShiftCodesOverlap(t, code));
      if (conflicting) {
        showToast(
          `Ca ${formatShiftTypeVi(code)} bị trùng khung giờ với ca ${formatShiftTypeVi(conflicting)}.`
        );
        return prev;
      }
      return { ...prev, selectedTypes: [...prev.selectedTypes, code] };
    });
  };

  const handleSaveDayShifts = async () => {
    if (!editingDay) return;
    setBusy(true);
    try {
      await adminHrInventoryService.setDayShifts({
        userId: editingDay.userId,
        shiftDate: editingDay.shiftDate,
        shiftTypes: editingDay.selectedTypes,
      });
      setEditingDay(null);
      await loadRoster();
      showToast('Đã cập nhật lịch ca trong ngày.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể cập nhật ca.');
    } finally {
      setBusy(false);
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
        <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Lịch Phân Ca Tuần &amp; Phê Duyệt Nhân Sự</h1>

        <div className="flex items-center gap-2 shrink-0 flex-wrap">
          <button
            type="button"
            disabled={busy}
            onClick={handleOpenQuickLogModal}
            className="inline-flex items-center gap-1.5 px-3 py-2 bg-white hover:bg-ops-bg text-ops-ink border border-ops-border rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
          >
            <ClipboardPenLine className="h-3.5 w-3.5" />
            Ghi Nhận Lỗi / Thưởng
          </button>
          {/* Tạm ẩn nút Mở Ca Trống khi khối Ca Trống đang ẩn */}
          {false && (
            <button
              type="button"
              disabled={busy}
              onClick={handleOpenCreateOpenShiftModal}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-white hover:bg-ops-bg text-ops-ink border border-ops-border rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Plus className="h-3.5 w-3.5" />
              Mở Ca Trống
            </button>
          )}
          <button
            type="button"
            disabled={busy}
            onClick={() => void handleAiOptimizePreview()}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-indigo-600 hover:bg-indigo-700 text-white rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Zap className="h-3.5 w-3.5" />
            Gợi Ý Lịch Tuần
          </button>
          <button
            type="button"
            disabled={busy}
            onClick={() => void handlePublish()}
            className="inline-flex items-center gap-1.5 px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Send className="h-3.5 w-3.5" />
            {roster?.allPublished ? 'Đã Ban Hành' : 'Ban Hành Lịch'}
          </button>
        </div>
      </div>

      {/* KPIs */}
      <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
        <KpiCard title="Nhân Sự Hoạt Động" value={String(roster?.staffRows.length ?? 0)} />
        <KpiCard
          title="Ca Đã Xếp Trong Tuần"
          value={String(roster?.totalAssignedShifts ?? 0)}
          badge={{
            text: roster?.allPublished ? 'Đã ban hành' : 'Bản nháp',
            variant: roster?.allPublished ? 'success' : 'warning',
          }}
        />
        {/* Tạm ẩn 2 thẻ KPI Nghỉ Phép & Đổi Ca cho đồng bộ với phần phê duyệt đang ẩn */}
        {false && (
          <>
            <KpiCard
              title="Đơn Xin Nghỉ Chờ Duyệt"
              value={String(roster?.pendingLeavesCount ?? 0)}
              badge={{
                text: (roster?.pendingLeavesCount ?? 0) > 0 ? 'Chờ duyệt' : 'Đã xử lý',
                variant: (roster?.pendingLeavesCount ?? 0) > 0 ? 'danger' : 'success',
              }}
            />
            <KpiCard
              title="Yêu Cầu Đổi Ca Chờ Duyệt"
              value={String(roster?.pendingSwapsCount ?? 0)}
              badge={{
                text: (roster?.pendingSwapsCount ?? 0) > 0 ? 'Chờ duyệt' : 'Đã xử lý',
                variant: (roster?.pendingSwapsCount ?? 0) > 0 ? 'warning' : 'success',
              }}
            />
          </>
        )}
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
          </div>

          <div className="flex flex-wrap items-center gap-1.5 text-xs">
            {['ALL', 'BOH', 'FOH', 'Cashier', 'Management'].map((d) => (
              <button
                key={d}
                type="button"
                onClick={() => setDeptFilter(d)}
                className={`px-2.5 py-1 rounded-lg font-semibold border whitespace-nowrap cursor-pointer ${
                  deptFilter === d
                    ? 'bg-ops-ink text-white border-ops-ink'
                    : 'bg-white text-ops-muted border-ops-border hover:bg-ops-bg'
                }`}
              >
                {DEPT_LABELS[d] ?? d}
              </button>
            ))}
          </div>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full table-fixed text-left border-collapse text-xs min-w-[920px]">
            <thead>
              <tr className="border-b border-ops-border text-ops-muted font-mono text-[11px]">
                <th className="py-2.5 px-3 w-48">Nhân sự</th>
                {weekDates.map((d, i) => (
                  <th key={d} className="py-2.5 px-1.5 text-center w-[108px]">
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
                    <div className="font-bold text-ops-ink truncate">{row.fullName}</div>
                    <div className="text-[11px] text-ops-muted truncate">
                      {row.roleDisplayName} · {DEPT_LABELS[row.department] ?? row.department}
                    </div>
                  </td>
                  {weekDates.map((dateStr) => {
                    const dayShifts =
                      row.shiftsListByDate?.[dateStr] ??
                      (row.shiftsByDate[dateStr] ? [row.shiftsByDate[dateStr]] : []);
                    const hasOnLeave = dayShifts.some((s) => s.status === 'ON_LEAVE');
                    const activeShifts = dayShifts.filter((s) => s.status !== 'ON_LEAVE');
                    const activeTypes = activeShifts.map((s) => s.shiftType);

                    return (
                      <td key={dateStr} className="py-2 px-1 text-center align-top">
                        <button
                          type="button"
                          onClick={() => {
                            if (hasOnLeave) {
                              showToast(
                                `${row.fullName} đang trong kỳ nghỉ phép đã duyệt ngày ${dateStr}, không thể chỉnh sửa ca trực tiếp.`
                              );
                              return;
                            }
                            handleOpenDayEditor(row.userId, row.fullName, dateStr, activeTypes);
                          }}
                          className="w-full space-y-1 cursor-pointer group text-left"
                        >
                          {hasOnLeave ? (
                            <span className="block w-full text-center py-1.5 px-1.5 rounded-lg border text-[11px] font-bold whitespace-nowrap bg-rose-50 text-rose-700 border-rose-200 group-hover:opacity-80">
                              Nghỉ phép
                            </span>
                          ) : activeShifts.length === 0 ? (
                            <span className="block w-full text-center py-1.5 px-1.5 rounded-lg border text-[11px] font-semibold whitespace-nowrap bg-stone-100 text-stone-500 border-stone-200 group-hover:opacity-80">
                              Nghỉ
                            </span>
                          ) : (
                            activeShifts.map((cell) => {
                              const opt =
                                SHIFT_OPTIONS.find((o) => o.code === cell.shiftType) ??
                                SHIFT_OPTIONS[1];
                              return (
                                <span
                                  key={cell.shiftId}
                                  className={`block w-full text-center py-1 px-1.5 rounded-lg border text-[11px] font-semibold whitespace-nowrap group-hover:opacity-80 ${opt.style}`}
                                >
                                  {opt.label}
                                </span>
                              );
                            })
                          )}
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

      {/* Tạm ẩn toàn bộ khối Ca Trống, Đăng Ký Ca Trống, Nghỉ Phép & Đổi Ca (không xóa code để dễ bật lại) */}
      {false && (
        <>
      {/* Open Shifts Currently Published For Registration */}
      <div className="bg-white border border-ops-border rounded-xl p-5 space-y-3">
        <div className="flex items-center justify-between gap-2">
          <h2 className="text-base font-bold text-ops-ink">
            Ca Trống Đang Mở Đăng Ký ({openShifts.length})
          </h2>
          <button
            type="button"
            disabled={busy}
            onClick={handleOpenCreateOpenShiftModal}
            className="inline-flex items-center gap-1 px-3 py-1.5 bg-ops-bg hover:bg-stone-200/70 text-ops-ink border border-ops-border rounded-lg text-xs font-semibold whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Plus className="h-3.5 w-3.5" />
            Mở thêm ca
          </button>
        </div>

        {openShifts.length === 0 ? (
          <p className="text-xs text-ops-muted py-4 text-center">
            Chưa có ca trống nào được mở trong tuần này.
          </p>
        ) : (
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
            {openShifts.map((os) => {
              const isFull = os.slotsTaken >= os.slotsTotal;
              const startStr = os.startTime.slice(0, 5);
              const endStr = os.endTime.slice(0, 5);
              return (
                <div
                  key={os.id}
                  className="p-3 rounded-lg border border-ops-border bg-ops-bg/50 flex items-start justify-between gap-2 text-xs"
                >
                  <div className="space-y-1 min-w-0">
                    <div className="flex items-center gap-1.5 flex-wrap">
                      <span className="font-mono font-bold text-ops-ink">{os.dateKey}</span>
                      <span className="px-1.5 py-0.5 rounded bg-white border border-ops-border font-semibold text-ops-brand text-[10px]">
                        {ROLE_LABELS_VI[os.role] ?? os.role}
                      </span>
                    </div>
                    <div className="font-bold text-ops-ink">
                      {os.title} ({startStr}–{endStr})
                    </div>
                    <div className="text-[11px] text-ops-muted">
                      {os.zone} ·{' '}
                      <span className={isFull ? 'text-rose-600 font-bold' : 'text-emerald-700 font-bold'}>
                        Đã đăng ký {os.slotsTaken}/{os.slotsTotal}
                      </span>
                    </div>
                    {os.note && (
                      <div className="text-[11px] text-ops-muted italic truncate" title={os.note}>
                        “{os.note}”
                      </div>
                    )}
                  </div>
                  {os.slotsTaken === 0 && (
                    <button
                      type="button"
                      disabled={busy}
                      title="Xóa ca trống"
                      onClick={() => void handleDeleteOpenShift(os.id)}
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

      {/* Shift Registration Approvals */}
      <div className="bg-white border border-ops-border rounded-xl p-5 space-y-3">
        <h2 className="text-base font-bold text-ops-ink">
          Đơn Đăng Ký Ca Trống ({shiftRegistrations.filter((r) => r.status === 'PENDING' || r.status === 'REGISTERED').length} chờ duyệt)
        </h2>
        {shiftRegistrations.length === 0 ? (
          <p className="text-xs text-ops-muted py-4 text-center">
            Chưa có nhân viên nào đăng ký ca trống trong tuần này.
          </p>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3 max-h-80 overflow-y-auto">
            {shiftRegistrations.map((reg) => {
              const isPending = reg.status === 'PENDING' || reg.status === 'REGISTERED';
              const statusLabel = isPending
                ? 'Chờ duyệt'
                : reg.status === 'APPROVED'
                  ? 'Đã duyệt'
                  : 'Từ chối';
              const statusClass = isPending
                ? 'bg-amber-50 text-amber-800 border-amber-200'
                : reg.status === 'APPROVED'
                  ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                  : 'bg-rose-50 text-rose-700 border-rose-200';

              return (
                <div
                  key={reg.id}
                  className="p-3 rounded-lg border border-ops-border bg-ops-bg/60 space-y-2 text-xs"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-bold text-ops-ink">
                      {reg.staffName} ·{' '}
                      <span className="font-semibold text-ops-brand">
                        {ROLE_LABELS_VI[reg.staffRole] ?? reg.staffRole}
                      </span>
                    </span>
                    <span className={`px-2 py-0.5 rounded-full text-[10px] font-bold border ${statusClass}`}>
                      {statusLabel}
                    </span>
                  </div>
                  <div className="text-ops-muted">
                    <span className="font-mono font-semibold text-ops-ink">{reg.dateKey}</span> ·{' '}
                    {reg.shiftTitle} ({reg.startTime}–{reg.endTime}) · {reg.zone}
                    {reg.note ? ` · “${reg.note}”` : ''}
                  </div>
                  {isPending && (
                    <div className="flex justify-end gap-2">
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void handleRegistrationAction(reg.id, 'reject')}
                        className="inline-flex items-center gap-1 px-2.5 py-1 bg-white border border-rose-200 text-rose-700 rounded text-[11px] font-bold cursor-pointer"
                      >
                        <XCircle className="h-3.5 w-3.5" />
                        Từ chối
                      </button>
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void handleRegistrationAction(reg.id, 'approve')}
                        className="inline-flex items-center gap-1 px-2.5 py-1 bg-emerald-700 text-white rounded text-[11px] font-bold cursor-pointer"
                      >
                        <CheckCircle2 className="h-3.5 w-3.5" />
                        Phê duyệt
                      </button>
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        )}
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
        </>
      )}

      {/* Modal Preview Gợi Ý Lịch Tuần trước khi áp dụng */}
      {aiPreview && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-2xl p-6 space-y-4 max-h-[85vh] overflow-y-auto">
            <div className="flex items-center justify-between gap-3 border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">Xem Trước Gợi Ý Phân Ca Tuần ({aiPreview.weekStart})</h3>
              <button
                type="button"
                onClick={() => setAiPreview(null)}
                aria-label="Đóng"
                className="p-1 rounded-lg text-ops-muted hover:bg-ops-bg hover:text-ops-ink shrink-0 cursor-pointer"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <div className="p-3 bg-indigo-50 border border-indigo-200 rounded-lg text-xs text-indigo-900 flex items-center justify-between gap-3">
              <span>Số ca dự kiến bổ sung:</span>
              <strong className="font-mono whitespace-nowrap">
                {aiPreview.suggestions.length} ca · Tiết kiệm dự kiến {formatVND(aiPreview.estimatedLaborSavingsVnd)}
              </strong>
            </div>
            <div className="max-h-64 overflow-y-auto border border-ops-border rounded-lg divide-y divide-ops-border text-xs">
              {aiPreview.suggestions.length === 0 ? (
                <div className="p-4 text-center text-ops-muted">
                  Không có ca nháp nào cần bổ sung cho tuần này.
                </div>
              ) : (
                aiPreview.suggestions.map((sg, idx) => (
                  <div key={`${sg.userId}-${sg.shiftDate}-${idx}`} className="px-3 py-2 flex items-center justify-between gap-2">
                    <div>
                      <span className="font-semibold text-ops-ink">{sg.fullName}</span>
                      <span className="text-ops-muted ml-1.5">({ROLE_LABELS_VI[sg.roleCode] ?? sg.roleCode})</span>
                    </div>
                    <div className="font-mono text-ops-ink whitespace-nowrap">
                      {sg.shiftDate} · <strong className="text-indigo-700">{formatShiftTypeVi(sg.shiftType)}</strong>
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

      {/* Modal Chọn Nhiều Ca Trong Ngày (Multi-Shift) */}
      {editingDay && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-5 space-y-4">
            <div className="flex items-center justify-between gap-3 border-b border-ops-border pb-3">
              <div>
                <h3 className="font-bold text-ops-ink text-sm">
                  Phân ca ngày {editingDay.shiftDate}
                </h3>
                <p className="text-xs text-ops-muted mt-0.5">{editingDay.fullName}</p>
              </div>
              <button
                type="button"
                onClick={() => setEditingDay(null)}
                aria-label="Đóng"
                className="p-1 rounded-lg text-ops-muted hover:bg-ops-bg hover:text-ops-ink cursor-pointer"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div className="space-y-2">
              {SHIFT_OPTIONS.filter((o) => o.code !== 'OFF').map((opt) => {
                const isSelected = editingDay.selectedTypes.includes(opt.code);
                const conflictCode = !isSelected
                  ? editingDay.selectedTypes.find((t) => doShiftCodesOverlap(t, opt.code))
                  : undefined;
                return (
                  <label
                    key={opt.code}
                    className={`flex items-center justify-between gap-3 p-3 rounded-lg border text-xs transition-colors ${
                      conflictCode
                        ? 'bg-stone-50 border-stone-200 opacity-50 cursor-not-allowed'
                        : isSelected
                        ? `${opt.style} font-bold cursor-pointer`
                        : 'bg-white border-ops-border hover:bg-ops-bg cursor-pointer'
                    }`}
                  >
                    <div className="flex items-center gap-2.5">
                      <input
                        type="checkbox"
                        checked={isSelected}
                        disabled={Boolean(conflictCode)}
                        onChange={() => handleToggleDayShiftType(opt.code)}
                        className="h-4 w-4 rounded accent-ops-brand"
                      />
                      <span>{opt.label}</span>
                    </div>
                    {conflictCode && (
                      <span className="text-[11px] text-rose-600 font-medium">
                        Trùng giờ với {formatShiftTypeVi(conflictCode)}
                      </span>
                    )}
                  </label>
                );
              })}
            </div>

            <div className="flex items-center justify-between gap-2 pt-2 border-t border-ops-border">
              <button
                type="button"
                onClick={() =>
                  setEditingDay((prev) => (prev ? { ...prev, selectedTypes: [] } : null))
                }
                className="px-3 py-2 text-xs font-semibold text-ops-muted hover:text-ops-ink cursor-pointer"
              >
                Đặt Nghỉ cả ngày
              </button>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => setEditingDay(null)}
                  className="px-3.5 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => void handleSaveDayShifts()}
                  className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer disabled:opacity-50"
                >
                  {busy ? 'Đang lưu...' : 'Lưu lịch ca'}
                </button>
              </div>
            </div>
          </div>
        </div>
      )}

      {openShiftModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/40 backdrop-blur-xs flex items-center justify-center p-4">
          <form
            onSubmit={(e) => void handleCreateOpenShift(e)}
            className="bg-white rounded-2xl border border-ops-border max-w-md w-full p-6 space-y-4 shadow-xl"
          >
            <div className="flex items-start justify-between gap-2">
              <div>
                <h2 className="text-base font-bold text-ops-ink">Mở Ca Trống Cho Nhân Viên Đăng Ký</h2>
                <p className="text-xs text-ops-muted mt-0.5">
                  Ca mở sẽ hiển thị ngay tại mục Đăng ký ca của nhân viên theo vai trò.
                </p>
              </div>
              <button
                type="button"
                onClick={() => setOpenShiftModalOpen(false)}
                className="p-1.5 rounded-lg hover:bg-ops-bg cursor-pointer"
              >
                <X className="h-4 w-4 text-ops-muted" />
              </button>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label className="block text-xs font-semibold text-ops-muted mb-1">Ngày làm việc</label>
                <input
                  type="date"
                  required
                  min={getTodayLocalIso()}
                  value={openShiftForm.dateKey}
                  onChange={(e) => setOpenShiftForm((p) => ({ ...p, dateKey: e.target.value }))}
                  className="w-full px-3 py-2 border border-ops-border rounded-lg text-xs text-ops-ink bg-white"
                />
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-muted mb-1">Khung ca</label>
                <select
                  value={openShiftForm.shiftType}
                  onChange={(e) => setOpenShiftForm((p) => ({ ...p, shiftType: e.target.value }))}
                  className="w-full px-3 py-2 border border-ops-border rounded-lg text-xs text-ops-ink bg-white"
                >
                  {SHIFT_OPTIONS.filter((o) => o.code !== 'OFF').map((o) => (
                    <option key={o.code} value={o.code}>
                      {o.label}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-muted mb-1">Vai trò cần tuyển</label>
                <select
                  value={openShiftForm.role}
                  onChange={(e) => setOpenShiftForm((p) => ({ ...p, role: e.target.value }))}
                  className="w-full px-3 py-2 border border-ops-border rounded-lg text-xs text-ops-ink bg-white"
                >
                  <option value="WAITER">Phục vụ</option>
                  <option value="CASHIER">Thu ngân</option>
                  <option value="CHEF">Đầu bếp</option>
                  <option value="STAFF">Nhân viên chung</option>
                </select>
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-muted mb-1">Số lượng cần</label>
                <input
                  type="number"
                  required
                  min={1}
                  max={50}
                  value={openShiftForm.slotsTotal}
                  onChange={(e) =>
                    setOpenShiftForm((p) => ({ ...p, slotsTotal: Math.max(1, Number(e.target.value) || 1) }))
                  }
                  className="w-full px-3 py-2 border border-ops-border rounded-lg text-xs text-ops-ink bg-white"
                />
              </div>
            </div>

            <div>
              <label className="block text-xs font-semibold text-ops-muted mb-1">Khu vực làm việc</label>
              <input
                type="text"
                value={openShiftForm.zone}
                onChange={(e) => setOpenShiftForm((p) => ({ ...p, zone: e.target.value }))}
                placeholder="Ví dụ: Sảnh chính, Quầy thu ngân, Bếp nóng"
                className="w-full px-3 py-2 border border-ops-border rounded-lg text-xs text-ops-ink bg-white"
              />
            </div>

            <div>
              <label className="block text-xs font-semibold text-ops-muted mb-1">Ghi chú (không bắt buộc)</label>
              <textarea
                rows={2}
                value={openShiftForm.note}
                onChange={(e) => setOpenShiftForm((p) => ({ ...p, note: e.target.value }))}
                placeholder="Ví dụ: Tăng cường cuối tuần, ưu tiên nhân sự đã quen POS"
                className="w-full px-3 py-2 border border-ops-border rounded-lg text-xs text-ops-ink bg-white"
              />
            </div>

            <div className="flex items-center justify-end gap-2 pt-2 border-t border-ops-border">
              <button
                type="button"
                onClick={() => setOpenShiftModalOpen(false)}
                className="px-3.5 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
              >
                Hủy
              </button>
              <button
                type="submit"
                disabled={busy}
                className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer disabled:opacity-50"
              >
                {busy ? 'Đang tạo...' : 'Tạo ca trống'}
              </button>
            </div>
          </form>
        </div>
      )}

      {quickLogModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/40 backdrop-blur-xs flex items-center justify-center p-4">
          <form
            onSubmit={(e) => void handleSubmitQuickLog(e)}
            className="bg-white rounded-2xl border border-ops-border max-w-md w-full p-6 space-y-4 shadow-xl"
          >
            <div className="flex items-start justify-between gap-2">
              <div>
                <h2 className="text-base font-bold text-ops-ink">Ghi Nhận Nhanh Lỗi / Thưởng Trong Ca</h2>
                <p className="text-xs text-ops-muted mt-0.5">
                  Tự động cộng dồn vào cột Khấu trừ / Thưởng trên Bảng Lương tháng tương ứng.
                </p>
              </div>
              <button
                type="button"
                onClick={() => setQuickLogModalOpen(false)}
                className="p-1.5 rounded-lg hover:bg-ops-bg cursor-pointer"
              >
                <X className="h-4 w-4 text-ops-muted" />
              </button>
            </div>

            <div className="flex flex-wrap gap-1.5">
              {[
                { label: 'Đi trễ (-50k)', category: 'LATE_PENALTY' as const, amount: '50000', reason: 'Đi trễ ca làm việc' },
                { label: 'Vi phạm (-100k)', category: 'VIOLATION' as const, amount: '100000', reason: 'Vi phạm nội quy trong ca' },
                { label: 'Thưởng nóng (+100k)', category: 'BONUS' as const, amount: '100000', reason: 'Thưởng nóng phục vụ tốt' },
                { label: 'Tạm ứng (-500k)', category: 'ADVANCE' as const, amount: '500000', reason: 'Tạm ứng lương' },
              ].map((p) => (
                <button
                  key={p.label}
                  type="button"
                  onClick={() =>
                    setQuickLogForm((prev) => ({
                      ...prev,
                      category: p.category,
                      amountVnd: p.amount,
                      reason: p.reason,
                    }))
                  }
                  className="px-2.5 py-1 rounded-full bg-ops-bg hover:bg-stone-200/80 border border-ops-border text-[11px] font-semibold text-ops-ink cursor-pointer"
                >
                  {p.label}
                </button>
              ))}
            </div>

            <div>
              <label className="block text-xs font-semibold text-ops-muted mb-1">Nhân sự</label>
              <select
                required
                value={quickLogForm.staffId}
                onChange={(e) => setQuickLogForm((p) => ({ ...p, staffId: e.target.value }))}
                className="w-full px-3 py-2 border border-ops-border rounded-lg text-xs text-ops-ink bg-white"
              >
                <option value="">— Chọn nhân sự —</option>
                {(roster?.staffRows ?? []).map((s) => (
                  <option key={s.userId} value={s.userId}>
                    {s.fullName} ({s.roleDisplayName})
                  </option>
                ))}
              </select>
            </div>

            <div className="grid grid-cols-2 gap-3">
              <div>
                <label className="block text-xs font-semibold text-ops-muted mb-1">Ngày phát sinh</label>
                <input
                  type="date"
                  required
                  value={quickLogForm.workDate}
                  onChange={(e) => setQuickLogForm((p) => ({ ...p, workDate: e.target.value }))}
                  className="w-full px-3 py-2 border border-ops-border rounded-lg text-xs text-ops-ink bg-white"
                />
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-muted mb-1">Phân loại</label>
                <select
                  value={quickLogForm.category}
                  onChange={(e) =>
                    setQuickLogForm((p) => ({
                      ...p,
                      category: e.target.value as PayrollAdjustmentCategory,
                    }))
                  }
                  className="w-full px-3 py-2 border border-ops-border rounded-lg text-xs text-ops-ink bg-white"
                >
                  <option value="LATE_PENALTY">Phạt đi trễ</option>
                  <option value="VIOLATION">Phạt vi phạm</option>
                  <option value="BONUS">Thưởng nóng</option>
                  <option value="ADVANCE">Tạm ứng</option>
                </select>
              </div>
            </div>

            <div>
              <label className="block text-xs font-semibold text-ops-muted mb-1">Số tiền (VND)</label>
              <input
                type="number"
                required
                min={1000}
                step={1000}
                value={quickLogForm.amountVnd}
                onChange={(e) => setQuickLogForm((p) => ({ ...p, amountVnd: e.target.value }))}
                className="w-full px-3 py-2 border border-ops-border rounded-lg font-mono text-xs text-ops-ink bg-white text-right"
              />
            </div>

            <div>
              <label className="block text-xs font-semibold text-ops-muted mb-1">Lý do chi tiết</label>
              <textarea
                required
                rows={2}
                value={quickLogForm.reason}
                onChange={(e) => setQuickLogForm((p) => ({ ...p, reason: e.target.value }))}
                placeholder="VD: Đi trễ 20 phút ca sáng"
                className="w-full px-3 py-2 border border-ops-border rounded-lg text-xs text-ops-ink bg-white"
              />
            </div>

            <div className="flex items-center justify-end gap-2 pt-2 border-t border-ops-border">
              <button
                type="button"
                onClick={() => setQuickLogModalOpen(false)}
                className="px-3.5 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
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
      )}

      <AdminToast message={toastMsg} />
    </div>
  );
}
