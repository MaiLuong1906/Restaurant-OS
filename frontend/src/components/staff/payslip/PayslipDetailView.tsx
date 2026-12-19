'use client';

import * as React from 'react';
import { Payslip } from '@/types';
import { formatVnd } from '@/lib/formatMoney';
import { ArrowLeft, Info } from 'lucide-react';

export interface PayslipDetailViewProps {
  payslip: Payslip;
  onBack: () => void;
}

export function PayslipDetailView({ payslip, onBack }: PayslipDetailViewProps) {
  const baseSalary = payslip.baseSalary || payslip.workedHours * payslip.hourlyRate;
  const tipAmount = payslip.tipAmount ?? 0;
  const incomeTotal = baseSalary + payslip.allowance + payslip.bonus + tipAmount;
  const bhxhAmount = payslip.bhxhAmount ?? 0;
  const penaltyDeductions = payslip.deductions ?? 0;
  const advanceAmount = payslip.advanceAmount ?? 0;
  const deductionTotal = bhxhAmount + penaltyDeductions + advanceAmount;

  return (
    <div className="space-y-4">
      <button
        type="button"
        onClick={onBack}
        className="inline-flex min-h-[48px] items-center gap-2 rounded-lg border border-[#E9E4DC] bg-white px-4 py-3 text-[#2B2118] font-semibold text-sm no-underline hover:bg-neutral-50 active:scale-98 transition-transform"
      >
        <ArrowLeft className="h-4 w-4" />
        <span>Phiếu lương</span>
      </button>

      <div className="flex items-center justify-between">
        <h1 className="text-xl font-bold text-[#2B2118]">
          Phiếu lương {payslip.monthLabel || payslip.month}
        </h1>
        <span
          className={`px-2.5 py-1 text-xs font-semibold rounded ${
            payslip.status === 'PROVISIONAL'
              ? 'bg-gray-100 text-[#7A6A58]'
              : 'bg-red-50 text-[#8C1D2C] border border-red-100'
          }`}
        >
          {payslip.status === 'PROVISIONAL' ? 'Tạm tính' : 'Đã chốt'}
        </span>
      </div>

      {/* Banner giải thích phiếu tạm tính */}
      {payslip.status === 'PROVISIONAL' && (
        <div className="p-3 bg-amber-50 border border-amber-200 text-amber-900 text-xs rounded-lg flex items-start gap-2">
          <Info className="w-4 h-4 text-amber-700 shrink-0 mt-0.5" />
          <div>
            <b>Phiếu tạm tính</b> — tính theo lịch ca đã xếp cả tháng ({payslip.workedHours} giờ ×{' '}
            {formatVnd(payslip.hourlyRate)}), chưa phải giờ làm thực tế. Số liệu sẽ thay đổi khi hết
            tháng.
          </div>
        </div>
      )}

      {/* Thẻ Thực nhận */}
      <div className="bg-white rounded-lg border border-[#E9E4DC] p-4 shadow-xs">
        <h2 className="text-xs font-semibold text-[#7A6A58] uppercase tracking-wider">
          Thực nhận
        </h2>
        <div className="text-3xl font-bold text-[#8C1D2C] mt-1 tabular-nums">
          {formatVnd(payslip.netSalary)}
        </div>
        <p className="text-xs text-[#7A6A58] mt-1">Đã trừ các khoản khấu trừ bên dưới</p>
      </div>

      {/* Thu nhập */}
      <div className="bg-white rounded-lg border border-[#E9E4DC] p-4 shadow-xs space-y-2 text-sm">
        <h2 className="text-xs font-semibold text-[#7A6A58] uppercase tracking-wider mb-2">
          Thu nhập
        </h2>
        <div className="flex justify-between py-1">
          <span className="text-[#7A6A58]">
            Lương theo giờ ({payslip.workedHours} giờ × {formatVnd(payslip.hourlyRate)})
          </span>
          <span className="font-semibold text-[#141210] tabular-nums">
            {formatVnd(baseSalary)}
          </span>
        </div>
        <div className="flex justify-between py-1 border-t border-[#F6F4F0]">
          <span className="text-[#7A6A58]">Phụ cấp</span>
          <span className="font-semibold text-[#141210] tabular-nums">
            {formatVnd(payslip.allowance)}
          </span>
        </div>
        <div className="flex justify-between py-1 border-t border-[#F6F4F0]">
          <span className="text-[#7A6A58]">Thưởng</span>
          <span className="font-semibold text-emerald-700 tabular-nums">
            {payslip.bonus > 0 ? `+${formatVnd(payslip.bonus)}` : formatVnd(0)}
          </span>
        </div>
        <div className="flex justify-between py-1 border-t border-[#F6F4F0]">
          <span className="text-[#7A6A58]">Tiền Tip (Quỹ thưởng)</span>
          <span className="font-semibold text-emerald-700 tabular-nums">
            {tipAmount > 0 ? `+${formatVnd(tipAmount)}` : formatVnd(0)}
          </span>
        </div>
        <div className="flex justify-between pt-2 border-t border-[#E9E4DC] font-bold text-[#2B2118]">
          <span>Tổng thu nhập</span>
          <span className="tabular-nums">{formatVnd(incomeTotal)}</span>
        </div>
      </div>

      {/* Khấu trừ */}
      <div className="bg-white rounded-lg border border-[#E9E4DC] p-4 shadow-xs space-y-2 text-sm">
        <h2 className="text-xs font-semibold text-[#7A6A58] uppercase tracking-wider mb-2">
          Khấu trừ
        </h2>
        <div className="flex justify-between py-1">
          <span className="text-[#7A6A58]">Bảo hiểm xã hội (8%)</span>
          <span className="font-semibold text-[#D14B3A] tabular-nums">
            -{formatVnd(bhxhAmount)}
          </span>
        </div>
        <div className="flex justify-between py-1 border-t border-[#F6F4F0]">
          <span className="text-[#7A6A58]">Trừ phạt / Đi trễ / Khấu trừ khác</span>
          <span className="font-semibold text-[#D14B3A] tabular-nums">
            -{formatVnd(penaltyDeductions)}
          </span>
        </div>
        <div className="flex justify-between py-1 border-t border-[#F6F4F0]">
          <span className="text-[#7A6A58]">Tạm ứng</span>
          <span className="font-semibold text-[#D14B3A] tabular-nums">
            -{formatVnd(advanceAmount)}
          </span>
        </div>
        <div className="flex justify-between pt-2 border-t border-[#E9E4DC] font-bold text-[#2B2118]">
          <span>Tổng khấu trừ</span>
          <span className="text-[#D14B3A] tabular-nums">-{formatVnd(deductionTotal)}</span>
        </div>
      </div>

      {/* Ghi chú điều chỉnh từ Quản lý */}
      {payslip.paymentNote && (
        <div className="bg-amber-50/70 rounded-lg border border-amber-200 p-4 shadow-xs space-y-1 text-sm">
          <h2 className="text-xs font-semibold text-amber-900 uppercase tracking-wider">
            Ghi chú từ Quản lý
          </h2>
          <p className="text-xs text-[#2B2118] whitespace-pre-line">{payslip.paymentNote}</p>
        </div>
      )}

      {/* Thanh toán */}
      <div className="bg-white rounded-lg border border-[#E9E4DC] p-4 shadow-xs space-y-2 text-sm">
        <h2 className="text-xs font-semibold text-[#7A6A58] uppercase tracking-wider mb-2">
          Thanh toán
        </h2>
        <div className="flex justify-between py-1">
          <span className="text-[#7A6A58]">Trạng thái</span>
          <span className="font-semibold text-[#141210]">
            {payslip.paymentStatus === 'PAID' ? 'Đã thanh toán' : 'Dự kiến thanh toán'}
          </span>
        </div>
        <div className="flex justify-between py-1 border-t border-[#F6F4F0]">
          <span className="text-[#7A6A58]">Ngày thanh toán</span>
          <span className="font-semibold text-[#141210]">
            {payslip.paymentDateLabel || '—'}
          </span>
        </div>
      </div>
    </div>
  );
}
