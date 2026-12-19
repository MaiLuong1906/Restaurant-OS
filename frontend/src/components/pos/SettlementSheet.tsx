'use client';

import * as React from 'react';
import {
  CheckCircle2,
  Copy,
  CreditCard,
  Loader2,
  Lock,
  LockOpen,
  Maximize2,
  Printer,
  QrCode,
  ShieldCheck,
  Tag,
  Wallet,
  X,
} from 'lucide-react';
import { CashierTable, DiscountRule, PaymentMethodType } from '@/types';
import { useRouter } from 'next/navigation';
import {
  PRESET_DISCOUNTS,
  computeTableDepositSummary,
  usePosStore,
} from '@/stores/usePosStore';
import { useAuthStore } from '@/stores/useAuthStore';
import { getDiscountCeiling } from '@/lib/rbac';
import { authService } from '@/lib/auth-service';
import { fetchApi } from '@/lib/api-client';
import { toast } from '@/stores/useToastStore';
import { formatVND } from '@/lib/utils';

interface PosVietQrPreviewResponse {
  orderId: string;
  orderCode: string;
  tableId: string;
  tableNumber: string;
  subtotal: number;
  discountAmount: number;
  finalAmount: number;
  vietQrUrl: string | null;
  bankId: string;
  accountNo: string;
  accountName: string;
  transferContent: string;
}

interface SettlementSheetProps {
  open: boolean;
  onClose: () => void;
  table: CashierTable;
  onLockTable: (tableId: string) => void;
  onUnlockTable: (tableId: string) => void;
  onApplyDiscount: (tableId: string, rule: DiscountRule) => void;
  onPrintEscPos: (tableId: string, method: PaymentMethodType, cashReceived?: number) => void;
  onTriggerCashDrawer: (reason: string) => void;
  onConfirmSettlement: (params: {
    tableId: string;
    method: PaymentMethodType;
    cashReceived: number;
    printEscPos: boolean;
    openCashDrawer: boolean;
    managerApprovalToken?: string;
  }) => Promise<boolean> | void;
}

const COMPACT_DISCOUNTS: { id: string; shortLabel: string; rule: DiscountRule }[] = [
  { id: 'd_none', shortLabel: 'Không', rule: PRESET_DISCOUNTS[0] },
  { id: 'd_5pct', shortLabel: '5%', rule: PRESET_DISCOUNTS[1] },
  { id: 'd_10pct', shortLabel: '10%', rule: PRESET_DISCOUNTS[2] },
  { id: 'd_15pct', shortLabel: '15%', rule: PRESET_DISCOUNTS[3] },
];

