'use client';

import * as React from 'react';
import { staffScheduleService } from '@/services/staffScheduleService';
import {
  WeekSchedule,
  ScheduleSummary,
  OpenShift,
  Shift,
  SwapPeerCandidate,
  ShiftRegistration,
  ShiftSwapRequest,
} from '@/types';
import { addDays, getStartOfWeekMonday } from '@/lib/dateKey';
import { generateIdempotencyKey } from '@/lib/utils';
import { WeekScheduleView } from '@/components/staff/schedule/WeekScheduleView';
import { ShiftRegistrationView } from '@/components/staff/schedule/ShiftRegistrationView';
import { ShiftSwapView } from '@/components/staff/schedule/ShiftSwapView';

export default function SchedulePage() {
  // Navigation / Views: 'B6' (Lịch ca) | 'B7' (Đăng ký ca) | 'B8' (Đổi ca)
  const [view, setView] = React.useState<'B6' | 'B7' | 'B8'>('B6');

  // Week navigation
  const [currentWeekStart, setCurrentWeekStart] = React.useState<string>(() =>
    getStartOfWeekMonday(new Date())
  );
  const [selectedDateKey, setSelectedDateKey] = React.useState<string>('');
  const [schedule, setSchedule] = React.useState<WeekSchedule | null>(null);
  const [summary, setSummary] = React.useState<ScheduleSummary | null>(null);
  const [, setLoading] = React.useState<boolean>(true);
  const [, setError] = React.useState<string | null>(null);

  // B7 states
  const [b7SelectedDateKey, setB7SelectedDateKey] = React.useState<string>('');
  const [b7OpenShifts, setB7OpenShifts] = React.useState<OpenShift[]>([]);
  const [b7SelectedShiftId, setB7SelectedShiftId] = React.useState<string>('');
  const [b7Note, setB7Note] = React.useState<string>('');
  const [b7IdempotencyKey, setB7IdempotencyKey] = React.useState<string>(() =>
    generateIdempotencyKey()
  );
  const [b7Submitting, setB7Submitting] = React.useState<boolean>(false);
  const [b7SuccessReg, setB7SuccessReg] = React.useState<ShiftRegistration | null>(null);
  const [b7Cancelled, setB7Cancelled] = React.useState<boolean>(false);
  const [b7Error, setB7Error] = React.useState<string | null>(null);

  // B8 states
  const [b8OwnShifts, setB8OwnShifts] = React.useState<Shift[]>([]);
  const [b8SelectedOwnShiftId, setB8SelectedOwnShiftId] = React.useState<string>('');
  const [b8Peers, setB8Peers] = React.useState<SwapPeerCandidate[]>([]);
  const [b8Search, setB8Search] = React.useState<string>('');
  const [b8SelectedPeerId, setB8SelectedPeerId] = React.useState<string>('');
  const [b8Reason, setB8Reason] = React.useState<string>('');
  const [b8IdempotencyKey, setB8IdempotencyKey] = React.useState<string>(() =>
    generateIdempotencyKey()
  );
  const [b8Submitting, setB8Submitting] = React.useState<boolean>(false);
  const [b8SuccessSwap, setB8SuccessSwap] = React.useState<ShiftSwapRequest | null>(null);
  const [b8Error, setB8Error] = React.useState<string | null>(null);

  const loadData = React.useCallback(async (weekStart: string) => {
    try {
      setLoading(true);
      setError(null);
      const sched = await staffScheduleService.getWeekSchedule(weekStart);
      const sum = sched.summary ?? (await staffScheduleService.getScheduleSummary(weekStart));
      setSchedule(sched);
      setSummary(sum);

      setSelectedDateKey((prev) => {
        const exists = sched.days.some((d) => d.dateKey === prev);
        return exists ? prev : sched.days[0].dateKey;
      });
    } catch (err) {
      setError((err as Error).message || 'Không thể tải lịch ca làm việc');
    } finally {
      setLoading(false);
    }
  }, []);

  React.useEffect(() => {
    loadData(currentWeekStart);
  }, [currentWeekStart, loadData]);

  // Tự động đồng bộ lịch ca & kết quả duyệt khi quay lại tab hoặc định kỳ 15s lúc tab đang mở
  React.useEffect(() => {
    const syncIfVisible = () => {
      if (document.visibilityState === 'visible') {
        void loadData(currentWeekStart);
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
  }, [currentWeekStart, loadData]);

  const handlePrevWeek = () => {
    setCurrentWeekStart((prev) => addDays(prev, -7));
  };

  const handleNextWeek = () => {
    setCurrentWeekStart((prev) => addDays(prev, 7));
  };

  // Khi đang ở tab B7 và người dùng đổi tuần, tự đồng bộ ngày chọn & danh sách ca trống của tuần mới
  React.useEffect(() => {
    if (view !== 'B7' || !schedule?.days?.length) return;
    const isInCurrentWeek = schedule.days.some((d) => d.dateKey === b7SelectedDateKey);
    if (isInCurrentWeek) return;
    const todayIso = getTodayLocalIso();
    const firstValid = schedule.days.find((d) => d.dateKey >= todayIso)?.dateKey ?? schedule.days[0].dateKey;
    setB7SelectedDateKey(firstValid);
    setB7Error(null);
    setB7IdempotencyKey(generateIdempotencyKey());
    if (firstValid < todayIso) {
      setB7OpenShifts([]);
      setB7SelectedShiftId('');
      return;
    }
    void staffScheduleService.listOpenShifts(firstValid).then((openList) => {
      setB7OpenShifts(openList);
      const firstAvailable = openList.find((s) => isOpenShiftSelectable(s, firstValid, openList));
      setB7SelectedShiftId(firstAvailable ? firstAvailable.id : '');
    }).catch(() => {
      setB7OpenShifts([]);
      setB7SelectedShiftId('');
    });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [view, schedule, b7SelectedDateKey]);

  // Chọn ca trong B7: sinh mới idempotencyKey khi đổi sang ca khác
  const handleSelectB7Shift = (shiftId: string) => {
    setB7SelectedShiftId((prev) => {
      if (prev !== shiftId) {
        setB7IdempotencyKey(generateIdempotencyKey());
      }
      return shiftId;
    });
  };

  const getTodayLocalIso = () => {
    const now = new Date();
    const y = now.getFullYear();
    const m = String(now.getMonth() + 1).padStart(2, '0');
    const d = String(now.getDate()).padStart(2, '0');
    return `${y}-${m}-${d}`;
  };

  const isOpenShiftSelectable = (shift: OpenShift, dateKey: string, allOpen: OpenShift[]): boolean => {
    if (shift.slotsTaken >= shift.slotsTotal) return false;
    const dayData = schedule?.days.find((d) => d.dateKey === dateKey);
    if (!dayData) return true;
    if (dayData.myShifts.some((ws) => ws.status === 'ON_LEAVE')) {
      return false;
    }
    const overlap = (a1: string, a2: string, b1: string, b2: string) =>
      a1.slice(0, 5) < b2.slice(0, 5) && a2.slice(0, 5) > b1.slice(0, 5);
    if (
      dayData.myShifts.some(
        (ws) => ws.status !== 'ABSENT' && overlap(shift.startTime, shift.endTime, ws.startTime, ws.endTime)
      )
    ) {
      return false;
    }
    const activeRegs = dayData.registrations.filter(
      (r) => r.status === 'PENDING' || r.status === 'APPROVED'
    );
    for (const reg of activeRegs) {
      if (reg.openShiftId === shift.id) return false;
      const matched = allOpen.find((o) => o.id === reg.openShiftId);
      if (matched && overlap(shift.startTime, shift.endTime, matched.startTime, matched.endTime)) {
        return false;
      }
    }
    return true;
  };

  // Mở màn hình B7 (Đăng ký ca): sinh key 1 lần cho phiên thao tác
  const handleOpenB7 = async (initialDateKey?: string, presetShiftId?: string) => {
    const todayIso = getTodayLocalIso();
    const rawTarget = initialDateKey || selectedDateKey || currentWeekStart;
    const firstValidInWeek = schedule?.days.find((d) => d.dateKey >= todayIso)?.dateKey;
    const targetDate = rawTarget < todayIso ? (firstValidInWeek || todayIso) : rawTarget;
    setB7SelectedDateKey(targetDate);
    setB7Note('');
    setB7SuccessReg(null);
    setB7Cancelled(false);
    setB7Error(null);
    setB7IdempotencyKey(generateIdempotencyKey());
    setView('B7');

    try {
      const openList = await staffScheduleService.listOpenShifts(targetDate);
      setB7OpenShifts(openList);
      if (
        presetShiftId &&
        openList.some((s) => s.id === presetShiftId && isOpenShiftSelectable(s, targetDate, openList))
      ) {
        setB7SelectedShiftId(presetShiftId);
      } else {
        const firstAvailable = openList.find((s) => isOpenShiftSelectable(s, targetDate, openList));
        setB7SelectedShiftId(firstAvailable ? firstAvailable.id : '');
      }
    } catch {
      setB7OpenShifts([]);
    }
  };

  // Đổi ngày trong form B7: sinh mới idempotencyKey cho lựa chọn ngày/ca mới
  const handleB7ChangeDate = async (newDateKey: string) => {
    const todayIso = getTodayLocalIso();
    if (newDateKey < todayIso) return;
    setB7SelectedDateKey(newDateKey);
    setB7Error(null);
    setB7IdempotencyKey(generateIdempotencyKey());
    try {
      const openList = await staffScheduleService.listOpenShifts(newDateKey);
      setB7OpenShifts(openList);
      const firstAvailable = openList.find((s) => isOpenShiftSelectable(s, newDateKey, openList));
      setB7SelectedShiftId(firstAvailable ? firstAvailable.id : '');
    } catch {
      setB7OpenShifts([]);
    }
  };

  // Gửi đăng ký ca B7: dùng lại b7IdempotencyKey cho mọi lần thử lại của cùng 1 thao tác
  const handleSubmitB7 = async () => {
    if (!b7SelectedShiftId || b7Submitting) return;
    setB7Submitting(true);
    setB7Error(null);
    try {
      const reg = await staffScheduleService.registerShift({
        openShiftId: b7SelectedShiftId,
        dateKey: b7SelectedDateKey,
        note: b7Note.trim() || undefined,
        idempotencyKey: b7IdempotencyKey,
      });
      setB7SuccessReg(reg);
      loadData(currentWeekStart);
    } catch (err) {
      setB7Error((err as Error).message || 'Không thể đăng ký ca');
    } finally {
      setB7Submitting(false);
    }
  };

  // Hủy đăng ký ca B7
  const handleCancelRegistration = async (registrationId: string) => {
    try {
      await staffScheduleService.cancelRegistration({ registrationId });
      setB7Cancelled(true);
      loadData(currentWeekStart);
    } catch (err) {
      setB7Error((err as Error).message || 'Không thể hủy đăng ký ca');
    }
  };

  // Chọn ca của tôi hoặc người nhận trong B8: sinh mới idempotencyKey khi đổi đối tượng
  const handleSelectB8OwnShift = (shiftId: string) => {
    setB8SelectedOwnShiftId((prev) => {
      if (prev !== shiftId) {
        setB8IdempotencyKey(generateIdempotencyKey());
      }
      return shiftId;
    });
  };

  const handleSelectB8Peer = (peerId: string) => {
    setB8SelectedPeerId((prev) => {
      if (prev !== peerId) {
        setB8IdempotencyKey(generateIdempotencyKey());
      }
      return peerId;
    });
  };

  // Mở màn hình B8 (Đổi ca): sinh key 1 lần cho phiên thao tác
  const handleOpenB8 = async (presetShiftId?: string) => {
    setView('B8');
    setB8Error(null);
    setB8SuccessSwap(null);
    setB8Reason('');
    setB8Search('');
    setB8IdempotencyKey(generateIdempotencyKey());

    try {
      const [allShifts, peers] = await Promise.all([
        staffScheduleService.getMySchedule(),
        staffScheduleService.listSwapPeers(),
      ]);
      setB8OwnShifts(allShifts);
      setB8Peers(peers);
      setB8SelectedOwnShiftId(presetShiftId || (allShifts.length > 0 ? allShifts[0].id : ''));
      setB8SelectedPeerId('');
    } catch {
      setB8OwnShifts([]);
      setB8Peers([]);
    }
  };

  // Gửi đổi ca B8: dùng lại b8IdempotencyKey cho mọi lần thử lại của cùng 1 thao tác
  const handleSubmitB8 = async () => {
    if (!b8SelectedOwnShiftId || !b8SelectedPeerId || b8Submitting) return;
    setB8Submitting(true);
    setB8Error(null);

    const selectedPeer = b8Peers.find(
      (p) => (p.shiftId || p.staffId) === b8SelectedPeerId || p.staffId === b8SelectedPeerId
    );

    try {
      const swap = await staffScheduleService.createShiftSwap({
        requesterShiftId: b8SelectedOwnShiftId,
        peerId: selectedPeer?.staffId || b8SelectedPeerId,
        peerShiftId: selectedPeer?.shiftId,
        reason: b8Reason.trim() || undefined,
        idempotencyKey: b8IdempotencyKey,
      });
      setB8SuccessSwap(swap);
      loadData(currentWeekStart);
    } catch (err) {
      setB8Error((err as Error).message || 'Không thể tạo yêu cầu đổi ca');
    } finally {
      setB8Submitting(false);
    }
  };

  const selectedDay = schedule?.days.find((d) => d.dateKey === selectedDateKey);

  return (
    <div className="min-h-screen bg-[#F6F4F0] text-[#141210] pb-24">
      <div className="max-w-xl mx-auto px-4 py-4 space-y-4">
        <h1 className="sr-only">{view === 'B6' ? 'Lịch ca' : view === 'B7' ? 'Đăng ký ca' : 'Đổi ca'}</h1>
        {/* Thanh chuyển nhanh 3 phân hệ B6 / B7 / B8 */}
        <div
          role="tablist"
          aria-label="Phân hệ lịch ca"
          className="grid grid-cols-3 gap-1.5 bg-white border border-[#E9E4DC] rounded-xl p-1 shadow-xs"
        >
          <button
            type="button"
            role="tab"
            aria-selected={view === 'B6'}
            onClick={() => setView('B6')}
            className={`min-h-[44px] px-3 py-2 text-xs font-semibold rounded-lg transition-colors ${
              view === 'B6'
                ? 'bg-[#8C1D2C] text-white shadow-xs'
                : 'text-[#2B2118] hover:bg-[#F6F4F0]'
            }`}
          >
            Lịch ca
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={view === 'B7'}
            onClick={() => handleOpenB7()}
            className={`min-h-[44px] px-3 py-2 text-xs font-semibold rounded-lg transition-colors ${
              view === 'B7'
                ? 'bg-[#8C1D2C] text-white shadow-xs'
                : 'text-[#2B2118] hover:bg-[#F6F4F0]'
            }`}
          >
            Đăng ký ca
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={view === 'B8'}
            onClick={() => handleOpenB8()}
            className={`min-h-[44px] px-3 py-2 text-xs font-semibold rounded-lg transition-colors ${
              view === 'B8'
                ? 'bg-[#8C1D2C] text-white shadow-xs'
                : 'text-[#2B2118] hover:bg-[#F6F4F0]'
            }`}
          >
            Đổi ca
          </button>
        </div>

        {/* ===================== B6: LỊCH CA ===================== */}
        {view === 'B6' && (
          <WeekScheduleView
            schedule={schedule}
            summary={summary}
            selectedDateKey={selectedDateKey}
            selectedDay={selectedDay}
            onSelectDate={setSelectedDateKey}
            onPrevWeek={handlePrevWeek}
            onNextWeek={handleNextWeek}
            onOpenRegister={handleOpenB7}
            onOpenSwap={handleOpenB8}
            onCancelRegistration={handleCancelRegistration}
          />
        )}

        {/* ===================== B7: ĐĂNG KÝ CA ===================== */}
        {view === 'B7' && (
          <ShiftRegistrationView
            weekLabel={schedule?.weekLabel}
            summary={summary}
            days={schedule?.days || []}
            selectedDateKey={b7SelectedDateKey}
            openShifts={b7OpenShifts}
            selectedShiftId={b7SelectedShiftId}
            note={b7Note}
            submitting={b7Submitting}
            successReg={b7SuccessReg}
            cancelled={b7Cancelled}
            error={b7Error}
            onPrevWeek={handlePrevWeek}
            onNextWeek={handleNextWeek}
            onBackToSchedule={() => setView('B6')}
            onChangeDate={handleB7ChangeDate}
            onSelectShift={handleSelectB7Shift}
            onChangeNote={setB7Note}
            onSubmit={handleSubmitB7}
            onCancelRegistration={handleCancelRegistration}
            onResetForm={() => handleOpenB7()}
          />
        )}

        {/* ===================== B8: ĐỔI CA ===================== */}
        {view === 'B8' && (
          <ShiftSwapView
            ownShifts={b8OwnShifts}
            selectedOwnShiftId={b8SelectedOwnShiftId}
            peers={b8Peers}
            search={b8Search}
            selectedPeerId={b8SelectedPeerId}
            reason={b8Reason}
            submitting={b8Submitting}
            successSwap={b8SuccessSwap}
            error={b8Error}
            onBackToSchedule={() => setView('B6')}
            onSelectOwnShift={handleSelectB8OwnShift}
            onChangeSearch={setB8Search}
            onSelectPeer={handleSelectB8Peer}
            onChangeReason={setB8Reason}
            onSubmit={handleSubmitB8}
            onResetForm={() => handleOpenB8()}
          />
        )}
      </div>
    </div>
  );
}
