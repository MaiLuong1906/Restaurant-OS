'use client';

import * as React from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useAuthStore } from '@/stores/useAuthStore';
import { authService } from '@/lib/auth-service';
import {
  Calendar,
  ChevronRight,
  DollarSign,
  FileText,
  LogOut,
  Phone,
  Shield,
  User,
} from 'lucide-react';

const ROLE_LABELS: Record<string, string> = {
  OWNER: 'Chủ nhà hàng',
  MANAGER: 'Quản lý',
  CHEF: 'Đầu bếp',
  CASHIER: 'Thu ngân',
  WAITER: 'Phục vụ',
  STAFF: 'Nhân viên',
};

export default function PersonalPage() {
  const router = useRouter();
  const staffUser = useAuthStore((s) => s.staffUser);
  const [logoutModalOpen, setLogoutModalOpen] = React.useState(false);

  const displayName = staffUser?.fullName || 'Nhân viên';
  const displayRole = ROLE_LABELS[(staffUser?.role || '').toUpperCase()] || staffUser?.role || 'Nhân viên';
  const displayCode = staffUser?.id || '—';
  const displayPhone = staffUser?.phoneNumber || '—';

  const handleConfirmLogout = async () => {
    setLogoutModalOpen(false);
    await authService.logoutStaff();
    router.replace('/login');
  };

  return (
    <div className="min-h-screen bg-[#F6F4F0] text-[#141210] pb-24">
      <div className="max-w-xl mx-auto px-4 py-6 space-y-5">
        <h1 className="text-xl font-bold text-[#2B2118]">Cá nhân</h1>

        {/* Thông tin tài khoản (Read-only) */}
        <section className="rounded-2xl border border-[#E9E4DC] bg-white p-5 shadow-xs space-y-4">
          <div className="flex items-center gap-4">
            <div className="flex h-14 w-14 shrink-0 items-center justify-center rounded-2xl bg-[#F7E8EA] text-[#8C1D2C] font-bold text-xl">
              {displayName.charAt(0).toUpperCase()}
            </div>
            <div className="min-w-0">
              <h2 className="text-lg font-bold text-[#2B2118] truncate">{displayName}</h2>
              <span className="mt-1 inline-flex items-center gap-1 rounded-full bg-[#F6F4F0] border border-[#E9E4DC] px-2.5 py-0.5 text-xs font-semibold text-[#7A6A58]">
                <Shield className="h-3 w-3 text-[#8C1D2C]" />
                {displayRole}
              </span>
            </div>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-2 border-t border-[#E9E4DC] text-sm">
            <div className="flex items-center gap-2.5 rounded-xl bg-[#F6F4F0] px-3.5 py-2.5">
              <User className="h-4 w-4 text-[#7A6A58] shrink-0" />
              <div className="min-w-0">
                <p className="text-[11px] font-semibold uppercase tracking-wider text-[#7A6A58]">
                  Mã nhân viên
                </p>
                <p className="font-mono font-bold text-[#2B2118] truncate">{displayCode}</p>
              </div>
            </div>
            <div className="flex items-center gap-2.5 rounded-xl bg-[#F6F4F0] px-3.5 py-2.5">
              <Phone className="h-4 w-4 text-[#7A6A58] shrink-0" />
              <div className="min-w-0">
                <p className="text-[11px] font-semibold uppercase tracking-wider text-[#7A6A58]">
                  Số điện thoại
                </p>
                <p className="font-bold text-[#2B2118] truncate">{displayPhone}</p>
              </div>
            </div>
          </div>
        </section>

        {/* Tiện ích nhân viên */}
        <section className="rounded-2xl border border-[#E9E4DC] bg-white divide-y divide-[#E9E4DC] shadow-xs overflow-hidden">
          <Link
            href="/staff/schedule"
            className="flex items-center justify-between px-5 py-4 hover:bg-[#F6F4F0]/60 transition-colors"
          >
            <span className="flex items-center gap-3 text-sm font-semibold text-[#2B2118]">
              <Calendar className="h-4 w-4 text-[#8C1D2C]" />
              Lịch ca
            </span>
            <ChevronRight className="h-4 w-4 text-[#7A6A58]" />
          </Link>

          <Link
            href="/staff/leave"
            className="flex items-center justify-between px-5 py-4 hover:bg-[#F6F4F0]/60 transition-colors"
          >
            <span className="flex items-center gap-3 text-sm font-semibold text-[#2B2118]">
              <FileText className="h-4 w-4 text-[#8C1D2C]" />
              Đơn xin nghỉ
            </span>
            <ChevronRight className="h-4 w-4 text-[#7A6A58]" />
          </Link>

          <Link
            href="/staff/payslip"
            className="flex items-center justify-between px-5 py-4 hover:bg-[#F6F4F0]/60 transition-colors"
          >
            <span className="flex items-center gap-3 text-sm font-semibold text-[#2B2118]">
              <DollarSign className="h-4 w-4 text-[#8C1D2C]" />
              Phiếu lương &amp; Tip
            </span>
            <ChevronRight className="h-4 w-4 text-[#7A6A58]" />
          </Link>
        </section>

        {/* Đăng xuất */}
        <button
          type="button"
          onClick={() => setLogoutModalOpen(true)}
          className="flex w-full min-h-[48px] cursor-pointer items-center justify-center gap-2 rounded-xl border border-[#E9E4DC] bg-white px-4 py-3 text-sm font-bold text-[#D14B3A] shadow-xs transition-colors hover:bg-[#FDEAE6]"
        >
          <LogOut className="h-4 w-4" />
          <span>Đăng xuất</span>
        </button>
      </div>

      {/* Modal xác nhận đăng xuất */}
      {logoutModalOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4">
          <div className="w-full max-w-sm rounded-2xl border border-[#E9E4DC] bg-white p-6 shadow-xl space-y-5">
            <h2 className="text-base font-bold text-[#2B2118]">Xác nhận đăng xuất?</h2>
            <div className="flex gap-2.5">
              <button
                type="button"
                onClick={() => setLogoutModalOpen(false)}
                className="flex-1 min-h-[44px] cursor-pointer rounded-lg border border-[#E9E4DC] bg-white text-sm font-semibold text-[#2B2118] hover:bg-[#F6F4F0]"
              >
                Hủy
              </button>
              <button
                type="button"
                onClick={handleConfirmLogout}
                className="flex-1 min-h-[44px] cursor-pointer rounded-lg bg-[#8C1D2C] text-sm font-bold text-white hover:bg-[#6F1623]"
              >
                Đăng xuất
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
