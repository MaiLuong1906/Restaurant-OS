'use client';

import * as React from 'react';
import Link from 'next/link';
import { useAuthStore } from '@/stores/useAuthStore';
import { staffScheduleService } from '@/services/staffScheduleService';
import { staffLeavePayrollService } from '@/services/staffLeavePayrollService';
import { ApiKdsService, KdsService } from '@/services/kds';
import { kdsService as mockKdsService } from '@/services/mock/mockKdsService';
import { formatIsoDate } from '@/lib/utils';
import { Shift, Payslip, TipRecord, LeaveBalance, Ticket } from '@/types';
import {
  Calendar,
  DollarSign,
  FileText,
  RefreshCw,
  Package,
} from 'lucide-react';
import { StaffHomeShell } from '@/components/staff/StaffHomeShell';
import { QuickActions } from '@/components/staff/QuickActions';
import {
  AllergyWarningSection,
  SalaryLeaveGridSection,
} from '@/components/staff/StaffHomeSections';

const isLiveKds = process.env.NEXT_PUBLIC_KDS_MODE === 'live';
const chefKdsService: KdsService = isLiveKds ? new ApiKdsService() : mockKdsService;

function formatVietnameseToday(): string {
  return new Intl.DateTimeFormat('vi-VN', {
    weekday: 'long',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  }).format(new Date());
}

