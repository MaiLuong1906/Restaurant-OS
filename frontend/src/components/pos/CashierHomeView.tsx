'use client';

import * as React from 'react';
import {
  AlertTriangle,
  CalendarPlus,
  CreditCard,
  GitMerge,
  UserCheck,
  Wallet,
} from 'lucide-react';
import {
  CashierAttendanceEntry,
  CashierTable,
  LeaveBalance,
  Payslip,
  ShiftSettlementRecord,
  TableReservation,
  TipRecord,
} from '@/types';
import { computeTablePayable, computeTableSubtotal, usePosStore } from '@/stores/usePosStore';
import { useAuthStore } from '@/stores/useAuthStore';
import { staffLeavePayrollService } from '@/services/staffLeavePayrollService';
import {
  SSR_FALLBACK_DATE,
  formatTimeHHMMSS,
  formatVND,
  formatVietnameseFullDate,
} from '@/lib/utils';
import { StaffHomeShell } from '@/components/staff/StaffHomeShell';
import { QuickActions } from '@/components/staff/QuickActions';
import { SalaryLeaveGridSection } from '@/components/staff/StaffHomeSections';

interface CashierHomeViewProps {
  tables: CashierTable[];
  reservations: TableReservation[];
  shift: ShiftSettlementRecord;
  currentAttendance: CashierAttendanceEntry;
  selectedTableId?: string | null;
  isCashDrawerOpen?: boolean;
  onEnterPos: (tableId?: string) => void;
  onOpenNewReservation: () => void;
  onOpenCheckInList: () => void;
  onOpenSplitMerge: (tableId: string) => void;
  onOpenShiftSettlement: () => void;
  onOpenAttendance: () => void;
  onTriggerCashDrawer: () => void;
}

