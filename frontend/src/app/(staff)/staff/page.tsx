'use client';

import * as React from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { Calendar, DollarSign, FileText, RefreshCw, User } from 'lucide-react';
import { useAuthStore } from '@/stores/useAuthStore';
import { homeHrefForRole } from '@/app/login/login-helpers';
import { staffScheduleService } from '@/services/staffScheduleService';
import { staffLeavePayrollService } from '@/services/staffLeavePayrollService';
import { getStartOfWeekMonday } from '@/lib/dateKey';
import { formatIsoDate } from '@/lib/utils';
import type { LeaveBalance, Payslip, ScheduleSummary, Shift, TipRecord } from '@/types';
import { StaffHomeShell } from '@/components/staff/StaffHomeShell';
import { QuickActions, type QuickActionItem } from '@/components/staff/QuickActions';
import { SalaryLeaveGridSection } from '@/components/staff/StaffHomeSections';

function formatVietnameseToday(): string {
  return new Intl.DateTimeFormat('vi-VN', {
    weekday: 'long',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  }).format(new Date());
}

const STAFF_QUICK_ACTIONS: QuickActionItem[] = [
  {
    icon: Calendar,
    label: 'Lịch ca & Đăng ký',
    sub: 'Xem ca tuần này & nhận ca trống',
    href: '/staff/schedule',
  },
  {
    icon: FileText,
    label: 'Xin nghỉ phép',
    sub: 'Gửi đơn nghỉ & theo dõi duyệt',
    href: '/staff/leave',
  },
  {
    icon: DollarSign,
    label: 'Lương & Tip',
    sub: 'Phiếu lương tháng & quỹ tip',
    href: '/staff/payslip',
  },
  {
    icon: User,
    label: 'Hồ sơ cá nhân',
    sub: 'Thông tin tài khoản & mã NV',
    href: '/staff/personal',
  },
];