export default function ChefHomePage() {
  const staffUser = useAuthStore((s) => s.staffUser);

  // States dữ liệu
  const [shifts, setShifts] = React.useState<Shift[]>([]);
  const [payslips, setPayslips] = React.useState<Payslip[]>([]);
  const [tips, setTips] = React.useState<TipRecord[]>([]);
  const [leaveBalance, setLeaveBalance] = React.useState<LeaveBalance | null>(null);
  const [tickets, setTickets] = React.useState<Ticket[]>([]);
  const [loading, setLoading] = React.useState<boolean>(true);
  const [error, setError] = React.useState<string | null>(null);

  const loadData = React.useCallback(async () => {
    try {
      setLoading(true);
      setError(null);
      const [weekSchedule, payslipsData, tipsData, leaveData, ticketsData] = await Promise.all([
        staffScheduleService.getWeekSchedule().catch(() => ({ days: [] })),
        staffLeavePayrollService.getPayslips().catch(() => []),
        staffLeavePayrollService.getTips().catch(() => []),
        staffLeavePayrollService.getLeaveBalance().catch(() => null),
        chefKdsService.getTickets().catch(() => []),
      ]);
      const allMyShifts = weekSchedule.days.flatMap((d) => d.myShifts);
      setShifts(allMyShifts);
      setPayslips(payslipsData);
      setTips(tipsData);
      setLeaveBalance(leaveData);
      setTickets(ticketsData);
    } catch (err) {
      setError((err as Error).message || 'Không thể nạp dữ liệu bảng tin nhân viên');
    } finally {
      setLoading(false);
    }
  }, []);

  React.useEffect(() => {
    loadData();
  }, [loadData]);

  // Ca làm việc hôm nay từ lịch thật
  const todayKey = formatIsoDate(new Date());
  const currentShift = shifts.find((s) => s.date === todayKey) || null;
  const nextShift = shifts.find((s) => s.date > todayKey) || null;

  // Số liệu KDS
  const waitingTickets = tickets.filter((t) => t.status === 'WAITING' || t.status === 'READY');
  const now = Date.now();
  const overdueTickets = waitingTickets.filter(
    (t) => t.slaDeadline && new Date(t.slaDeadline).getTime() < now
  );
  const totalPortions = waitingTickets.reduce(
    (sum, t) => sum + t.items.reduce((iSum, i) => iSum + i.quantity, 0),
    0
  );

  // 3 ticket dị ứng đậu phộng (Bàn 04, 07, 08)
  const allergyTickets = waitingTickets.filter((t) =>
    t.items.some((i) => i.allergy?.toLowerCase().includes('đậu phộng') || i.allergy?.toLowerCase().includes('peanut'))
  );

  // Số liệu lương & tip kỳ mới nhất
  const t11Payslip = payslips[0];
  const t11TipTotal = tips.reduce((sum, t) => sum + t.allocatedAmount, 0);

  const roleLabel =
    staffUser?.role === 'CHEF'
      ? 'Đầu bếp · Bếp chính'
      : staffUser?.role === 'MANAGER'
      ? 'Quản lý · Nhà hàng'
      : 'Đầu bếp · Bếp chính';

  if (loading) {
    return (
      <div className="min-h-full bg-ops-bg w-full max-w-[480px] md:max-w-4xl mx-auto px-4 py-16 flex flex-col items-center justify-center gap-3 text-ops-muted">
        <RefreshCw className="h-8 w-8 animate-spin text-ops-brand" />
        <p className="text-sm font-semibold">Đang nạp dữ liệu bảng tin...</p>
      </div>
    );
  }

  if (error) {
    return (
      <div className="min-h-full bg-ops-bg w-full max-w-[480px] md:max-w-4xl mx-auto px-4 py-8">
        <div className="bg-red-50 border border-red-200 text-red-800 p-6 rounded-lg text-center my-6">
          <p className="text-sm font-semibold mb-3">{error}</p>
          <button
            type="button"
            onClick={loadData}
            className="px-4 py-2 bg-ops-brand text-white font-bold rounded-lg text-sm"
          >
            Thử lại
          </button>
        </div>
      </div>
    );
  }

  const roleCard = (
    <div className="space-y-4">
      <section className="bg-white border border-sand-200 rounded-2xl p-5 md:p-6 shadow-warm flex flex-col justify-between">
        <div>
          <h2 className="text-xl font-bold text-ink">Bếp — KDS</h2>
          <p className="mt-0.5 text-sm text-muted">Hàng đợi lúc này</p>
          <div className="grid grid-cols-3 gap-2 text-center py-2 border-t border-dashed border-sand-200 my-4">
            <div>
              <b className="text-3xl font-extrabold text-ink">{waitingTickets.length}</b>
              <span className="block text-xs text-muted mt-1">Ticket chờ</span>
            </div>
            <div>
              <b className="text-3xl font-extrabold text-danger-600">{overdueTickets.length}</b>
              <span className="block text-xs text-danger-700 font-bold mt-1">Quá SLA</span>
            </div>
            <div>
              <b className="text-3xl font-extrabold text-ink">{totalPortions}</b>
              <span className="block text-xs text-muted mt-1">Món cần làm</span>
            </div>
          </div>
        </div>
        <Link
          href="/kds"
          className="mt-4 w-full h-12 rounded-lg bg-ops-brand hover:bg-ops-brand-dark active:scale-98 text-white font-bold text-sm flex items-center justify-center transition-transform"
        >
          Vào bếp
        </Link>
      </section>

      {/* Thẻ Tồn kho bếp */}
      <section className="bg-white border border-sand-200 rounded-2xl p-5 md:p-6 shadow-warm flex flex-col justify-between">
        <div className="flex items-start gap-3">
          <div className="w-10 h-10 rounded-xl bg-amber-50 border border-amber-200 flex items-center justify-center text-amber-700 shrink-0">
            <Package className="w-5 h-5" />
          </div>
          <div>
            <h2 className="text-xl font-bold text-ink">Tồn kho bếp</h2>
            <p className="mt-0.5 text-sm text-muted">
              Quản lý số phần, định mức sơ chế & kiểm đếm ca
            </p>
          </div>
        </div>
        <Link
          href="/kds/stock?from=/chef"
          className="mt-4 w-full min-h-[48px] h-12 rounded-lg bg-[#151D24] hover:bg-[#1C2630] text-[#E6EDF3] font-bold text-sm flex items-center justify-center transition-colors border border-[#212C37]"
        >
          Xem tồn kho
        </Link>
      </section>
    </div>
  );

  const extraSections = (
    <>
      {/* 3. Khu vực cảnh báo dị ứng riêng */}
      <AllergyWarningSection allergyTickets={allergyTickets} now={now} />

      {/* 4. Thao tác nhanh (Chỉ hiện trên laptop/tablet, mobile đã có FAB) */}
      <div className="hidden md:block">
        <QuickActions
          title="Thao tác nhanh"
          actions={[
            {
              icon: Calendar,
              label: 'Lịch ca',
              href: '/staff/schedule',
            },
            {
              icon: FileText,
              label: 'Xin nghỉ',
              href: '/staff/leave',
            },
            {
              icon: DollarSign,
              label: 'Lương & Tip',
              href: '/staff/payslip',
            },
          ]}
        />
      </div>

      {/* 5 & 6. Lương & Quỹ phép grid */}
      <SalaryLeaveGridSection
        t11Payslip={t11Payslip}
        t11TipTotal={t11TipTotal}
        leaveBalance={leaveBalance}
      />
    </>
  );

  return (
    <StaffHomeShell
      userName={staffUser?.fullName || 'Đầu bếp'}
      roleChip={
        <span className="inline-block px-2.5 py-1 rounded bg-white border border-sand-200 text-xs font-bold text-ink shadow-xs">
          {roleLabel}
        </span>
      }
      subtitle={<p className="ops-nums text-xs text-muted capitalize">{formatVietnameseToday()}</p>}
      shift={{
        title: 'Ca hôm nay',
        subtitle: currentShift ? `${currentShift.zone || 'Bếp chính'}` : 'Hôm nay không có ca',
        startTime: currentShift ? currentShift.startTime : '—',
        endTime: currentShift ? currentShift.endTime : '—',
        area: currentShift?.zone || '—',
        nextShift: nextShift ? `${nextShift.date} · ${nextShift.startTime} – ${nextShift.endTime}` : 'Chưa có lịch',
      }}
      roleCard={roleCard}
      extraSections={extraSections}
    />
  );
}
