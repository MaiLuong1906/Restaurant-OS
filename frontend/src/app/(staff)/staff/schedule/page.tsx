'use client';

import * as React from 'react';
import { staffScheduleService } from '@/services/staffScheduleService';
import { WeekSchedule, ScheduleSummary, OpenShift } from '@/types';
import { addDays, getStartOfWeekMonday } from '@/lib/dateKey';
import { generateIdempotencyKey } from '@/lib/utils';
import { WeekScheduleView } from '@/components/staff/schedule/WeekScheduleView';

function getTodayLocalIso(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  const d = String(now.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export default function SchedulePage() {
  // Week navigation
  const [currentWeekStart, setCurrentWeekStart] = React.useState<string>(() =>
    getStartOfWeekMonday(new Date())
  );
  const [selectedDateKey, setSelectedDateKey] = React.useState<string>('');
  const [schedule, setSchedule] = React.useState<WeekSchedule | null>(null);
  const [summary, setSummary] = React.useState<ScheduleSummary | null>(null);
  const [, setLoading] = React.useState<boolean>(true);

  // Inline shift registration states (gộp trực tiếp vào màn hình Lịch ca)
  const [dayOpenShifts, setDayOpenShifts] = React.useState<OpenShift[]>([]);
  const [selectedOpenShiftId, setSelectedOpenShiftId] = React.useState<string>('');
  const [note, setNote] = React.useState<string>('');
  const [idempotencyKey, setIdempotencyKey] = React.useState<string>(() =>
    generateIdempotencyKey()
  );
  const [submitting, setSubmitting] = React.useState<boolean>(false);
  const [regError, setRegError] = React.useState<string | null>(null);
  const [toast, setToast] = React.useState<{
    type: 'success' | 'error';
    message: string;
  } | null>(null);

  React.useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => setToast(null), 3500);
    return () => clearTimeout(timer);
  }, [toast]);

  const loadData = React.useCallback(async (weekStart: string) => {
    try {
      setLoading(true);
      const sched = await staffScheduleService.getWeekSchedule(weekStart);
      const sum = sched.summary ?? (await staffScheduleService.getScheduleSummary(weekStart));
      setSchedule(sched);
      setSummary(sum);

      setSelectedDateKey((prev) => {
        const exists = sched.days.some((d) => d.dateKey === prev);
        return exists ? prev : sched.days[0].dateKey;
      });
    } catch (err) {
      setToast({
        type: 'error',
        message: (err as Error).message || 'Không thể tải lịch ca làm việc',
      });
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

  // Tải danh sách ca trống cho ngày đang chọn
  const loadDayOpenShifts = React.useCallback(async (dateKey: string) => {
    if (!dateKey) return;
    try {
      const openList = await staffScheduleService.listOpenShifts(dateKey);
      setDayOpenShifts(openList);
    } catch {
      setDayOpenShifts([]);
    }
  }, []);

  React.useEffect(() => {
    if (!selectedDateKey) return;
    loadDayOpenShifts(selectedDateKey);
  }, [selectedDateKey, loadDayOpenShifts]);

  const handlePrevWeek = () => {
    setSelectedOpenShiftId('');
    setRegError(null);
    setCurrentWeekStart((prev) => addDays(prev, -7));
  };

  const handleNextWeek = () => {
    setSelectedOpenShiftId('');
    setRegError(null);
    setCurrentWeekStart((prev) => addDays(prev, 7));
  };

  const handleSelectDate = (dateKey: string) => {
    if (dateKey !== selectedDateKey) {
      setSelectedDateKey(dateKey);
      setSelectedOpenShiftId('');
      setNote('');
      setRegError(null);
      setIdempotencyKey(generateIdempotencyKey());
    }
  };

  // Sinh mới idempotencyKey 1 lần khi chọn ca khác, giữ nguyên key khi retry cùng ca
  const handleSelectOpenShift = (shiftId: string) => {
    setRegError(null);
    setSelectedOpenShiftId((prev) => {
      if (prev !== shiftId) {
        setNote('');
        setIdempotencyKey(generateIdempotencyKey());
      }
      return shiftId;
    });
  };

  const todayIso = getTodayLocalIso();
  const isPastSelectedDate = Boolean(selectedDateKey) && selectedDateKey < todayIso;

  const getOpenShiftDisabledReason = React.useCallback(
    (shift: OpenShift, allOpen: OpenShift[]): string | null => {
      if (isPastSelectedDate) return 'Ngày đã qua';
      if (shift.slotsTaken >= shift.slotsTotal) return 'Đã đủ người';
      const dayData = schedule?.days.find((d) => d.dateKey === selectedDateKey);
      if (!dayData) return null;
      if (dayData.myShifts.some((ws) => ws.status === 'ON_LEAVE')) {
        return 'Ngày đang nghỉ phép';
      }
      const overlap = (a1: string, a2: string, b1: string, b2: string) =>
        a1.slice(0, 5) < b2.slice(0, 5) && a2.slice(0, 5) > b1.slice(0, 5);
      if (
        dayData.myShifts.some(
          (ws) =>
            ws.status !== 'ABSENT' &&
            overlap(shift.startTime, shift.endTime, ws.startTime, ws.endTime)
        )
      ) {
        return 'Trùng giờ với ca bạn đã được xếp';
      }
      const activeRegs = dayData.registrations.filter(
        (r) => r.status === 'PENDING' || r.status === 'APPROVED'
      );
      for (const reg of activeRegs) {
        if (reg.openShiftId === shift.id) return 'Bạn đã đăng ký ca này';
        const matched = allOpen.find((o) => o.id === reg.openShiftId);
        if (
          matched &&
          overlap(shift.startTime, shift.endTime, matched.startTime, matched.endTime)
        ) {
          return 'Trùng giờ với ca bạn đã đăng ký';
        }
      }
      return null;
    },
    [isPastSelectedDate, schedule, selectedDateKey]
  );

  const handleSubmitRegistration = async () => {
    if (!selectedOpenShiftId || !selectedDateKey || submitting || isPastSelectedDate) return;
    setSubmitting(true);
    setRegError(null);
    try {
      await staffScheduleService.registerShift({
        openShiftId: selectedOpenShiftId,
        dateKey: selectedDateKey,
        note: note.trim() || undefined,
        idempotencyKey,
      });
      setSelectedOpenShiftId('');
      setNote('');
      setIdempotencyKey(generateIdempotencyKey());
      setToast({
        type: 'success',
        message: 'Đã gửi đăng ký ca thành công — đang chờ quản lý phê duyệt.',
      });
      await Promise.all([loadData(currentWeekStart), loadDayOpenShifts(selectedDateKey)]);
    } catch (err) {
      setRegError((err as Error).message || 'Không thể đăng ký ca');
    } finally {
      setSubmitting(false);
    }
  };

  const handleCancelRegistration = async (registrationId: string) => {
    try {
      await staffScheduleService.cancelRegistration({ registrationId });
      setToast({
        type: 'success',
        message: 'Đã hủy đăng ký ca. Ca trống đã mở lại cho nhân viên khác.',
      });
      await Promise.all([loadData(currentWeekStart), loadDayOpenShifts(selectedDateKey)]);
    } catch (err) {
      setToast({
        type: 'error',
        message: (err as Error).message || 'Không thể hủy đăng ký ca',
      });
    }
  };

  const selectedDay = schedule?.days.find((d) => d.dateKey === selectedDateKey);

  return (
    <div className="min-h-screen bg-[#F6F4F0] text-[#141210] pb-24">
      <div className="max-w-xl mx-auto px-4 py-4">
        <WeekScheduleView
          schedule={schedule}
          summary={summary}
          selectedDateKey={selectedDateKey}
          selectedDay={selectedDay}
          dayOpenShifts={dayOpenShifts}
          isPastSelectedDate={isPastSelectedDate}
          getOpenShiftDisabledReason={getOpenShiftDisabledReason}
          selectedOpenShiftId={selectedOpenShiftId}
          note={note}
          submitting={submitting}
          regError={regError}
          toast={toast}
          onSelectDate={handleSelectDate}
          onPrevWeek={handlePrevWeek}
          onNextWeek={handleNextWeek}
          onSelectOpenShift={handleSelectOpenShift}
          onChangeNote={setNote}
          onSubmitRegistration={handleSubmitRegistration}
          onCancelRegistration={handleCancelRegistration}
        />
      </div>
    </div>
  );
}