export default function StaffPage() {
  const router = useRouter();
  const hasHydrated = useAuthStore((s) => s.hasHydrated);
  const staffUser = useAuthStore((s) => s.staffUser);

  const [shifts, setShifts] = React.useState<Shift[]>([]);
  const [summary, setSummary] = React.useState<ScheduleSummary | null>(null);
  const [payslips, setPayslips] = React.useState<Payslip[]>([]);
  const [tips, setTips] = React.useState<TipRecord[]>([]);
  const [leaveBalance, setLeaveBalance] = React.useState<LeaveBalance | null>(null);
  const [loading, setLoading] = React.useState<boolean>(true);

  const role = staffUser?.role?.toUpperCase();
  const isDedicatedRole =
    role === 'OWNER' ||
    role === 'MANAGER' ||
    role === 'CHEF' ||
    role === 'CASHIER' ||
    role === 'WAITER';

  // Các vai trò có màn hình vận hành riêng tự chuyển về trang chủ riêng của họ
  React.useEffect(() => {
    if (!hasHydrated || !staffUser || !isDedicatedRole) return;
    const destination = homeHrefForRole(staffUser.role);
    if (destination !== '/staff') {
      router.replace(destination);
    }
  }, [router, hasHydrated, staffUser, isDedicatedRole]);

  React.useEffect(() => {
    if (!hasHydrated || !staffUser || isDedicatedRole) return;
    let active = true;
    const loadData = async () => {
      setLoading(true);
      try {
        const weekStart = getStartOfWeekMonday(new Date());
        const [weekSchedule, sum, payslipsData, tipsData, leaveData] = await Promise.all([
          staffScheduleService.getWeekSchedule(weekStart).catch(() => ({ days: [] })),
          staffScheduleService.getScheduleSummary(weekStart).catch(() => null),
          staffLeavePayrollService.getPayslips().catch(() => []),
          staffLeavePayrollService.getTips().catch(() => []),
          staffLeavePayrollService.getLeaveBalance().catch(() => null),
        ]);
        if (!active) return;
        setShifts(weekSchedule.days.flatMap((d) => d.myShifts));
        setSummary(sum);
        setPayslips(payslipsData);
        setTips(tipsData);
        setLeaveBalance(leaveData);
      } finally {
        if (active) setLoading(false);
      }
    };
    void loadData();
    return () => {
      active = false;
    };
  }, [hasHydrated, staffUser, isDedicatedRole]);

  if (!hasHydrated || isDedicatedRole) {
    return (
      <div className="flex min-h-[60vh] items-center justify-center bg-[#F6F4F0] text-xs font-semibold text-[#7A6A58]">
        Đang chuyển hướng về trang chủ...
      </div>
    );
  }

  if (loading) {
    return (
      <div className="min-h-[60vh] flex flex-col items-center justify-center p-6 gap-3">
        <RefreshCw className="h-6 w-6 animate-spin text-ops-brand" />
        <p className="text-sm text-muted">Đang tải dữ liệu trang Nhân viên...</p>
      </div>
    );
  }

  const todayKey = formatIsoDate(new Date());
  const currentShift = shifts.find((s) => s.date === todayKey) || null;
  const nextShift = shifts.find((s) => s.date > todayKey) || null;

  const latestPayslip = payslips[0];
  const tipTotal = tips.reduce((sum, t) => sum + t.allocatedAmount, 0);

  // Thẻ tổng quan lịch làm việc đồng bộ style với CashierHomeView & WaiterHomePage
  const roleCard = (
    <section className="bg-white border border-sand-200 rounded-2xl p-5 md:p-6 shadow-warm">
      <div className="flex items-center justify-between gap-3 mb-4">
        <div>
          <h2 className="text-lg font-bold text-ink">Lịch làm việc tuần này</h2>
          <p className="text-sm text-muted">Tổng hợp ca đã phân và ca trống mở đăng ký</p>
        </div>
      </div>

      <div className="grid grid-cols-3 gap-3 text-center my-4">
        <div className="p-3 bg-neutral-50 rounded-xl border border-sand-200">
          <div className="ops-nums text-2xl font-black text-ink">
            {summary?.shiftsThisWeek ?? 0}
          </div>
          <div className="text-xs text-muted mt-0.5">Ca của bạn</div>
        </div>
        <div className="p-3 bg-sage-100 rounded-xl border border-sage-200">
          <div className="ops-nums text-2xl font-black text-sage-700">
            {summary?.openShiftsThisWeek ?? 0}
          </div>
          <div className="text-xs text-sage-700 font-medium mt-0.5">Ca trống</div>
        </div>
        <div className="p-3 bg-neutral-50 rounded-xl border border-sand-200">
          <div className="ops-nums text-2xl font-black text-muted">
            {summary?.hoursThisWeek ?? 0}h
          </div>
          <div className="text-xs text-muted mt-0.5">Tổng giờ</div>
        </div>
      </div>

      <Link
        href="/staff/schedule"
        className="w-full min-h-[48px] rounded-lg bg-ops-brand hover:bg-ops-brand-dark text-white font-bold text-sm flex items-center justify-center transition-colors shadow-xs active:scale-98"
      >
        Xem lịch ca &amp; đăng ký ca
      </Link>
    </section>
  );

  const extraSections = (
    <>
      <div className="hidden md:block">
        <QuickActions title="Thao tác nhanh" actions={STAFF_QUICK_ACTIONS} />
      </div>

      <SalaryLeaveGridSection
        t11Payslip={latestPayslip}
        t11TipTotal={tipTotal}
        leaveBalance={leaveBalance}
      />
    </>
  );

  return (
    <StaffHomeShell
      userName={staffUser?.fullName || 'Nhân viên'}
      roleChip={
        <span className="inline-block px-2.5 py-1 rounded bg-white border border-sand-200 text-xs font-bold text-ink shadow-xs">
          Nhân viên tổng hợp
        </span>
      }
      subtitle={<p className="ops-nums text-xs text-muted capitalize">{formatVietnameseToday()}</p>}
      shift={{
        title: 'Ca hôm nay',
        subtitle: currentShift ? `${currentShift.zone || 'Khu vực chung'}` : 'Hôm nay không có ca',
        startTime: currentShift ? currentShift.startTime : '—',
        endTime: currentShift ? currentShift.endTime : '—',
        area: currentShift?.zone || '—',
        nextShift: nextShift
          ? `${nextShift.date} · ${nextShift.startTime} – ${nextShift.endTime}`
          : 'Chưa có lịch',
      }}
      roleCard={roleCard}
      extraSections={extraSections}
    />
  );
}
