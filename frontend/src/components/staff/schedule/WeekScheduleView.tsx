'use client';

import * as React from 'react';
import {
  WeekSchedule,
  ScheduleSummary,
  DaySchedule,
  OpenShift,
} from '@/types';
import { ChevronLeft, ChevronRight, AlertCircle, CheckCircle2 } from 'lucide-react';

export interface WeekScheduleViewProps {
  schedule: WeekSchedule | null;
  summary: ScheduleSummary | null;
  selectedDateKey: string;
  selectedDay?: DaySchedule;
  dayOpenShifts: OpenShift[];
  isPastSelectedDate: boolean;
  getOpenShiftDisabledReason: (shift: OpenShift, allOpen: OpenShift[]) => string | null;
  selectedOpenShiftId: string;
  note: string;
  submitting: boolean;
  regError: string | null;
  toast: { type: 'success' | 'error'; message: string } | null;
  onSelectDate: (dateKey: string) => void;
  onPrevWeek: () => void;
  onNextWeek: () => void;
  onSelectOpenShift: (shiftId: string) => void;
  onChangeNote: (note: string) => void;
  onSubmitRegistration: () => void;
  onCancelRegistration: (registrationId: string) => void;
}

export function WeekScheduleView({
  schedule,
  summary,
  selectedDateKey,
  selectedDay,
  dayOpenShifts,
  isPastSelectedDate,
  getOpenShiftDisabledReason,
  selectedOpenShiftId,
  note,
  submitting,
  regError,
  toast,
  onSelectDate,
  onPrevWeek,
  onNextWeek,
  onSelectOpenShift,
  onChangeNote,
  onSubmitRegistration,
  onCancelRegistration,
}: WeekScheduleViewProps) {
  const openShiftsToShow =
    dayOpenShifts.length > 0 ? dayOpenShifts : selectedDay?.openShifts || [];
  const visibleRegistrations =
    selectedDay?.registrations.filter((r) => r.status !== 'CANCELLED') || [];

  return (
    <div className="space-y-4">
      {/* Header gộp Lịch ca & Đăng ký ca */}
      <div>
        <h1 className="text-xl font-bold text-[#2B2118]">Lịch ca &amp; Đăng ký ca</h1>
        <p className="text-xs text-[#7A6A58] mt-0.5">
          Xem lịch làm việc của bạn và đăng ký trực tiếp các ca trống theo ngày
        </p>
      </div>

      {/* Toast thông báo kết quả đăng ký / hủy ca */}
      {toast && (
        <div
          role="status"
          className={`p-3 rounded-lg border text-xs font-medium flex items-center gap-2 shadow-xs ${
            toast.type === 'success'
              ? 'bg-emerald-50 border-emerald-200 text-emerald-900'
              : 'bg-red-50 border-red-200 text-[#D14B3A]'
          }`}
        >
          {toast.type === 'success' ? (
            <CheckCircle2 className="w-4 h-4 text-emerald-700 shrink-0" />
          ) : (
            <AlertCircle className="w-4 h-4 text-[#D14B3A] shrink-0" />
          )}
          <span>{toast.message}</span>
        </div>
      )}

      {/* Card tóm tắt tuần */}
      <div className="bg-white rounded-lg border border-[#E9E4DC] p-4 shadow-xs space-y-2 text-sm">
        <div className="flex justify-between items-center py-1">
          <span className="text-[#7A6A58]">Ca của bạn tuần này</span>
          <span className="font-semibold text-[#141210]">
            {summary ? `${summary.shiftsThisWeek} ca · ${summary.hoursThisWeek} giờ` : '—'}
          </span>
        </div>
        <div className="flex justify-between items-center py-1 border-t border-[#F6F4F0]">
          <span className="text-[#7A6A58]">Ca trống có thể đăng ký</span>
          <span className="font-semibold text-[#141210]">
            {summary ? `${summary.openShiftsThisWeek} ca` : '—'}
          </span>
        </div>
        {summary && summary.pendingRegistrations > 0 && (
          <div className="flex justify-between items-center py-1 border-t border-[#F6F4F0] text-[#8C1D2C]">
            <span>Đăng ký chờ duyệt</span>
            <span className="font-semibold">{summary.pendingRegistrations} ca</span>
          </div>
        )}
      </div>

      {/* Điều hướng tuần */}
      <div className="flex items-center justify-between bg-white border border-[#E9E4DC] rounded-lg p-2">
        <button
          type="button"
          onClick={onPrevWeek}
          aria-label="Tuần trước"
          className="p-2 min-h-[48px] min-w-[48px] flex items-center justify-center rounded-md hover:bg-[#F6F4F0] text-[#2B2118]"
        >
          <ChevronLeft className="w-5 h-5" />
        </button>
        <span className="text-sm font-bold text-[#2B2118]">
          {schedule?.weekLabel || 'Đang tải...'}
        </span>
        <button
          type="button"
          onClick={onNextWeek}
          aria-label="Tuần sau"
          className="p-2 min-h-[48px] min-w-[48px] flex items-center justify-center rounded-md hover:bg-[#F6F4F0] text-[#2B2118]"
        >
          <ChevronRight className="w-5 h-5" />
        </button>
      </div>

      {/* Thanh chọn 7 ngày (Day strip) */}
      <div className="space-y-1">
        <div className="grid grid-cols-7 gap-1">
          {schedule?.days.map((day) => {
            const isSelected = day.dateKey === selectedDateKey;
            const hasOwn = day.myShifts.length > 0;
            const hasPending = day.registrations.some((r) => r.status === 'PENDING');
            const hasOpen = day.openShifts.some((o) => o.slotsTaken < o.slotsTotal);

            return (
              <button
                key={day.dateKey}
                type="button"
                onClick={() => onSelectDate(day.dateKey)}
                className={`flex flex-col items-center justify-center p-2 rounded-lg min-h-[58px] transition-all border ${
                  isSelected
                    ? 'bg-[#8C1D2C] text-white border-[#8C1D2C] shadow-xs'
                    : 'bg-white text-[#2B2118] border-[#E9E4DC] hover:border-[#8C1D2C]/40'
                }`}
              >
                <span className="text-xs font-medium opacity-80">{day.weekdayLabel}</span>
                <span className="text-sm font-bold mt-0.5">{day.dayNumber}</span>
                <div className="flex items-center gap-1 mt-1 h-2">
                  {hasOwn && (
                    <span
                      className={`w-1.5 h-1.5 rounded-full ${
                        isSelected ? 'bg-white' : 'bg-[#2B2118]'
                      }`}
                      title="Ca của bạn"
                    />
                  )}
                  {hasPending && (
                    <span
                      className={`w-1.5 h-1.5 rounded-full ${
                        isSelected ? 'bg-amber-300' : 'bg-amber-500'
                      }`}
                      title="Chờ duyệt"
                    />
                  )}
                  {hasOpen && (
                    <span
                      className={`w-1.5 h-1.5 rounded-full border ${
                        isSelected ? 'border-white' : 'border-[#7A6A58]'
                      }`}
                      title="Ca trống"
                    />
                  )}
                </div>
              </button>
            );
          })}
        </div>
        <p className="text-[11px] text-[#7A6A58] text-center pt-1">
          ● Ca của bạn &nbsp; ◐ Chờ duyệt &nbsp; ○ Ca trống
        </p>
      </div>

      {/* Chi tiết ngày đang chọn (Lịch ca + Đăng ký ca gộp chung) */}
      {selectedDay && (
        <div className="bg-white rounded-lg border border-[#E9E4DC] p-4 shadow-xs space-y-4">
          <div className="border-b border-[#F6F4F0] pb-2">
            <h2 className="text-base font-bold text-[#2B2118]">{selectedDay.fullDateLabel}</h2>
          </div>

          {/* 1. Ca làm việc của bạn trong ngày */}
          <div>
            <h3 className="text-xs font-semibold text-[#7A6A58] uppercase tracking-wider mb-2">
              Ca làm việc của bạn
            </h3>
            {selectedDay.myShifts.length === 0 ? (
              <p className="text-sm text-[#7A6A58] italic py-1">Không có ca làm việc</p>
            ) : (
              <div className="space-y-2">
                {selectedDay.myShifts.map((shift) => (
                  <div
                    key={shift.id}
                    className="flex items-center justify-between p-3 rounded-lg bg-[#F6F4F0] border border-[#E9E4DC]"
                  >
                    <div>
                      <div className="font-semibold text-sm text-[#2B2118]">
                        {shift.startTime} – {shift.endTime}
                      </div>
                      <div className="text-xs text-[#7A6A58] mt-0.5">
                        {shift.zone || 'Khu vực chung'}
                      </div>
                    </div>
                    <span className="px-2.5 py-1 text-[11px] font-semibold bg-white border border-[#E9E4DC] text-[#2B2118] rounded-full">
                      {shift.status === 'ON_LEAVE' ? 'Nghỉ phép' : 'Đã xếp lịch'}
                    </span>
                  </div>
                ))}
              </div>
            )}
          </div>

          {/* 2. Trạng thái đăng ký ca trong ngày */}
          {visibleRegistrations.length > 0 && (
            <div className="pt-2 border-t border-[#F6F4F0]">
              <h3 className="text-xs font-semibold text-[#7A6A58] uppercase tracking-wider mb-2">
                Trạng thái đăng ký ca
              </h3>
              <div className="space-y-2">
                {visibleRegistrations.map((reg) => {
                  const matchedOpen = openShiftsToShow.find((os) => os.id === reg.openShiftId);
                  const shiftLabel = matchedOpen
                    ? `${matchedOpen.title} (${matchedOpen.startTime}–${matchedOpen.endTime})`
                    : 'Ca đăng ký';
                  const isPending = reg.status === 'PENDING';
                  const isApproved = reg.status === 'APPROVED';

                  const boxStyle = isPending
                    ? 'bg-amber-50/60 border-amber-200'
                    : isApproved
                      ? 'bg-emerald-50/60 border-emerald-200'
                      : 'bg-rose-50/60 border-rose-200';
                  const badgeStyle = isPending
                    ? 'bg-amber-100 text-amber-800'
                    : isApproved
                      ? 'bg-emerald-100 text-emerald-800'
                      : 'bg-rose-100 text-rose-800';
                  const badgeText = isPending
                    ? 'Đăng ký ca · Chờ duyệt'
                    : isApproved
                      ? 'Đăng ký ca · Đã phê duyệt'
                      : 'Đăng ký ca · Đã từ chối';

                  return (
                    <div
                      key={reg.id}
                      className={`flex items-center justify-between p-3 rounded-lg border ${boxStyle}`}
                    >
                      <div>
                        <span
                          className={`inline-block px-2 py-0.5 text-[11px] font-semibold rounded mb-1 ${badgeStyle}`}
                        >
                          {badgeText}
                        </span>
                        <div className="text-xs font-semibold text-[#2B2118]">{shiftLabel}</div>
                        {reg.note && (
                          <div className="text-xs text-[#7A6A58] mt-0.5">Ghi chú: {reg.note}</div>
                        )}
                      </div>
                      {isPending && (
                        <button
                          type="button"
                          onClick={() => onCancelRegistration(reg.id)}
                          className="px-3 py-1.5 text-xs font-semibold text-[#D14B3A] hover:bg-red-50 rounded-md min-h-[40px] flex items-center"
                        >
                          Hủy
                        </button>
                      )}
                    </div>
                  );
                })}
              </div>
            </div>
          )}

          {/* 3. Đăng ký ca trống ngay trong lịch */}
          <div className="pt-2 border-t border-[#F6F4F0] space-y-3">
            <div>
              <h3 className="text-xs font-semibold text-[#7A6A58] uppercase tracking-wider">
                Ca trống mở đăng ký
              </h3>
              <p className="text-[11px] text-[#7A6A58] mt-0.5">
                {isPastSelectedDate
                  ? 'Ngày đã qua — chỉ có thể xem lại lịch ca, không thể đăng ký thêm.'
                  : 'Chọn ca muốn đăng ký — sau khi gửi sẽ chuyển sang trạng thái chờ quản lý duyệt.'}
              </p>
            </div>

            {regError && (
              <div className="p-3 bg-red-50 border border-red-200 text-[#D14B3A] text-xs rounded-lg flex items-center gap-2">
                <AlertCircle className="w-4 h-4 shrink-0" />
                <span>{regError}</span>
              </div>
            )}

            {openShiftsToShow.length === 0 ? (
              <p className="text-sm text-[#7A6A58] italic py-1">Không có ca trống trong ngày</p>
            ) : (
              <div className="space-y-2">
                {openShiftsToShow.map((open: OpenShift) => {
                  const isFull = open.slotsTaken >= open.slotsTotal;
                  const disabledReason = getOpenShiftDisabledReason(open, openShiftsToShow);
                  const isDisabled = disabledReason !== null;
                  const isSelected = open.id === selectedOpenShiftId && !isDisabled;

                  return (
                    <div
                      key={open.id}
                      className={`rounded-lg border transition-all ${
                        isDisabled
                          ? 'bg-gray-50 border-[#E9E4DC] opacity-70'
                          : isSelected
                            ? 'bg-red-50/40 border-[#8C1D2C]'
                            : 'bg-white border-[#E9E4DC] hover:border-[#8C1D2C]/40'
                      }`}
                    >
                      <div className="flex items-center justify-between p-3 gap-2">
                        <div>
                          <div className="font-semibold text-sm text-[#2B2118]">
                            {open.title}: {open.startTime} – {open.endTime}
                          </div>
                          <div className="text-xs text-[#7A6A58] mt-0.5">
                            {open.zone} ·{' '}
                            {isFull ? (
                              <span className="text-[#D14B3A] font-semibold">Đã đủ người</span>
                            ) : (
                              <span className="text-emerald-700 font-semibold">
                                Còn {open.slotsTotal - open.slotsTaken} chỗ
                              </span>
                            )}
                          </div>
                          {disabledReason && !isFull && (
                            <p className="text-[11px] text-[#7A6A58] mt-0.5 font-medium">
                              {disabledReason}
                            </p>
                          )}
                          {open.note && (
                            <p className="text-[11px] text-[#7A6A58] mt-1">{open.note}</p>
                          )}
                        </div>

                        {!isDisabled && (
                          <button
                            type="button"
                            onClick={() => onSelectOpenShift(isSelected ? '' : open.id)}
                            className={`px-3 py-1.5 text-xs font-semibold rounded-md min-h-[44px] shrink-0 flex items-center transition-colors ${
                              isSelected
                                ? 'bg-white border border-[#8C1D2C] text-[#8C1D2C]'
                                : 'bg-[#8C1D2C] hover:bg-[#6F1623] text-white'
                            }`}
                          >
                            {isSelected ? 'Đóng' : 'Đăng ký'}
                          </button>
                        )}
                      </div>

                      {/* Form nhập ghi chú & xác nhận đăng ký ngay bên dưới ca đang chọn */}
                      {!isDisabled && isSelected && (
                        <div className="px-3 pb-3 pt-2 border-t border-[#E9E4DC]/80 space-y-2.5">
                          <div>
                            <label className="block text-[11px] font-semibold text-[#7A6A58] uppercase tracking-wider mb-1">
                              Ghi chú (không bắt buộc)
                            </label>
                            <textarea
                              value={note}
                              onChange={(e) => onChangeNote(e.target.value)}
                              placeholder="Ví dụ: Chỉ làm được đến 21:00"
                              className="w-full p-2.5 bg-white border border-[#E9E4DC] rounded-lg text-sm focus:outline-none focus:border-[#8C1D2C] min-h-[72px]"
                            />
                          </div>
                          <button
                            type="button"
                            disabled={submitting}
                            onClick={onSubmitRegistration}
                            className="w-full py-2.5 bg-[#8C1D2C] hover:bg-[#6F1623] disabled:opacity-50 text-white text-sm font-semibold rounded-lg shadow-xs min-h-[48px] flex items-center justify-center transition-colors"
                          >
                            {submitting ? 'Đang gửi...' : 'Gửi đăng ký ca'}
                          </button>
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
