'use client';

import * as React from 'react';
import { DaySchedule, OpenShift, ScheduleSummary, ShiftRegistration } from '@/types';
import { ArrowLeft, AlertCircle, CheckCircle2, ChevronLeft, ChevronRight } from 'lucide-react';

export interface ShiftRegistrationViewProps {
  weekLabel?: string;
  summary?: ScheduleSummary | null;
  days: DaySchedule[];
  selectedDateKey: string;
  openShifts: OpenShift[];
  selectedShiftId: string;
  note: string;
  submitting: boolean;
  successReg: ShiftRegistration | null;
  cancelled: boolean;
  error: string | null;
  onPrevWeek: () => void;
  onNextWeek: () => void;
  onBackToSchedule: () => void;
  onChangeDate: (dateKey: string) => void;
  onSelectShift: (shiftId: string) => void;
  onChangeNote: (note: string) => void;
  onSubmit: () => void;
  onCancelRegistration: (registrationId: string) => void;
  onResetForm: () => void;
}

function getTodayLocalIso(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  const d = String(now.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function timesOverlap(startA: string, endA: string, startB: string, endB: string): boolean {
  const a1 = startA.slice(0, 5);
  const a2 = endA.slice(0, 5);
  const b1 = startB.slice(0, 5);
  const b2 = endB.slice(0, 5);
  return a1 < b2 && a2 > b1;
}

export function ShiftRegistrationView({
  weekLabel,
  summary,
  days,
  selectedDateKey,
  openShifts,
  selectedShiftId,
  note,
  submitting,
  successReg,
  cancelled,
  error,
  onPrevWeek,
  onNextWeek,
  onBackToSchedule,
  onChangeDate,
  onSelectShift,
  onChangeNote,
  onSubmit,
  onCancelRegistration,
  onResetForm,
}: ShiftRegistrationViewProps) {
  const todayIso = getTodayLocalIso();
  const isSelectedPast = Boolean(selectedDateKey && selectedDateKey < todayIso);
  const selectedDayData = days.find((d) => d.dateKey === selectedDateKey);
  const isSelectedOnLeave = Boolean(
    selectedDayData?.myShifts.some((ws) => ws.status === 'ON_LEAVE')
  );

  const getShiftConflictReason = (shift: OpenShift): string | null => {
    if (!selectedDayData) return null;
    if (isSelectedOnLeave) {
      return 'Bạn đang trong kỳ nghỉ phép ngày này';
    }
    for (const ws of selectedDayData.myShifts) {
      if (ws.status === 'ABSENT') continue;
      if (timesOverlap(shift.startTime, shift.endTime, ws.startTime, ws.endTime)) {
        return `Trùng với ca hiện có (${ws.startTime}–${ws.endTime})`;
      }
    }
    const activeRegs = selectedDayData.registrations.filter(
      (r) => r.status === 'PENDING' || r.status === 'APPROVED'
    );
    for (const reg of activeRegs) {
      if (reg.openShiftId === shift.id) {
        return reg.status === 'APPROVED' ? 'Đã được duyệt ca này' : 'Đã gửi đăng ký ca này';
      }
      const matched = openShifts.find((os) => os.id === reg.openShiftId);
      if (matched && timesOverlap(shift.startTime, shift.endTime, matched.startTime, matched.endTime)) {
        return `Trùng giờ với đơn đã đăng ký (${matched.startTime}–${matched.endTime})`;
      }
    }
    return null;
  };

  return (
    <div className="space-y-4">
      <button
        type="button"
        onClick={onBackToSchedule}
        className="inline-flex min-h-[48px] items-center gap-2 rounded-lg border border-[#E9E4DC] bg-white px-4 py-3 text-[#2B2118] font-semibold text-sm no-underline hover:bg-neutral-50 active:scale-98 transition-transform"
      >
        <ArrowLeft className="h-4 w-4" />
        <span>Lịch ca</span>
      </button>

      {!successReg && !cancelled && (
        <div className="space-y-4">
          {/* Card tóm tắt tuần đồng bộ với tab Lịch ca */}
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
            {summary && (summary.pendingRegistrations > 0 || summary.pendingSwaps > 0) && (
              <div className="flex justify-between items-center py-1 border-t border-[#F6F4F0] text-[#8C1D2C]">
                <span>Đang chờ duyệt</span>
                <span className="font-semibold">
                  {summary.pendingRegistrations + summary.pendingSwaps} ca
                </span>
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
              {weekLabel || 'Đang tải...'}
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

          {error && (
            <div className="p-3 bg-red-50 border border-red-200 text-[#D14B3A] text-xs rounded-lg flex items-center gap-2">
              <AlertCircle className="w-4 h-4 shrink-0" />
              <span>{error}</span>
            </div>
          )}

          {/* Chọn ngày qua danh sách chip cuộn */}
          <div>
            <label className="block text-xs font-semibold text-[#7A6A58] uppercase tracking-wider mb-2">
              Chọn ngày muốn đăng ký
            </label>
            <div className="flex gap-2 overflow-x-auto pb-1">
              {days.map((day) => {
                const isSelected = day.dateKey === selectedDateKey;
                const isPastDay = day.dateKey < todayIso;
                return (
                  <button
                    key={day.dateKey}
                    type="button"
                    disabled={isPastDay}
                    title={isPastDay ? 'Không thể đăng ký ca cho ngày đã qua' : undefined}
                    onClick={() => {
                      if (!isPastDay) onChangeDate(day.dateKey);
                    }}
                    className={`px-3 py-2 rounded-lg text-xs font-semibold min-h-[48px] shrink-0 border transition-all ${
                      isPastDay
                        ? 'bg-neutral-100 text-[#9B8B7A] border-[#E9E4DC] opacity-50 cursor-not-allowed'
                        : isSelected
                          ? 'bg-[#8C1D2C] text-white border-[#8C1D2C]'
                          : 'bg-white text-[#2B2118] border-[#E9E4DC] hover:border-[#8C1D2C]/40'
                    }`}
                  >
                    {day.weekdayLabel}, {day.dayNumber}
                  </button>
                );
              })}
            </div>
          </div>

          {/* Danh sách ca trống của ngày đó */}
          <div>
            <label className="block text-xs font-semibold text-[#7A6A58] uppercase tracking-wider mb-2">
              Chọn ca
            </label>
            {isSelectedPast ? (
              <div className="p-4 bg-amber-50 border border-amber-200 rounded-lg text-center text-sm text-amber-800">
                Không thể đăng ký ca cho ngày đã qua. Vui lòng chọn từ hôm nay trở đi.
              </div>
            ) : isSelectedOnLeave ? (
              <div className="p-4 bg-rose-50 border border-rose-200 rounded-lg text-center text-sm text-rose-700 font-medium">
                Bạn đang trong kỳ nghỉ phép vào ngày này, không thể đăng ký thêm ca.
              </div>
            ) : openShifts.length === 0 ? (
              <div className="p-4 bg-white border border-[#E9E4DC] rounded-lg text-center text-sm text-[#7A6A58]">
                Không có ca khả dụng vào ngày đã chọn.
              </div>
            ) : (
              <div className="space-y-2">
                {openShifts.map((shift) => {
                  const isFull = shift.slotsTaken >= shift.slotsTotal;
                  const conflictReason = getShiftConflictReason(shift);
                  const isDisabled = isFull || Boolean(conflictReason);
                  const isSelected = !isDisabled && shift.id === selectedShiftId;

                  return (
                    <div
                      key={shift.id}
                      onClick={() => {
                        if (!isDisabled) onSelectShift(shift.id);
                      }}
                      className={`p-3 rounded-lg border min-h-[56px] flex items-center justify-between transition-all ${
                        isDisabled
                          ? 'bg-gray-100 border-[#E9E4DC] opacity-60 cursor-not-allowed'
                          : isSelected
                            ? 'bg-red-50/60 border-[#8C1D2C] cursor-pointer'
                            : 'bg-white border-[#E9E4DC] hover:border-[#8C1D2C]/40 cursor-pointer'
                      }`}
                    >
                      <div>
                        <div className="text-sm font-bold text-[#2B2118]">
                          {shift.title}: {shift.startTime} – {shift.endTime}
                        </div>
                        <div className="text-xs text-[#7A6A58] mt-0.5">
                          {shift.zone} ·{' '}
                          {conflictReason ? (
                            <span className="text-[#D14B3A] font-semibold">{conflictReason}</span>
                          ) : isFull ? (
                            <span className="text-[#D14B3A] font-semibold">Đã đủ người</span>
                          ) : (
                            <span className="text-emerald-700 font-semibold">
                              Còn {shift.slotsTotal - shift.slotsTaken} chỗ
                            </span>
                          )}
                        </div>
                      </div>
                      <input
                        type="radio"
                        name="b7-shift"
                        checked={isSelected}
                        disabled={isDisabled}
                        onChange={() => {
                          if (!isDisabled) onSelectShift(shift.id);
                        }}
                        className="w-4 h-4 accent-[#8C1D2C]"
                      />
                    </div>
                  );
                })}
              </div>
            )}
          </div>

          {/* Ghi chú */}
          <div>
            <label className="block text-xs font-semibold text-[#7A6A58] uppercase tracking-wider mb-1">
              Ghi chú (không bắt buộc)
            </label>
            <textarea
              value={note}
              onChange={(e) => onChangeNote(e.target.value)}
              placeholder="Ví dụ: Chỉ làm được đến 21:00"
              className="w-full p-3 bg-white border border-[#E9E4DC] rounded-lg text-sm focus:outline-none focus:border-[#8C1D2C] min-h-[80px]"
            />
          </div>

          {/* Nút gửi */}
          <button
            type="button"
            disabled={isSelectedPast || isSelectedOnLeave || !selectedShiftId || submitting}
            onClick={onSubmit}
            className="w-full py-3 bg-[#8C1D2C] hover:bg-[#6F1623] disabled:opacity-50 text-white font-semibold rounded-lg shadow-sm min-h-[48px] flex items-center justify-center transition-colors"
          >
            {submitting ? 'Đang gửi...' : 'Gửi đăng ký'}
          </button>
        </div>
      )}

      {/* Màn hình thành công B7 */}
      {successReg && !cancelled && (
        <div className="space-y-4">
          <div className="bg-white rounded-lg border border-[#E9E4DC] p-6 text-center space-y-3">
            <CheckCircle2 className="w-12 h-12 text-[#8C1D2C] mx-auto" />
            <h2 className="text-lg font-bold text-[#2B2118]">Đã gửi đăng ký</h2>
            <p className="text-sm text-[#7A6A58]">Ngày {successReg.dateKey}</p>
            <div>
              <span className="inline-block px-3 py-1 bg-amber-100 text-amber-800 text-xs font-semibold rounded-full">
                Chờ duyệt
              </span>
            </div>
            <p className="text-xs text-[#7A6A58]">
              Yêu cầu đã được gửi đến quản lý để phê duyệt.
            </p>
          </div>

          <div className="space-y-2">
            <button
              type="button"
              onClick={onBackToSchedule}
              className="w-full py-3 bg-[#8C1D2C] hover:bg-[#6F1623] text-white font-semibold rounded-lg min-h-[48px] flex items-center justify-center transition-colors"
            >
              Xem lịch ca
            </button>
            <button
              type="button"
              onClick={() => onCancelRegistration(successReg.id)}
              className="w-full py-3 bg-white border border-[#E9E4DC] hover:border-[#D14B3A] text-[#D14B3A] font-semibold rounded-lg min-h-[48px] flex items-center justify-center transition-colors"
            >
              Hủy đăng ký
            </button>
            <button
              type="button"
              onClick={onResetForm}
              className="w-full py-3 text-[#7A6A58] hover:text-[#2B2118] text-sm font-semibold min-h-[44px] flex items-center justify-center"
            >
              Đăng ký ca khác
            </button>
          </div>
        </div>
      )}

      {/* Màn hình đã hủy B7 */}
      {cancelled && (
        <div className="space-y-4">
          <div className="bg-white rounded-lg border border-[#E9E4DC] p-6 text-center space-y-3">
            <h2 className="text-lg font-bold text-[#2B2118]">Đã hủy đăng ký</h2>
            <p className="text-sm text-[#7A6A58]">
              Ca trống đã trở lại cho người khác đăng ký.
            </p>
          </div>
          <div className="space-y-2">
            <button
              type="button"
              onClick={onBackToSchedule}
              className="w-full py-3 bg-[#8C1D2C] hover:bg-[#6F1623] text-white font-semibold rounded-lg min-h-[48px] flex items-center justify-center transition-colors"
            >
              Xem lịch ca
            </button>
            <button
              type="button"
              onClick={onResetForm}
              className="w-full py-3 text-[#7A6A58] hover:text-[#2B2118] text-sm font-semibold min-h-[44px] flex items-center justify-center"
            >
              Đăng ký ca khác
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