export function SettlementSheet({
  open,
  onClose,
  table,
  onLockTable,
  onUnlockTable,
  onApplyDiscount,
  onPrintEscPos,
  onConfirmSettlement,
}: SettlementSheetProps) {
  const [method, setMethod] = React.useState<PaymentMethodType>('CASH');
  const [cashInput, setCashInput] = React.useState<string>('');
  const [autoPrintEscPos, setAutoPrintEscPos] = React.useState(true);
  const [qrZoomOpen, setQrZoomOpen] = React.useState(false);
  const [isSubmitting, setIsSubmitting] = React.useState(false);

  // Chiết khấu tùy chỉnh (ẩn mặc định, chỉ mở khi bấm "Khác") & duyệt PIN Quản lý
  const [showCustomDiscount, setShowCustomDiscount] = React.useState(false);
  const [customType, setCustomType] = React.useState<'PERCENT' | 'FIXED'>('PERCENT');
  const [customValue, setCustomValue] = React.useState<string>('');
  const [customReason, setCustomReason] = React.useState<string>('');
  const [managerPin, setManagerPin] = React.useState('');
  const [pinLoading, setPinLoading] = React.useState(false);
  const [pinError, setPinError] = React.useState<string | null>(null);
  const [managerApproval, setManagerApproval] = React.useState<{
    token: string;
    approverName: string;
    approvedForAmount: number;
  } | null>(null);

  // VietQR động từ Backend
  const [vietQrData, setVietQrData] = React.useState<PosVietQrPreviewResponse | null>(null);
  const [vietQrLoading, setVietQrLoading] = React.useState(false);
  const [vietQrError, setVietQrError] = React.useState<string | null>(null);

  const router = useRouter();
  const staffUser = useAuthStore((s) => s.staffUser);
  const backendShift = usePosStore((s) => s.backendShift);
  const shiftInitialized = usePosStore((s) => s.shiftInitialized);
  const isCashBlockedByShiftGuard =
    method === 'CASH' && shiftInitialized && backendShift?.status !== 'OPEN';
  const discountCeiling = getDiscountCeiling(staffUser?.role ?? 'CASHIER');

  const {
    subtotal,
    depositAmount,
    depositApplied,
    payable,
    depositRefund,
  } = computeTableDepositSummary(table);
  const hasReservationDeposit = depositAmount > 0;

  const currentDiscountPercent =
    subtotal > 0 && table.discountAmount > 0
      ? Math.ceil((table.discountAmount * 100) / subtotal)
      : 0;
  const needsManagerApproval =
    table.discountAmount > 0 && currentDiscountPercent > discountCeiling;
  const isApprovalValid =
    Boolean(managerApproval) && managerApproval?.approvedForAmount === table.discountAmount;

  React.useEffect(() => {
    if (open) {
      setCashInput(String(payable));
    }
  }, [open, payable]);

  React.useEffect(() => {
    if (managerApproval && managerApproval.approvedForAmount !== table.discountAmount) {
      setManagerApproval(null);
    }
  }, [table.discountAmount, managerApproval]);

  const fetchVietQr = React.useCallback(async () => {
    if (!table.activeOrderId) {
      setVietQrData(null);
      setVietQrError('Chưa có mã đơn hàng để tạo VietQR.');
      return;
    }
    setVietQrLoading(true);
    setVietQrError(null);
    try {
      const data = await fetchApi<PosVietQrPreviewResponse>(
        `/pos/orders/${table.activeOrderId}/vietqr?discountAmount=${table.discountAmount}`,
      );
      setVietQrData(data);
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Không thể tạo mã VietQR.';
      setVietQrError(msg);
      setVietQrData(null);
    } finally {
      setVietQrLoading(false);
    }
  }, [table.activeOrderId, table.discountAmount]);

  React.useEffect(() => {
    if (open && method === 'VIETQR') {
      void fetchVietQr();
    }
  }, [open, method, fetchVietQr]);

  if (!open) return null;

  const cashReceivedNum = Math.max(0, Math.round(Number(cashInput.replace(/[^0-9]/g, '')) || 0));
  const changeAmount = cashReceivedNum - payable;

  const quickCashNotes = [
    payable,
    Math.ceil(payable / 100000) * 100000,
    Math.ceil(payable / 500000) * 500000,
    1000000,
  ].filter((v, idx, arr) => v >= payable && arr.indexOf(v) === idx);

  const handleApplyCustomDiscount = () => {
    const rawNum = Math.round(Number(customValue.replace(/[^0-9]/g, '')) || 0);
    if (rawNum <= 0) {
      toast.warning('Vui lòng nhập mức chiết khấu lớn hơn 0.');
      return;
    }
    if (customType === 'PERCENT' && rawNum > 100) {
      toast.warning('Phần trăm chiết khấu tối đa là 100%.');
      return;
    }
    if (customType === 'FIXED' && rawNum > subtotal) {
      toast.warning('Số tiền giảm không được vượt quá tạm tính.');
      return;
    }
    const labelSuffix = customReason.trim() ? ` — ${customReason.trim()}` : '';
    const label =
      customType === 'PERCENT'
        ? `Giảm ${rawNum}%${labelSuffix}`
        : `Giảm ${formatVND(rawNum)}${labelSuffix}`;

    onApplyDiscount(table.id, {
      id: `custom_${Date.now()}`,
      code: 'CUSTOM',
      label,
      type: customType,
      value: rawNum,
    });
  };

  const handleVerifyManagerPin = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!/^\d{4,6}$/.test(managerPin.trim())) {
      setPinError('Mã PIN Quản lý gồm 4–6 chữ số.');
      return;
    }
    setPinLoading(true);
    setPinError(null);
    try {
      const res = await authService.verifyManagerPin({
        pin: managerPin.trim(),
        requiredPermission: 'POS:DISCOUNT_OVERRIDE:APPROVE',
        requestedDiscountPercent: currentDiscountPercent,
      });
      setManagerApproval({
        token: res.approvalToken,
        approverName: res.approverName,
        approvedForAmount: table.discountAmount,
      });
      setManagerPin('');
      toast.success(`Đã duyệt chiết khấu bởi ${res.approverName}.`);
    } catch (err) {
      setPinError(err instanceof Error ? err.message : 'Mã PIN không hợp lệ hoặc không đủ thẩm quyền.');
    } finally {
      setPinLoading(false);
    }
  };

  const handleCopy = async (text: string, label: string) => {
    try {
      await navigator.clipboard.writeText(text);
      toast.success(`Đã sao chép ${label}.`);
    } catch {
      toast.error(`Không thể sao chép ${label}.`);
    }
  };

  const isPresetMatched = COMPACT_DISCOUNTS.some(
    (item) =>
      (item.rule.value === 0 && table.discountAmount === 0) ||
      (item.rule.value > 0 && table.discountLabel === item.rule.label),
  );

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-ink/50 p-4">
      <div className="flex max-h-[92vh] w-full max-w-4xl flex-col overflow-hidden rounded-2xl border border-sand-200 bg-white shadow-warm-lg">
        {/* Header gọn — gộp luôn nút Khóa/Mở khóa bàn */}
        <div className="flex items-center justify-between gap-3 border-b border-sand-200 bg-cream px-5 py-3.5">
          <div className="flex items-center gap-2.5 min-w-0">
            <h2 className="text-lg font-extrabold text-ink truncate">
              Thanh Toán — Bàn {table.label}
            </h2>
            <button
              type="button"
              onClick={() =>
                table.status === 'LOCKED' ? onUnlockTable(table.id) : onLockTable(table.id)
              }
              className={`inline-flex shrink-0 cursor-pointer items-center gap-1 rounded-full border px-2.5 py-1 text-[11px] font-bold transition-colors ${
                table.status === 'LOCKED'
                  ? 'border-primary-200 bg-primary-50 text-primary-600 hover:bg-primary-100'
                  : 'border-sand-300 bg-white text-muted hover:text-ink'
              }`}
              title={table.status === 'LOCKED' ? 'Bấm để mở khóa bàn' : 'Bấm để khóa bàn'}
            >
              {table.status === 'LOCKED' ? (
                <>
                  <Lock className="h-3 w-3" />
                  <span>Đã khóa</span>
                </>
              ) : (
                <>
                  <LockOpen className="h-3 w-3" />
                  <span>Chưa khóa</span>
                </>
              )}
            </button>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="flex h-9 w-9 shrink-0 cursor-pointer items-center justify-center rounded-lg border border-sand-300 bg-white text-ink hover:bg-cream-dark"
            aria-label="Đóng"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {/* Body 2 cột thoáng gọn, vừa khít 1 màn hình */}
        <div className="grid flex-1 grid-cols-1 gap-5 overflow-y-auto p-5 lg:grid-cols-12">
          {/* Cột trái: Phương thức thanh toán + Chiết khấu gọn */}
          <div className="flex flex-col gap-4 lg:col-span-7">
            {/* 1. Chọn phương thức thanh toán */}
            <div>
              <p className="mb-2 text-xs font-bold uppercase tracking-wider text-muted">
                Phương thức thanh toán
              </p>
              <div className="grid grid-cols-3 gap-2">
                {(
                  [
                    { id: 'CASH', label: 'Tiền mặt', icon: Wallet },
                    { id: 'VIETQR', label: 'VietQR', icon: QrCode },
                    { id: 'CARD', label: 'Thẻ', icon: CreditCard },
                  ] as const
                ).map((item) => {
                  const Icon = item.icon;
                  const active = method === item.id;
                  return (
                    <button
                      key={item.id}
                      type="button"
                      onClick={() => setMethod(item.id)}
                      className={`flex min-h-12 cursor-pointer items-center justify-center gap-2 rounded-xl border px-3 text-xs font-bold transition-all ${
                        active
                          ? 'border-2 border-primary-500 bg-primary-50/40 text-primary-600 shadow-warm-sm'
                          : 'border-sand-300 bg-white text-ink hover:bg-cream'
                      }`}
                    >
                      <Icon className="h-4 w-4 shrink-0" />
                      <span>{item.label}</span>
                    </button>
                  );
                })}
              </div>
            </div>

            {/* 2. Chi tiết theo phương thức */}
            {method === 'CASH' ? (
              <div className="rounded-xl border border-sand-200 bg-cream/50 p-4 space-y-3">
                <div className="flex items-center justify-between">
                  <label htmlFor="cash-input" className="text-xs font-bold text-ink">
                    Tiền mặt khách đưa
                  </label>
                  <span className="ops-nums text-xs font-bold text-primary-500">
                    Cần thu: {formatVND(payable)}
                  </span>
                </div>
                <input
                  id="cash-input"
                  type="text"
                  inputMode="numeric"
                  value={cashInput}
                  onChange={(e) => setCashInput(e.target.value)}
                  className="ops-nums h-12 w-full rounded-xl border border-sand-300 bg-white px-4 text-right text-lg font-extrabold text-ink outline-none focus:border-primary-500"
                />
                <div className="flex flex-wrap gap-2">
                  {quickCashNotes.map((amt) => (
                    <button
                      key={amt}
                      type="button"
                      onClick={() => setCashInput(String(amt))}
                      className="ops-nums min-h-9 cursor-pointer rounded-lg border border-sand-300 bg-white px-3 text-xs font-bold text-ink hover:bg-cream-dark"
                    >
                      {formatVND(amt)}
                    </button>
                  ))}
                </div>
                <div className="flex items-center justify-between border-t border-sand-200 pt-2.5 text-sm">
                  <span className="font-semibold text-muted">
                    {changeAmount >= 0 ? 'Tiền thừa trả khách:' : 'Còn thiếu:'}
                  </span>
                  <span
                    className={`ops-nums text-lg font-extrabold ${
                      changeAmount >= 0 ? 'text-sage-700' : 'text-danger-600'
                    }`}
                  >
                    {formatVND(Math.abs(changeAmount))}
                  </span>
                </div>
              </div>
            ) : method === 'VIETQR' ? (
              <div className="rounded-xl border border-sand-200 bg-cream/50 p-4">
                {vietQrLoading ? (
                  <div className="flex items-center justify-center gap-2 py-8 text-xs font-semibold text-muted">
                    <Loader2 className="h-5 w-5 animate-spin text-primary-500" />
                    <span>Đang tạo mã VietQR...</span>
                  </div>
                ) : vietQrError ? (
                  <div className="flex flex-col items-center gap-2 py-4 text-center">
                    <p className="text-xs font-semibold text-danger-600">{vietQrError}</p>
                    <button
                      type="button"
                      onClick={() => void fetchVietQr()}
                      className="cursor-pointer rounded-lg border border-sand-300 bg-white px-3 py-1.5 text-xs font-bold text-ink hover:bg-cream"
                    >
                      Thử lại
                    </button>
                  </div>
                ) : vietQrData?.vietQrUrl ? (
                  <div className="flex flex-col items-center gap-4 sm:flex-row">
                    <div className="flex shrink-0 flex-col items-center gap-2">
                      <button
                        type="button"
                        onClick={() => setQrZoomOpen(true)}
                        title="Bấm để phóng to mã VietQR"
                        className="group relative cursor-pointer rounded-xl border border-sand-300 bg-white p-2 shadow-2xs transition-transform hover:scale-[1.02]"
                      >
                        {/* eslint-disable-next-line @next/next/no-img-element */}
                        <img
                          src={vietQrData.vietQrUrl}
                          alt={`Mã VietQR thanh toán ${formatVND(vietQrData.finalAmount)}`}
                          className="h-40 w-40 rounded-lg object-contain"
                        />
                        <span className="absolute right-2 top-2 inline-flex h-7 w-7 items-center justify-center rounded-lg bg-ink/75 text-white opacity-90 shadow-xs transition-opacity group-hover:opacity-100">
                          <Maximize2 className="h-3.5 w-3.5" />
                        </span>
                      </button>
                      <button
                        type="button"
                        onClick={() => setQrZoomOpen(true)}
                        className="inline-flex cursor-pointer items-center gap-1.5 rounded-lg border border-sand-300 bg-white px-3 py-1.5 text-xs font-bold text-primary-600 transition-colors hover:bg-primary-50"
                      >
                        <Maximize2 className="h-3.5 w-3.5" />
                        <span>Phóng to mã QR</span>
                      </button>
                    </div>
                    <div className="flex-1 space-y-2 text-xs w-full">
                      <p className="text-sm font-extrabold text-ink">
                        VietQR — {formatVND(vietQrData.finalAmount)}
                      </p>
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-muted">Ngân hàng:</span>
                        <span className="font-bold text-ink text-right">
                          {vietQrData.bankId} • {vietQrData.accountName}
                        </span>
                      </div>
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-muted">STK:</span>
                        <button
                          type="button"
                          onClick={() => void handleCopy(vietQrData.accountNo, 'số tài khoản')}
                          className="ops-nums inline-flex cursor-pointer items-center gap-1 rounded-md border border-sand-300 bg-white px-2 py-1 font-mono font-bold text-primary-600 hover:bg-cream"
                        >
                          <span>{vietQrData.accountNo}</span>
                          <Copy className="h-3 w-3" />
                        </button>
                      </div>
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-muted">Nội dung:</span>
                        <button
                          type="button"
                          onClick={() =>
                            void handleCopy(vietQrData.transferContent, 'nội dung chuyển khoản')
                          }
                          className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-sand-300 bg-white px-2 py-1 font-mono font-bold text-ink hover:bg-cream"
                        >
                          <span>{vietQrData.transferContent}</span>
                          <Copy className="h-3 w-3 text-primary-600" />
                        </button>
                      </div>
                    </div>
                  </div>
                ) : (
                  <p className="py-4 text-center text-xs font-semibold text-muted">
                    Hóa đơn 0 ₫ — không cần quét mã VietQR.
                  </p>
                )}
              </div>
            ) : (
              <div className="rounded-xl border border-sand-200 bg-cream/50 p-4 text-sm font-bold text-ink flex items-center justify-between">
                <span>Thanh toán thẻ</span>
                <span className="ops-nums text-primary-600">{formatVND(payable)}</span>
              </div>
            )}

            {/* 3. Chiết khấu gọn 1 hàng */}
            <div className="rounded-xl border border-sand-200 bg-cream/40 p-3.5 space-y-3">
              <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-1.5">
                  <Tag className="h-3.5 w-3.5 text-primary-500" />
                  <span className="text-xs font-bold text-ink">Chiết khấu</span>
                </div>
                <span className="rounded bg-sand-200 px-2 py-0.5 text-[10px] font-bold text-brown-700">
                  Hạn mức: {discountCeiling}%
                </span>
              </div>

              <div className="grid grid-cols-5 gap-1.5">
                {COMPACT_DISCOUNTS.map(({ id, shortLabel, rule }) => {
                  const isSelected =
                    !showCustomDiscount &&
                    ((rule.value === 0 && table.discountAmount === 0) ||
                      (rule.value > 0 && table.discountLabel === rule.label));
                  return (
                    <button
                      key={id}
                      type="button"
                      onClick={() => {
                        setShowCustomDiscount(false);
                        onApplyDiscount(table.id, rule);
                      }}
                      className={`min-h-10 cursor-pointer whitespace-nowrap rounded-lg border px-2 text-xs font-bold transition-colors ${
                        isSelected
                          ? 'border-primary-500 bg-primary-500 text-white'
                          : 'border-sand-300 bg-white text-ink hover:bg-cream'
                      }`}
                    >
                      {shortLabel}
                    </button>
                  );
                })}
                <button
                  type="button"
                  onClick={() => setShowCustomDiscount((v) => !v)}
                  className={`min-h-10 cursor-pointer whitespace-nowrap rounded-lg border px-2 text-xs font-bold transition-colors ${
                    showCustomDiscount || (table.discountAmount > 0 && !isPresetMatched)
                      ? 'border-primary-500 bg-primary-500 text-white'
                      : 'border-sand-300 bg-white text-ink hover:bg-cream'
                  }`}
                >
                  Khác
                </button>
              </div>

              {/* Chỉ hiện form nhập tùy chỉnh khi bấm "Khác" */}
              {showCustomDiscount && (
                <div className="flex flex-wrap items-center gap-2 pt-1">
                  <div className="flex shrink-0 rounded-lg border border-sand-300 bg-white p-0.5">
                    <button
                      type="button"
                      onClick={() => setCustomType('PERCENT')}
                      className={`cursor-pointer rounded-md px-2.5 py-1.5 text-xs font-bold ${
                        customType === 'PERCENT' ? 'bg-primary-500 text-white' : 'text-ink'
                      }`}
                    >
                      %
                    </button>
                    <button
                      type="button"
                      onClick={() => setCustomType('FIXED')}
                      className={`cursor-pointer rounded-md px-2.5 py-1.5 text-xs font-bold ${
                        customType === 'FIXED' ? 'bg-primary-500 text-white' : 'text-ink'
                      }`}
                    >
                      VND
                    </button>
                  </div>
                  <input
                    type="text"
                    inputMode="numeric"
                    value={customValue}
                    onChange={(e) => setCustomValue(e.target.value)}
                    placeholder={customType === 'PERCENT' ? 'VD: 5' : 'VD: 30000'}
                    className="ops-nums h-10 w-24 rounded-lg border border-sand-300 bg-white px-3 text-xs font-bold text-ink outline-none focus:border-primary-500"
                  />
                  <input
                    type="text"
                    value={customReason}
                    onChange={(e) => setCustomReason(e.target.value)}
                    placeholder="Lý do (tùy chọn)"
                    className="h-10 min-w-[120px] flex-1 rounded-lg border border-sand-300 bg-white px-3 text-xs text-ink outline-none focus:border-primary-500"
                  />
                  <button
                    type="button"
                    onClick={handleApplyCustomDiscount}
                    className="h-10 shrink-0 cursor-pointer whitespace-nowrap rounded-lg bg-ink px-3.5 text-xs font-bold text-white hover:bg-ink/90"
                  >
                    Áp dụng
                  </button>
                </div>
              )}

              {/* Chỉ hiện xác thực PIN Quản lý khi vượt hạn mức */}
              {needsManagerApproval && (
                <div className="rounded-lg border border-amber-300 bg-amber-50/90 p-2.5 space-y-2">
                  <div className="flex items-center gap-1.5 text-xs font-bold text-amber-900">
                    <ShieldCheck className="h-4 w-4 shrink-0 text-amber-700" />
                    {isApprovalValid ? (
                      <span className="text-sage-700">
                        Đã duyệt bởi {managerApproval?.approverName}
                      </span>
                    ) : (
                      <span>
                        Giảm {currentDiscountPercent}% vượt hạn mức {discountCeiling}% — nhập PIN Quản lý
                      </span>
                    )}
                  </div>

                  {!isApprovalValid && (
                    <form onSubmit={handleVerifyManagerPin} className="flex items-center gap-2">
                      <input
                        type="password"
                        inputMode="numeric"
                        maxLength={6}
                        value={managerPin}
                        onChange={(e) => {
                          setManagerPin(e.target.value.replace(/\D/g, ''));
                          if (pinError) setPinError(null);
                        }}
                        placeholder="Mã PIN Quản lý (4–6 số)"
                        className="h-9 flex-1 rounded-lg border border-sand-300 bg-white px-3 text-xs font-bold tracking-widest text-ink outline-none focus:border-primary-500"
                      />
                      <button
                        type="submit"
                        disabled={pinLoading}
                        className="h-9 shrink-0 cursor-pointer whitespace-nowrap rounded-lg bg-primary-500 px-3 text-xs font-bold text-white hover:bg-primary-600 disabled:opacity-50"
                      >
                        {pinLoading ? 'Đang kiểm tra...' : 'Duyệt PIN'}
                      </button>
                    </form>
                  )}
                  {pinError && (
                    <p className="text-xs font-semibold text-danger-600">{pinError}</p>
                  )}
                </div>
              )}
            </div>
          </div>

          {/* Cột phải: Phiếu Tính Tiền */}
          <div className="flex flex-col justify-between rounded-2xl border border-sand-300 bg-cream p-5 lg:col-span-5">
            <div>
              <div className="border-b border-dashed border-sand-400 pb-3 text-center">
                <p className="text-[11px] font-bold uppercase tracking-widest text-muted">
                  PHIẾU THANH TOÁN
                </p>
                <h3 className="mt-0.5 text-base font-extrabold text-ink">NHÀ HÀNG PHỐ CỔ</h3>
                <p className="text-[11px] text-muted">
                  Bàn {table.label} • {table.area} • {staffUser?.fullName || 'Thu ngân'}
                </p>
              </div>

              {/* Danh sách món */}
              <div className="my-3 max-h-44 divide-y divide-dashed divide-sand-300 overflow-y-auto text-xs">
                {table.items.map((it) => {
                  const isRejected = it.status === 'REJECTED';
                  return (
                    <div
                      key={it.id}
                      className={`flex items-baseline justify-between gap-2 py-2 ${
                        isRejected ? 'opacity-65' : ''
                      }`}
                    >
                      <div className="min-w-0">
                        <span
                          className={`font-bold ${
                            isRejected ? 'text-muted line-through' : 'text-ink'
                          }`}
                        >
                          {it.name}
                        </span>
                        <span className="ops-nums ml-1 text-muted">×{it.qty}</span>
                        {isRejected ? (
                          <span className="ml-1.5 rounded bg-kds-overdue-bg px-1.5 py-0.5 text-[10px] font-bold text-danger-600">
                            Đã hủy
                          </span>
                        ) : null}
                      </div>
                      <span
                        className={`ops-nums shrink-0 font-bold ${
                          isRejected ? 'text-muted line-through' : 'text-ink'
                        }`}
                      >
                        {isRejected ? '0 ₫' : formatVND(it.qty * it.unitPrice)}
                      </span>
                    </div>
                  );
                })}
              </div>

              {/* Tổng tiền */}
              <div className="space-y-2 border-t border-dashed border-sand-400 pt-3 text-xs">
                <div className="flex justify-between">
                  <span className="text-muted">Tạm tính:</span>
                  <span className="ops-nums font-bold text-ink">{formatVND(subtotal)}</span>
                </div>
                <div className="flex justify-between">
                  <span className="text-muted">Thuế VAT:</span>
                  <span className="font-semibold text-muted">Đã bao gồm</span>
                </div>
                {table.discountAmount > 0 ? (
                  <div className="flex justify-between text-sage-700">
                    <span className="truncate pr-2">Chiết khấu ({table.discountLabel ?? 'KM'}):</span>
                    <span className="ops-nums shrink-0 font-bold">
                      -{formatVND(table.discountAmount)}
                    </span>
                  </div>
                ) : null}
                {hasReservationDeposit ? (
                  <>
                    <div className="flex justify-between text-primary-600">
                      <span>Tiền cọc đã đóng:</span>
                      <span className="ops-nums font-bold">{formatVND(depositAmount)}</span>
                    </div>
                    <div className="flex justify-between text-sage-700">
                      <span>Khấu trừ tiền cọc:</span>
                      <span className="ops-nums font-bold">-{formatVND(depositApplied)}</span>
                    </div>
                  </>
                ) : null}

                <div className="flex items-baseline justify-between gap-2 border-t border-sand-400 pt-2.5">
                  <span className="text-xs font-extrabold uppercase text-ink whitespace-nowrap">
                    Cần thanh toán:
                  </span>
                  <span className="ops-nums text-2xl font-extrabold text-primary-500 whitespace-nowrap">
                    {formatVND(payable)}
                  </span>
                </div>

                {depositRefund > 0 ? (
                  <div className="flex items-center justify-between gap-2 rounded-lg border border-emerald-300 bg-emerald-50 px-3 py-2 text-xs font-bold text-emerald-900">
                    <span>Hoàn lại tiền cọc thừa:</span>
                    <span className="ops-nums text-sm text-emerald-700">
                      {formatVND(depositRefund)}
                    </span>
                  </div>
                ) : null}
              </div>
            </div>

            <div className="mt-5 space-y-3">
              {/* Cảnh báo Shift Guard khi chưa mở ca thu ngân mà chọn Tiền mặt */}
              {isCashBlockedByShiftGuard && (
                <div className="flex flex-col gap-2 rounded-xl border border-danger-200 bg-kds-overdue-bg p-3 text-xs text-danger-700">
                  <p className="font-bold">
                    Chưa mở ca thu ngân — thanh toán tiền mặt đang bị khóa để chống thất thoát két.
                  </p>
                  <div className="flex flex-wrap items-center gap-2">
                    <button
                      type="button"
                      onClick={() => {
                        onClose();
                        router.push('/pos/shift');
                      }}
                      className="cursor-pointer rounded-lg bg-danger-600 px-3 py-1.5 text-xs font-bold text-white hover:bg-danger-700"
                    >
                      Mở ca ngay
                    </button>
                    <button
                      type="button"
                      onClick={() => setMethod('VIETQR')}
                      className="cursor-pointer rounded-lg border border-danger-300 bg-white px-3 py-1.5 text-xs font-bold text-danger-700 hover:bg-danger-50"
                    >
                      Chuyển sang VietQR
                    </button>
                  </div>
                </div>
              )}

              {/* Dòng In hóa đơn gọn */}
              <div className="flex items-center justify-between rounded-lg border border-sand-200 bg-white px-3 py-2 text-xs">
                <label className="flex cursor-pointer items-center gap-2 font-semibold text-ink">
                  <input
                    type="checkbox"
                    checked={autoPrintEscPos}
                    onChange={(e) => setAutoPrintEscPos(e.target.checked)}
                    className="h-4 w-4 accent-[#8C1D2C]"
                  />
                  <span>In hóa đơn</span>
                </label>
                <button
                  type="button"
                  onClick={() => onPrintEscPos(table.id, method, cashReceivedNum)}
                  className="inline-flex cursor-pointer items-center gap-1 font-bold text-primary-600 hover:underline"
                >
                  <Printer className="h-3.5 w-3.5" />
                  <span>In thử</span>
                </button>
              </div>

              <button
                type="button"
                disabled={isSubmitting || isCashBlockedByShiftGuard}
                onClick={async () => {
                  if (isCashBlockedByShiftGuard) {
                    toast.warning('Chưa mở ca thu ngân — vui lòng mở ca trước khi thu tiền mặt.');
                    return;
                  }
                  if (needsManagerApproval && !isApprovalValid) {
                    toast.warning('Vui lòng nhập mã PIN Quản lý để duyệt chiết khấu vượt hạn mức.');
                    return;
                  }
                  setIsSubmitting(true);
                  try {
                    const result = await onConfirmSettlement({
                      tableId: table.id,
                      method,
                      cashReceived: cashReceivedNum,
                      printEscPos: autoPrintEscPos,
                      openCashDrawer: false,
                      managerApprovalToken: isApprovalValid ? managerApproval?.token : undefined,
                    });
                    if (result !== false) {
                      onClose();
                    }
                  } finally {
                    setIsSubmitting(false);
                  }
                }}
                className="flex min-h-12 w-full cursor-pointer items-center justify-center gap-2 whitespace-nowrap rounded-xl bg-primary-500 px-4 py-3 text-sm font-bold text-white shadow-warm transition-colors hover:bg-primary-600 disabled:cursor-not-allowed disabled:opacity-50"
              >
                <CheckCircle2 className="h-4 w-4 shrink-0" />
                <span>
                  {isSubmitting
                    ? 'Đang xác nhận...'
                    : depositRefund > 0
                    ? `Hoàn tất & Hoàn cọc (${formatVND(depositRefund)})`
                    : `Hoàn tất thanh toán (${formatVND(payable)})`}
                </span>
              </button>
            </div>
          </div>
        </div>
      </div>

      {/* Modal phóng to mã VietQR cho khách quét */}
      {qrZoomOpen && vietQrData?.vietQrUrl && (
        <div
          className="fixed inset-0 z-60 flex items-center justify-center bg-ink/75 p-4 backdrop-blur-xs"
          onClick={() => setQrZoomOpen(false)}
        >
          <div
            className="flex w-full max-w-md flex-col items-center gap-4 rounded-2xl border border-sand-200 bg-white p-6 shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex w-full items-center justify-between border-b border-sand-200 pb-3">
              <div>
                <h3 className="text-base font-extrabold text-ink">
                  Quét mã VietQR — {table.label}
                </h3>
                <p className="ops-nums text-lg font-black text-primary-600">
                  {formatVND(vietQrData.finalAmount)}
                </p>
              </div>
              <button
                type="button"
                onClick={() => setQrZoomOpen(false)}
                className="flex h-9 w-9 cursor-pointer items-center justify-center rounded-lg border border-sand-300 bg-white text-ink hover:bg-sand-100"
                aria-label="Đóng phóng to QR"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div className="rounded-2xl border border-sand-200 bg-white p-3 shadow-sm">
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img
                src={vietQrData.vietQrUrl}
                alt={`Mã VietQR thanh toán ${formatVND(vietQrData.finalAmount)}`}
                className="h-72 w-72 rounded-xl object-contain sm:h-80 sm:w-80"
              />
            </div>

            <div className="w-full space-y-1.5 rounded-xl bg-sand-50 p-3 text-xs">
              <div className="flex items-center justify-between gap-2">
                <span className="text-muted">Ngân hàng:</span>
                <strong className="text-ink">
                  {vietQrData.bankId} • {vietQrData.accountName}
                </strong>
              </div>
              <div className="flex items-center justify-between gap-2">
                <span className="text-muted">STK:</span>
                <strong className="ops-nums font-mono text-primary-600">
                  {vietQrData.accountNo}
                </strong>
              </div>
              <div className="flex items-center justify-between gap-2">
                <span className="text-muted">Nội dung:</span>
                <strong className="font-mono text-ink">{vietQrData.transferContent}</strong>
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