export function CashierHomeView({
  tables,
  reservations,
  shift,  selectedTableId,  onEnterPos,
  onOpenNewReservation,
  onOpenCheckInList,
  onOpenSplitMerge,
  onOpenShiftSettlement,
  onOpenAttendance: _onOpenAttendance,
}: CashierHomeViewProps) {
  const [now, setNow] = React.useState<Date>(SSR_FALLBACK_DATE);
  const staffUser = useAuthStore((s) => s.staffUser);
  const backendShift = usePosStore((s) => s.backendShift);
  const shiftInitialized = usePosStore((s) => s.shiftInitialized);
  const isShiftOpen = backendShift?.status === 'OPEN';
  const isBlindShift = Boolean(backendShift?.status === 'OPEN' && backendShift?.blindMode);
  const [payslips, setPayslips] = React.useState<Payslip[]>([]);
  const [tips, setTips] = React.useState<TipRecord[]>([]);
  const [leaveBalance, setLeaveBalance] = React.useState<LeaveBalance | null>(null);

  React.useEffect(() => {
    let active = true;
    Promise.all([
      staffLeavePayrollService.getPayslips().catch(() => []),
      staffLeavePayrollService.getTips().catch(() => []),
      staffLeavePayrollService.getLeaveBalance().catch(() => null),
    ]).then(([p, t, l]) => {
      if (!active) return;
      setPayslips(p);
      setTips(t);
      setLeaveBalance(l);
    });
    return () => {
      active = false;
    };
  }, []);

  const displayName = staffUser?.fullName || 'Thu ngân';
  const latestPayslip = payslips[0];
  const tipTotal = tips.reduce((sum, t) => sum + t.allocatedAmount, 0);

  React.useEffect(() => {
    setNow(new Date());
    const timer = setInterval(() => {
      setNow(new Date());
    }, 1000);
    return () => clearInterval(timer);
  }, []);

  const activeTables = tables.filter(
    (t) => t.status === 'OCCUPIED' || t.status === 'OVERDUE' || t.status === 'LOCKED'
  );
  const overdueTables = tables.filter((t) => t.status === 'OVERDUE');
  const confirmedReservations = reservations.filter((r) => r.status === 'CONFIRMED');
  const totalUnpaidItems = activeTables.reduce(
    (sum, t) => sum + t.items.reduce((acc, i) => acc + i.qty, 0),
    0
  );

  const expectedCash =
    shift.openingCash +
    shift.cashSales +
    shift.depositCashCollected -
    shift.cashRefundsOrPayouts;

  const headerAction = (
    <div className="flex flex-wrap items-center gap-2">
      <button
        type="button"
        onClick={onOpenNewReservation}
        className="inline-flex min-h-11 cursor-pointer items-center gap-2 rounded-xl bg-primary-500 px-4 py-2 text-xs font-semibold text-white shadow-warm transition-colors hover:bg-primary-600"
      >
        <CalendarPlus className="h-4 w-4" />
        <span>+ Đặt bàn mới</span>
      </button>
    </div>
  );

  const shiftExtraRows = (
    <div className="flex items-center justify-between border-t border-dashed border-sand-200 pt-2.5">
      <span className="text-muted">
        {!isShiftOpen && shiftInitialized
          ? 'Trạng thái két tiền'
          : isBlindShift
          ? 'Chế độ đối soát két'
          : 'Tiền mặt dự kiến trong két'}
      </span>
      <span className="ops-nums font-bold text-primary-500">
        {!isShiftOpen && shiftInitialized
          ? 'Chưa mở ca (Khóa thu tiền mặt)'
          : isBlindShift
          ? 'Blind Count (Ẩn số dư)'
          : formatVND(backendShift?.expectedCashInDrawer ?? expectedCash)}
      </span>
    </div>
  );

  const roleCard = (
    <div className="flex flex-col justify-between rounded-2xl border border-sand-200 bg-white p-6 shadow-warm">
      <div>
        <div className="flex items-start justify-between gap-2">
          <div>
            <h2 className="text-xl font-bold text-ink">Thu ngân — POS</h2>
            <p className="mt-0.5 text-sm text-muted">Hàng đợi lúc này</p>
          </div>
          <span className="ops-nums rounded-lg bg-primary-50 px-2.5 py-1 text-xs font-bold text-primary-500">
            {confirmedReservations.length} bàn đặt trước
          </span>
        </div>

        <div className="my-4 border-t border-dashed border-sand-200" />

        <div className="grid grid-cols-3 gap-2 py-2 text-center">
          <div className="flex flex-col items-center">
            <span className="ops-nums text-3xl font-extrabold text-ink">
              {activeTables.length}
            </span>
            <span className="mt-1 text-xs font-medium text-muted">Bàn đang mở</span>
          </div>
          <div className="flex flex-col items-center">
            <span className="ops-nums text-3xl font-extrabold text-danger-500">
              {overdueTables.length}
            </span>
            <span className="mt-1 text-xs font-bold text-ink">Quá SLA</span>
          </div>
          <div className="flex flex-col items-center">
            <span className="ops-nums text-3xl font-extrabold text-ink">
              {totalUnpaidItems}
            </span>
            <span className="mt-1 text-xs font-medium text-muted">Món trên bill</span>
          </div>
        </div>
      </div>

      <div className="mt-5 flex flex-col gap-2.5">
        <button
          type="button"
          onClick={() => onEnterPos()}
          className="flex min-h-13 w-full cursor-pointer items-center justify-center gap-2 rounded-xl bg-primary-500 px-6 py-3.5 text-base font-bold text-white shadow-warm transition-all hover:bg-primary-600 active:scale-[0.99]"
        >
          <span>Vào quầy thu ngân</span>
        </button>
      </div>
    </div>
  );

  const extraSections = (
    <>
      {shiftInitialized && !isShiftOpen && (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-amber-300 bg-amber-50 p-4 text-xs text-amber-900 shadow-warm-sm">
          <div className="flex items-center gap-2.5">
            <AlertTriangle className="h-5 w-5 shrink-0 text-amber-700" />
            <div>
              <p className="text-sm font-bold">
                {backendShift?.status === 'PENDING_APPROVAL'
                  ? 'Ca trước đang chờ Quản lý duyệt chênh lệch két'
                  : 'Chưa mở ca thu ngân — Thanh toán tiền mặt đang bị khóa'}
              </p>
              <p className="text-amber-800">
                Vui lòng mở ca &amp; niêm phong quỹ tiền lẻ đầu ca trước khi thu tiền mặt tại quầy.
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onOpenShiftSettlement}
            className="min-h-10 cursor-pointer rounded-xl bg-amber-600 px-4 py-2 text-xs font-bold text-white hover:bg-amber-700"
          >
            {backendShift?.status === 'PENDING_APPROVAL' ? 'Xem biên bản ca' : 'Mở ca ngay'}
          </button>
        </div>
      )}

      {/* THAO TÁC NHANH THU NGÂN (Chỉ hiện trên laptop/tablet, mobile đã có FAB) */}
      <div className="hidden md:block">
        <QuickActions
          title="Thao tác nhanh"
          actions={[
            {
              icon: UserCheck,
              label: `Check-in Bàn đặt (${confirmedReservations.length})`,
              onClick: onOpenCheckInList,
            },
            {
              icon: GitMerge,
              label: 'Tách / Gộp Bàn',
              onClick: () => {
                if (selectedTableId) {
                  onOpenSplitMerge(selectedTableId);
                } else {
                  onEnterPos();
                }
              },
            },
            {
              icon: CreditCard,
              label: 'Thanh toán & In',
              onClick: () => {
                if (selectedTableId) {
                  onEnterPos(selectedTableId);
                } else {
                  onEnterPos();
                }
              },
            },
            {
              icon: Wallet,
              label: 'Đối soát & Kết ca',
              onClick: onOpenShiftSettlement,
            },
          ]}
        />
      </div>

      {/* THẺ 3: CẢNH BÁO CẦN CHÚ Ý */}
      <section className="rounded-2xl border border-sand-200 bg-white p-6 shadow-warm">
        <div className="flex items-center gap-2.5">
          <AlertTriangle className="h-5 w-5 shrink-0 text-danger-500" />
          <h2 className="text-lg font-bold text-ink">Cảnh báo cần chú ý</h2>
        </div>

        <div className="mt-4 divide-y divide-sand-200/80">
          {tables
            .filter((t) => t.status === 'OVERDUE' || t.status === 'OCCUPIED')
            .map((table) => {
              const summaryText = table.mergedIntoTableId
                ? `Đã gộp vào ${table.mergedIntoTableLabel}`
                : table.items
                    .slice(0, 2)
                    .map((it) => `${it.name} ×${it.qty}`)
                    .join(', ');
              const payable = computeTablePayable(table);
              const subtotal = computeTableSubtotal(table);
              const isOverdue = table.status === 'OVERDUE';

              return (
                <button
                  key={table.id}
                  type="button"
                  onClick={() => onEnterPos(table.id)}
                  className="flex w-full cursor-pointer items-center justify-between gap-4 py-4 text-left transition-colors hover:bg-sand-50/50"
                >
                  <div className="min-w-0 flex-1">
                    <p className="text-base font-bold text-ink">
                      {table.label} • {summaryText || 'Đang phục vụ'}
                    </p>
                    <p className="mt-1 text-xs text-muted">
                      {table.mergedIntoTableId ? (
                        <>
                          Đang phục vụ gộp hóa đơn chung với{' '}
                          <strong className="text-ink">{table.mergedIntoTableLabel}</strong>
                        </>
                      ) : (
                        <>
                          Ngồi {table.seatedMin} phút • Tạm tính: {formatVND(subtotal)} • Cần thu:{' '}
                          <strong className="ops-nums text-ink">{formatVND(payable)}</strong>
                          {table.depositAmount > 0
                            ? ` (Đã trừ cọc ${formatVND(table.depositAmount)})`
                            : ''}
                        </>
                      )}
                    </p>
                    {table.allergyAlert ? (
                      <p className="mt-1 text-xs font-semibold text-danger-600">
                        ⚠️ {table.allergyAlert}
                      </p>
                    ) : null}
                  </div>

                  <span
                    className={`shrink-0 rounded-lg border px-3 py-1.5 text-xs font-bold ${
                      isOverdue
                        ? 'border-danger-200 bg-kds-overdue-bg text-danger-600'
                        : 'border-sand-200 bg-sand-100 text-brown-700'
                    }`}
                  >
                    {isOverdue ? 'Quá SLA' : table.mergedIntoTableId ? 'Đã gộp' : 'Chờ thu'}
                  </span>
                </button>
              );
            })}

          {confirmedReservations.map((res) => (
            <button
              key={res.id}
              type="button"
              onClick={onOpenCheckInList}
              className="flex w-full cursor-pointer items-center justify-between gap-4 py-4 text-left transition-colors hover:bg-sand-50/50"
            >
              <div className="min-w-0 flex-1">
                <p className="text-base font-bold text-ink">
                  {res.tableLabel} • Khách đặt: {res.customerName} ({res.partySize} khách)
                </p>
                <p className="mt-1 text-xs text-muted">
                  Giờ hẹn: <strong className="ops-nums text-ink">{res.reservedTime}</strong> • SĐT:{' '}
                  {res.phone} • Tiền cọc:{' '}
                  <strong className="ops-nums text-sage-700">{formatVND(res.depositAmount)}</strong>
                </p>
              </div>
              <span className="shrink-0 rounded-lg border border-sage-200 bg-sage-100 px-3 py-1.5 text-xs font-bold text-sage-700">
                Chờ Check-in
              </span>
            </button>
          ))}
        </div>
      </section>

      {/* Lương & Quỹ phép grid */}
      <SalaryLeaveGridSection
        t11Payslip={latestPayslip}
        t11TipTotal={tipTotal}
        leaveBalance={leaveBalance}
      />
    </>
  );

  return (
    <StaffHomeShell
      userName={displayName}
      roleChip={
        <div className="inline-flex items-center gap-2 rounded-lg border border-sand-200 bg-white px-3.5 py-1.5 text-xs font-bold text-ink shadow-warm-sm">
          <span>Thu ngân</span>
          <span className="text-sand-400">•</span>
          <span className="text-primary-500">{displayName}</span>
        </div>
      }
      subtitle={
        <p className="ops-nums" suppressHydrationWarning>
          {formatVietnameseFullDate(now)} • {formatTimeHHMMSS(now)}
        </p>
      }
      headerAction={headerAction}
      shift={{
        title: 'Ca hôm nay',
        subtitle: shift.shiftName,
        startTime: shift.startTime,
        endTime: shift.endTime,
        area: shift.area,
        nextShift: shift.nextShift,
        statusBadge: (
          <span
            className={`rounded-lg px-2.5 py-1 text-xs font-bold ${
              shift.status === 'OPEN'
                ? 'bg-sage-100 text-sage-700'
                : 'bg-sand-200 text-brown-700'
            }`}
          >
            {isShiftOpen
              ? 'Đang mở ca'
              : backendShift?.status === 'PENDING_APPROVAL'
              ? 'Chờ duyệt lệch két'
              : 'Chưa mở ca'}
          </span>
        ),
        checkInStatus: (
          <div className="flex flex-wrap items-center justify-end gap-2">
            <button
              type="button"
              onClick={onOpenShiftSettlement}
              className="inline-flex min-h-10 cursor-pointer items-center gap-1.5 rounded-lg border border-sand-300 bg-sand-100 px-3 py-1.5 text-xs font-bold text-ink transition-colors hover:bg-sand-200"
            >
              <Wallet className="h-3.5 w-3.5 text-primary-500" />
              <span>Đối soát & Kết ca</span>
            </button>
          </div>
        ),
      }}
      roleCard={roleCard}
      shiftExtraRows={shiftExtraRows}
      extraSections={extraSections}
    />
  );
}
