'use client';

import * as React from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  EyeOff,
  History,
  KeyRound,
  Loader2,
  Lock,
  LockOpen,
  Plus,
  Printer,
  Receipt,
  ShieldCheck,
  StickyNote,
  Unlock,
  Wallet,
  X,
} from 'lucide-react';
import {
  CashPayoutDto,
  CashShiftDto,
  DenominationMap,
  PETTY_CASH_SELF_LIMIT_VND,
  PreCloseCheckDto,
  posShiftService,
} from '@/services/posShiftService';
import {
  CashDenominationCalculator,
  DenominationSummaryBadges,
} from '@/components/pos/CashDenominationCalculator';
import {
  ReceiptImageUploader,
  ReceiptPreviewButton,
} from '@/components/pos/ReceiptImageUploader';
import { formatVND, generateIdempotencyKey } from '@/lib/utils';

interface ShiftActionResult {
  ok: boolean;
  code?: string;
  message?: string;
  shift?: CashShiftDto;
}

interface ShiftSettlementViewProps {
  shift: CashShiftDto | null;
  history: CashShiftDto[];
  preCloseCheck: PreCloseCheckDto | null;
  loading?: boolean;
  initialized?: boolean;
  error?: string | null;
  onRefresh: () => void;
  onRefreshPreCloseCheck: () => void;
  onOpenShift: (params: {
    openingCash: number;
    openingDenominations?: DenominationMap;
    notes?: string;
    idempotencyKey?: string;
  }) => Promise<ShiftActionResult>;
  onRecordPayout: (params: {
    amount: number;
    note: string;
    spenderName?: string;
    managerApprovalToken?: string;
    idempotencyKey?: string;
  }) => Promise<ShiftActionResult>;
  onReconcilePayout: (
    payoutId: string,
    payload: { actualSpentAmount: number; receiptImageUrl?: string; receiptStatus?: string }
  ) => Promise<ShiftActionResult>;
  onRecordDrawerEvent: (params: {
    reason: string;
    eventType?: string;
    idempotencyKey?: string;
  }) => Promise<ShiftActionResult>;
  onSettleShift: (params: {
    actualCountedCash: number;
    closingDenominations?: DenominationMap;
    discrepancyReason?: string;
    idempotencyKey?: string;
  }) => Promise<ShiftActionResult>;
}

function formatTimeVn(iso?: string | null): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '—';
  return new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(d);
}

export function ShiftSettlementView({
  shift,
  history,
  preCloseCheck,
  loading = false,
  initialized = true,
  error = null,
  onRefresh: _onRefresh,
  onRefreshPreCloseCheck,
  onOpenShift,
  onRecordPayout,
  onReconcilePayout,
  onRecordDrawerEvent,
  onSettleShift,
}: ShiftSettlementViewProps) {
  const [activeTab, setActiveTab] = React.useState<'current' | 'history'>('current');
  const [submitting, setSubmitting] = React.useState(false);

  // --- Mở ca mới (Opening Float + Mệnh giá) ---
  const [openingDenoms, setOpeningDenoms] = React.useState<DenominationMap>({});
  const [openingCashStr, setOpeningCashStr] = React.useState<string>('2000000');
  const [openingNotes, setOpeningNotes] = React.useState<string>('');
  const [openError, setOpenError] = React.useState<string | null>(null);
  const [openIdempotencyKey, setOpenIdempotencyKey] = React.useState<string>(() =>
    generateIdempotencyKey()
  );

  // --- Phiếu chi nội bộ (Petty Cash + PIN Quản lý khi > 500k) ---
  const [payoutOpen, setPayoutOpen] = React.useState<boolean>(false);
  const [payoutAmountStr, setPayoutAmountStr] = React.useState<string>('');
  const [payoutSpender, setPayoutSpender] = React.useState<string>('');
  const [payoutNote, setPayoutNote] = React.useState<string>('');
  const [payoutError, setPayoutError] = React.useState<string | null>(null);
  const [payoutIdempotencyKey, setPayoutIdempotencyKey] = React.useState<string>(() =>
    generateIdempotencyKey()
  );
  const [payoutPinRequired, setPayoutPinRequired] = React.useState<boolean>(false);
  const [managerPinInput, setManagerPinInput] = React.useState<string>('');
  const [pinVerifying, setPinVerifying] = React.useState<boolean>(false);
  const [payoutApproval, setPayoutApproval] = React.useState<{
    token: string;
    approverName: string;
  } | null>(null);

  // --- Hoàn ứng phiếu chi ---
  const [reconcileTarget, setReconcileTarget] = React.useState<CashPayoutDto | null>(null);
  const [actualSpentStr, setActualSpentStr] = React.useState<string>('');
  const [receiptUrlStr, setReceiptUrlStr] = React.useState<string>('');
  const [receiptUploading, setReceiptUploading] = React.useState<boolean>(false);
  const [reconcileError, setReconcileError] = React.useState<string | null>(null);

  // --- Mở két thủ công (No-Sale Drawer Audit) ---
  const [drawerModalOpen, setDrawerModalOpen] = React.useState<boolean>(false);
  const [drawerReason, setDrawerReason] = React.useState<string>('');
  const [drawerError, setDrawerError] = React.useState<string | null>(null);
  const [drawerIdempotencyKey, setDrawerIdempotencyKey] = React.useState<string>(() =>
    generateIdempotencyKey()
  );

  // --- Chốt ca Blind Count + Mệnh giá ---
  const [closingDenoms, setClosingDenoms] = React.useState<DenominationMap>({});
  const [countedStr, setCountedStr] = React.useState<string>('');
  const [discrepancyRequiredMsg, setDiscrepancyRequiredMsg] = React.useState<string | null>(null);
  const [reason, setReason] = React.useState<string>('');
  const [settleError, setSettleError] = React.useState<string | null>(null);
  const [settleIdempotencyKey, setSettleIdempotencyKey] = React.useState<string>(() =>
    generateIdempotencyKey()
  );

  const isBlindMode = Boolean(shift?.status === 'OPEN' && shift?.blindMode);

  React.useEffect(() => {
    setDiscrepancyRequiredMsg(null);
    setSettleError(null);
    setReason('');
    setCountedStr('');
    setClosingDenoms({});
  }, [shift?.id, shift?.status]);

  const parsedOpeningCash = Math.max(
    0,
    Math.round(Number(openingCashStr.replace(/[^0-9]/g, '')) || 0)
  );
  const parsedPayoutAmount = Math.max(
    0,
    Math.round(Number(payoutAmountStr.replace(/[^0-9]/g, '')) || 0)
  );
  const parsedCountedCash = Math.max(
    0,
    Math.round(Number(countedStr.replace(/[^0-9]/g, '')) || 0)
  );

  const needsPayoutManagerPin =
    payoutPinRequired || parsedPayoutAmount > PETTY_CASH_SELF_LIMIT_VND;

  const handleOpenShiftSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setOpenError(null);
    setSubmitting(true);
    try {
      const res = await onOpenShift({
        openingCash: parsedOpeningCash,
        openingDenominations: Object.keys(openingDenoms).length > 0 ? openingDenoms : undefined,
        notes: openingNotes.trim() || undefined,
        idempotencyKey: openIdempotencyKey,
      });
      if (!res.ok) {
        setOpenError(res.message || 'Không thể mở ca thu ngân.');
      } else {
        setOpeningDenoms({});
        setOpeningNotes('');
        setOpenIdempotencyKey(generateIdempotencyKey());
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleVerifyPayoutPin = async () => {
    if (managerPinInput.trim().length < 4) {
      setPayoutError('Vui lòng nhập mã PIN Quản lý gồm ít nhất 4 chữ số.');
      return;
    }
    setPinVerifying(true);
    setPayoutError(null);
    try {
      const verified = await posShiftService.verifyManagerPin(
        managerPinInput.trim(),
        'POS:PETTY_CASH:APPROVE'
      );
      setPayoutApproval({
        token: verified.approvalToken,
        approverName: verified.approverName,
      });
      setManagerPinInput('');
    } catch (err) {
      setPayoutError(err instanceof Error ? err.message : 'Mã PIN Quản lý không hợp lệ.');
    } finally {
      setPinVerifying(false);
    }
  };

  const handleSavePayout = async (e: React.FormEvent) => {
    e.preventDefault();
    if (parsedPayoutAmount <= 0) {
      setPayoutError('Vui lòng nhập số tiền chi hợp lệ (lớn hơn 0 ₫).');
      return;
    }
    if (!payoutNote.trim()) {
      setPayoutError('Vui lòng nhập ghi chú lý do chi tiền nội bộ.');
      return;
    }
    if (needsPayoutManagerPin && !payoutApproval?.token) {
      setPayoutPinRequired(true);
      setPayoutError(
        `Khoản chi vượt hạn mức ${formatVND(PETTY_CASH_SELF_LIMIT_VND)} — bắt buộc xác thực mã PIN Quản lý.`
      );
      return;
    }

    setPayoutError(null);
    setSubmitting(true);
    try {
      const res = await onRecordPayout({
        amount: parsedPayoutAmount,
        note: payoutNote.trim(),
        spenderName: payoutSpender.trim() || undefined,
        managerApprovalToken: payoutApproval?.token,
        idempotencyKey: payoutIdempotencyKey,
      });
      if (!res.ok) {
        if (res.code === 'PETTY_CASH_APPROVAL_REQUIRED') {
          setPayoutPinRequired(true);
        }
        setPayoutError(res.message || 'Không thể ghi nhận phiếu chi.');
      } else {
        setPayoutAmountStr('');
        setPayoutSpender('');
        setPayoutNote('');
        setPayoutPinRequired(false);
        setPayoutApproval(null);
        setPayoutOpen(false);
        setPayoutIdempotencyKey(generateIdempotencyKey());
        onRefreshPreCloseCheck();
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleReconcileSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!reconcileTarget) return;
    const actual = Math.max(0, Math.round(Number(actualSpentStr.replace(/[^0-9]/g, '')) || 0));
    setReconcileError(null);
    setSubmitting(true);
    try {
      const res = await onReconcilePayout(reconcileTarget.id, {
        actualSpentAmount: actual,
        receiptImageUrl: receiptUrlStr.trim() || undefined,
        receiptStatus: 'RECONCILED',
      });
      if (res.ok) {
        setReconcileTarget(null);
        setReconcileError(null);
        onRefreshPreCloseCheck();
      } else {
        setReconcileError(res.message || 'Không thể hoàn ứng phiếu chi. Vui lòng thử lại.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleDrawerEventSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!drawerReason.trim()) {
      setDrawerError('Bắt buộc nhập lý do mở két tiền thủ công (No-Sale).');
      return;
    }
    setDrawerError(null);
    setSubmitting(true);
    try {
      const res = await onRecordDrawerEvent({
        reason: drawerReason.trim(),
        eventType: 'NO_SALE_OPEN',
        idempotencyKey: drawerIdempotencyKey,
      });
      if (!res.ok) {
        setDrawerError(res.message || 'Không thể ghi nhận nhật ký mở két.');
      } else {
        setDrawerReason('');
        setDrawerModalOpen(false);
        setDrawerIdempotencyKey(generateIdempotencyKey());
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleConfirmClose = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!shift || shift.status !== 'OPEN') return;
    if (!countedStr.trim()) {
      setSettleError('Vui lòng đếm tiền thực tế (theo mệnh giá hoặc nhập tổng tiền) trước khi chốt ca.');
      return;
    }
    if (discrepancyRequiredMsg && !reason.trim()) {
      setSettleError('Bắt buộc nhập lý do giải trình chênh lệch để gửi Quản lý phê duyệt.');
      return;
    }

    setSettleError(null);
    setSubmitting(true);
    try {
      const res = await onSettleShift({
        actualCountedCash: parsedCountedCash,
        closingDenominations: Object.keys(closingDenoms).length > 0 ? closingDenoms : undefined,
        discrepancyReason: reason.trim() || undefined,
        idempotencyKey: settleIdempotencyKey,
      });
      if (!res.ok) {
        if (res.code === 'DISCREPANCY_REASON_REQUIRED') {
          setDiscrepancyRequiredMsg(
            res.message ||
              'Phát hiện chênh lệch tiền mặt so với sổ cái — bắt buộc nhập lý do giải trình.'
          );
          setSettleIdempotencyKey(generateIdempotencyKey());
          setSettleError(null);
        } else {
          setSettleError(res.message || 'Không thể chốt ca thu ngân.');
        }
      } else {
        setDiscrepancyRequiredMsg(null);
        setSettleIdempotencyKey(generateIdempotencyKey());
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="mx-auto flex w-full max-w-[1440px] flex-col gap-5 px-4 py-6 pb-24 md:px-8 md:pb-8">
      {/* Header */}
      <div className="flex items-center justify-between gap-3 print:hidden">
        <h1 className="text-2xl font-extrabold text-ink md:text-3xl">
          Quản Lý Két Tiền &amp; Chốt Ca Thu Ngân
        </h1>
        {shift && shift.status !== 'OPEN' && (
          <button
            type="button"
            onClick={() => window.print()}
            className="inline-flex min-h-10 shrink-0 cursor-pointer items-center gap-1.5 rounded-xl border border-sand-300 bg-white px-3.5 text-xs font-bold text-ink hover:bg-sand-100"
          >
            <Printer className="h-3.5 w-3.5 text-primary-500" />
            <span>In phiếu chốt ca</span>
          </button>
        )}
      </div>

      {/* Tabs */}
      <div className="flex items-center gap-2 border-b border-sand-200 print:hidden">
        <button
          type="button"
          onClick={() => setActiveTab('current')}
          className={`inline-flex cursor-pointer items-center gap-1.5 border-b-2 px-4 py-2.5 text-xs font-bold transition-colors ${
            activeTab === 'current'
              ? 'border-primary-500 text-primary-600'
              : 'border-transparent text-muted hover:text-ink'
          }`}
        >
          <Receipt className="h-3.5 w-3.5" />
          <span>Ca hiện tại</span>
        </button>
        <button
          type="button"
          onClick={() => setActiveTab('history')}
          className={`inline-flex cursor-pointer items-center gap-1.5 border-b-2 px-4 py-2.5 text-xs font-bold transition-colors ${
            activeTab === 'history'
              ? 'border-primary-500 text-primary-600'
              : 'border-transparent text-muted hover:text-ink'
          }`}
        >
          <History className="h-3.5 w-3.5" />
          <span>Lịch sử ca ({history.length})</span>
        </button>
      </div>

      {error && (
        <div className="flex items-center gap-2 rounded-xl border border-danger-200 bg-kds-overdue-bg p-4 text-xs font-bold text-danger-700">
          <AlertTriangle className="h-4 w-4 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      {activeTab === 'history' ? (
        <div className="overflow-x-auto rounded-2xl border border-sand-200 bg-white p-5 shadow-warm">
          <table className="w-full border-collapse text-left text-xs">
            <thead>
              <tr className="border-b border-sand-200 font-mono text-[11px] uppercase text-muted">
                <th className="px-3 py-2.5">Thời gian ca</th>
                <th className="px-3 py-2.5">Thu ngân</th>
                <th className="px-3 py-2.5 text-right">Quỹ đầu ca</th>
                <th className="px-3 py-2.5 text-right">Thực đếm</th>
                <th className="px-3 py-2.5 text-right">Chênh lệch</th>
                <th className="px-3 py-2.5">Trạng thái</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-sand-200">
              {history.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-8 text-center text-muted">
                    Chưa có lịch sử ca thu ngân nào.
                  </td>
                </tr>
              ) : (
                history.map((s) => (
                  <tr key={s.id} className="hover:bg-sand-50/60">
                    <td className="ops-nums px-3 py-3 text-muted">
                      {formatTimeVn(s.startTime)} → {formatTimeVn(s.endTime)}
                    </td>
                    <td className="px-3 py-3 font-bold text-ink">{s.cashierName}</td>
                    <td className="ops-nums px-3 py-3 text-right">{formatVND(s.openingCash)}</td>
                    <td className="ops-nums px-3 py-3 text-right">
                      {s.actualCountedCash != null ? formatVND(s.actualCountedCash) : '—'}
                    </td>
                    <td
                      className={`ops-nums px-3 py-3 text-right font-bold ${
                        s.discrepancy == null
                          ? 'text-muted'
                          : s.discrepancy === 0
                          ? 'text-sage-700'
                          : 'text-danger-600'
                      }`}
                    >
                      {s.discrepancy != null ? formatVND(s.discrepancy) : 'Đã ẩn'}
                    </td>
                    <td className="px-3 py-3">
                      <span
                        className={`rounded-full border px-2 py-0.5 text-[11px] font-bold ${
                          s.status === 'OPEN'
                            ? 'border-sage-200 bg-sage-50 text-sage-800'
                            : s.status === 'PENDING_APPROVAL'
                            ? 'border-amber-300 bg-amber-50 text-amber-800'
                            : 'border-sand-300 bg-sand-100 text-brown-700'
                        }`}
                      >
                        {s.status === 'OPEN'
                          ? 'ĐANG MỞ'
                          : s.status === 'PENDING_APPROVAL'
                          ? 'CHỜ DUYỆT'
                          : 'ĐÃ ĐÓNG'}
                      </span>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      ) : (!initialized || loading) && !shift ? (
        <div className="flex flex-col items-center justify-center gap-3 rounded-2xl border border-sand-200 bg-white p-12 text-center shadow-warm">
          <Loader2 className="h-7 w-7 animate-spin text-primary-500" />
          <p className="text-sm font-semibold text-muted">Đang tải thông tin ca thu ngân...</p>
        </div>
      ) : !shift || shift.status === 'CLOSED' ? (
        /* MÀN HÌNH MỞ CA MỚI (chưa có ca OPEN / PENDING_APPROVAL hoặc ca trước đã CLOSED) */
        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          <form
            onSubmit={handleOpenShiftSubmit}
            className="flex flex-col gap-5 rounded-2xl border border-sand-200 bg-white p-6 shadow-warm lg:col-span-8"
          >
            <div className="flex items-center gap-3 border-b border-sand-200 pb-4">
              <div className="flex h-11 w-11 items-center justify-center rounded-xl bg-sage-100 text-sage-700">
                <Unlock className="h-5 w-5" />
              </div>
              <div>
                <h2 className="text-lg font-extrabold text-ink">
                  Mở Ca Thu Ngân &amp; Niêm Phong Quỹ Đầu Ca
                </h2>
              </div>
            </div>

            <CashDenominationCalculator
              value={openingDenoms}
              onChange={(next, total) => {
                setOpeningDenoms(next);
                setOpeningCashStr(String(total));
                setOpenIdempotencyKey(generateIdempotencyKey());
              }}
              title="Kiểm đếm mệnh giá đầu ca"
            />

            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <div>
                <label className="text-xs font-bold text-ink">Tổng tiền mặt quỹ đầu ca (VND) *</label>
                <input
                  type="text"
                  value={openingCashStr}
                  onChange={(e) => {
                    setOpeningCashStr(e.target.value);
                    setOpenIdempotencyKey(generateIdempotencyKey());
                    if (Object.keys(openingDenoms).length > 0) setOpeningDenoms({});
                  }}
                  placeholder="VD: 2000000"
                  className="ops-nums mt-1.5 min-h-12 w-full rounded-xl border border-sand-300 bg-white px-4 text-lg font-black text-ink outline-none focus:border-primary-500"
                  required
                />
              </div>
              <div>
                <label className="text-xs font-bold text-ink">Ghi chú niêm phong đầu ca</label>
                <input
                  type="text"
                  value={openingNotes}
                  onChange={(e) => setOpeningNotes(e.target.value)}
                  placeholder="VD: Ca sáng — đủ tiền lẻ thối khách"
                  className="mt-1.5 min-h-12 w-full rounded-xl border border-sand-300 bg-white px-4 text-sm text-ink outline-none focus:border-primary-500"
                />
              </div>
            </div>

            {openError && (
              <div className="flex items-center gap-2 rounded-lg border border-danger-200 bg-kds-overdue-bg p-3 text-xs font-bold text-danger-600">
                <AlertTriangle className="h-4 w-4 shrink-0" />
                <span>{openError}</span>
              </div>
            )}

            <button
              type="submit"
              disabled={submitting}
              className="flex min-h-13 w-full cursor-pointer items-center justify-center gap-2 rounded-xl bg-sage-700 px-6 py-3.5 text-base font-bold text-white shadow-warm transition-all hover:bg-sage-800 disabled:opacity-60"
            >
              <Unlock className="h-5 w-5" />
              <span>
                {submitting
                  ? 'Đang niêm phong két...'
                  : `Xác nhận Mở Ca (${formatVND(parsedOpeningCash)})`}
              </span>
            </button>
          </form>

          {shift?.status === 'CLOSED' && (
            <div className="flex flex-col gap-4 rounded-2xl border border-sage-200 bg-sage-50/70 p-6 lg:col-span-4">
              <div className="flex items-center gap-2 text-sage-800">
                <CheckCircle2 className="h-5 w-5" />
                <h3 className="text-base font-bold">Biên bản ca vừa chốt</h3>
              </div>
              <div className="space-y-2 text-xs">
                <div className="flex justify-between">
                  <span className="text-muted">Thu ngân:</span>
                  <strong className="text-ink">{shift.cashierName}</strong>
                </div>
                <div className="flex justify-between">
                  <span className="text-muted">Dự kiến sổ cái:</span>
                  <strong className="ops-nums">{formatVND(shift.expectedCashInDrawer ?? 0)}</strong>
                </div>
                <div className="flex justify-between">
                  <span className="text-muted">Thực đếm:</span>
                  <strong className="ops-nums">{formatVND(shift.actualCountedCash ?? 0)}</strong>
                </div>
                <div className="flex justify-between">
                  <span className="text-muted">Chênh lệch:</span>
                  <strong className="ops-nums text-sage-800">
                    {formatVND(shift.discrepancy ?? 0)}
                  </strong>
                </div>
                {shift.verifiedByName && (
                  <div className="flex justify-between">
                    <span className="text-muted">Người duyệt:</span>
                    <strong className="text-ink">{shift.verifiedByName}</strong>
                  </div>
                )}
              </div>
              <div className="border-t border-sage-200 pt-3">
                <p className="mb-1.5 text-[11px] font-bold uppercase text-muted">
                  Bảng kê mệnh giá lúc chốt ca
                </p>
                <DenominationSummaryBadges denominations={shift.closingDenominations} />
              </div>
            </div>
          )}
        </div>
      ) : (
        /* CA ĐANG MỞ (OPEN) HOẶC CHỜ DUYỆT CHÊNH LỆCH (PENDING_APPROVAL) */
        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          {/* Cột trái: Vận hành két + Phiếu chi + Form Chốt ca Blind Count */}
          <div className="flex flex-col gap-5 rounded-2xl border border-sand-200 bg-white p-6 shadow-warm lg:col-span-7">
            <div className="flex flex-wrap items-center justify-between gap-3 border-b border-sand-200 pb-4">
              <div className="flex items-center gap-2.5">
                <Wallet className="h-5 w-5 text-primary-500" />
                <div>
                  <div className="flex items-center gap-2">
                    <h2 className="text-lg font-bold text-ink">Ca thu ngân hiện tại</h2>
                    <span
                      className={`rounded-full border px-2.5 py-0.5 text-[11px] font-bold ${
                        shift.status === 'OPEN'
                          ? 'border-sage-200 bg-sage-50 text-sage-800'
                          : 'border-amber-300 bg-amber-50 text-amber-800'
                      }`}
                    >
                      {shift.status === 'OPEN' ? 'ĐANG MỞ CA' : 'CHỜ QUẢN LÝ DUYỆT LỆCH KÉT'}
                    </span>
                  </div>
                  <p className="text-xs text-muted">
                    Bắt đầu: {formatTimeVn(shift.startTime)} • Phụ trách: {shift.cashierName}
                  </p>
                </div>
              </div>

              {shift.status === 'OPEN' && (
                <div className="flex flex-wrap items-center gap-2 print:hidden">
                  <button
                    type="button"
                    onClick={() => {
                      setDrawerError(null);
                      setDrawerIdempotencyKey(generateIdempotencyKey());
                      setDrawerModalOpen(true);
                    }}
                    className="inline-flex min-h-10 cursor-pointer items-center gap-1.5 rounded-xl border border-sand-300 bg-sand-100 px-3 text-xs font-bold text-ink hover:bg-sand-200"
                  >
                    <LockOpen className="h-4 w-4 text-primary-500" />
                    <span>Mở két</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setPayoutOpen((v) => {
                        if (!v) setPayoutIdempotencyKey(generateIdempotencyKey());
                        return !v;
                      });
                      setPayoutError(null);
                    }}
                    className="inline-flex min-h-10 cursor-pointer items-center gap-1.5 rounded-xl border border-primary-200 bg-primary-50 px-3 text-xs font-bold text-primary-700 hover:bg-primary-100"
                  >
                    <Plus className="h-4 w-4" />
                    <span>Chi tiền nội bộ</span>
                  </button>
                </div>
              )}
            </div>

            {/* Form tạo phiếu chi két nội bộ */}
            {payoutOpen && shift.status === 'OPEN' && (
              <form
                onSubmit={handleSavePayout}
                className="rounded-xl border border-primary-200 bg-primary-50/40 p-4 space-y-3"
              >
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2 font-bold text-primary-700">
                    <StickyNote className="h-4 w-4" />
                    <span className="text-sm">Tạo phiếu chi tiền mặt từ két</span>
                  </div>
                  <span className="text-[11px] font-semibold text-muted">
                    Hạn mức tự chi: {formatVND(PETTY_CASH_SELF_LIMIT_VND)}
                  </span>
                </div>

                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  <div>
                    <label className="text-xs font-semibold text-muted">Số tiền chi (VND) *</label>
                    <input
                      type="text"
                      value={payoutAmountStr}
                      onChange={(e) => {
                        setPayoutAmountStr(e.target.value);
                        setPayoutIdempotencyKey(generateIdempotencyKey());
                        setPayoutApproval(null);
                      }}
                      placeholder="VD: 150000"
                      className="ops-nums mt-1 min-h-10 w-full rounded-lg border border-sand-300 bg-white px-3 text-sm font-bold text-ink outline-none focus:border-primary-500"
                      required
                    />
                  </div>
                  <div>
                    <label className="text-xs font-semibold text-muted">Người đi mua / Nhận tiền</label>
                    <input
                      type="text"
                      value={payoutSpender}
                      onChange={(e) => setPayoutSpender(e.target.value)}
                      placeholder="VD: Bếp trưởng Tuấn"
                      className="mt-1 min-h-10 w-full rounded-lg border border-sand-300 bg-white px-3 text-sm text-ink outline-none focus:border-primary-500"
                    />
                  </div>
                </div>

                <div>
                  <label className="text-xs font-semibold text-muted">Lý do / Mục đích chi *</label>
                  <input
                    type="text"
                    value={payoutNote}
                    onChange={(e) => setPayoutNote(e.target.value)}
                    placeholder="VD: Mua đá bi, rau thơm bổ sung giờ cao điểm..."
                    className="mt-1 min-h-10 w-full rounded-lg border border-sand-300 bg-white px-3 text-sm text-ink outline-none focus:border-primary-500"
                    required
                  />
                </div>

                {/* Xác thực PIN Quản lý khi chi > 500.000 VND */}
                {needsPayoutManagerPin && (
                  <div className="rounded-lg border border-amber-300 bg-amber-50 p-3 space-y-2">
                    <div className="flex items-center gap-1.5 text-xs font-bold text-amber-900">
                      <ShieldCheck className="h-4 w-4 text-amber-700" />
                      {payoutApproval ? (
                        <span className="text-sage-800">
                          Đã phê duyệt bởi Quản lý: {payoutApproval.approverName}
                        </span>
                      ) : (
                        <span>
                          Vượt hạn mức {formatVND(PETTY_CASH_SELF_LIMIT_VND)} — nhập mã PIN Quản lý để duyệt chi
                        </span>
                      )}
                    </div>
                    {!payoutApproval && (
                      <div className="flex items-center gap-2">
                        <div className="relative flex-1">
                          <KeyRound className="absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-muted" />
                          <input
                            type="password"
                            inputMode="numeric"
                            value={managerPinInput}
                            onChange={(e) => setManagerPinInput(e.target.value)}
                            placeholder="Nhập mã PIN Quản lý..."
                            className="min-h-9 w-full rounded-lg border border-amber-300 bg-white pl-8 pr-3 text-xs font-bold outline-none focus:border-amber-600"
                          />
                        </div>
                        <button
                          type="button"
                          disabled={pinVerifying}
                          onClick={handleVerifyPayoutPin}
                          className="min-h-9 cursor-pointer rounded-lg bg-amber-600 px-3 text-xs font-bold text-white hover:bg-amber-700 disabled:opacity-60"
                        >
                          {pinVerifying ? 'Đang kiểm tra...' : 'Xác thực PIN'}
                        </button>
                      </div>
                    )}
                  </div>
                )}

                {payoutError && (
                  <p className="text-xs font-semibold text-danger-600">{payoutError}</p>
                )}

                <div className="flex justify-end gap-2">
                  <button
                    type="button"
                    onClick={() => setPayoutOpen(false)}
                    className="rounded-lg px-3 py-1.5 text-xs font-semibold text-muted hover:text-ink"
                  >
                    Hủy
                  </button>
                  <button
                    type="submit"
                    disabled={submitting}
                    className="cursor-pointer rounded-lg bg-primary-500 px-4 py-2 text-xs font-bold text-white shadow-warm-sm hover:bg-primary-600 disabled:opacity-60"
                  >
                    {submitting ? 'Đang lưu...' : 'Xác nhận chi két'}
                  </button>
                </div>
              </form>
            )}

            {/* Tóm tắt dòng tiền két (ẩn tiền kỳ vọng nếu Blind Mode) */}
            <div className="flex flex-col gap-2.5 text-sm">
              <div className="flex items-center justify-between py-1">
                <span className="text-muted">1. Quỹ đầu ca (Tiền lẻ niêm phong)</span>
                <span className="ops-nums font-bold text-ink">+{formatVND(shift.openingCash)}</span>
              </div>

              {!isBlindMode && (
                <div className="flex items-center justify-between py-1">
                  <span className="text-muted">2. Doanh thu bán hàng tiền mặt trong ca</span>
                  <span className="ops-nums font-bold text-sage-700">
                    +{formatVND(shift.cashSales ?? 0)}
                  </span>
                </div>
              )}

              <div className="flex items-center justify-between py-1">
                <span className="text-muted">Thu tiền cọc đặt bàn bằng tiền mặt</span>
                <span className="ops-nums font-bold text-sage-700">
                  +{formatVND(shift.depositCashCollected)}
                </span>
              </div>

              <div className="flex items-center justify-between py-1">
                <span className="text-muted">
                  Chi tiền nội bộ ({shift.payoutLogs.length} phiếu)
                </span>
                <span className="ops-nums font-bold text-danger-600">
                  -{formatVND(shift.cashRefundsOrPayouts)}
                </span>
              </div>

              {!isBlindMode && shift.expectedCashInDrawer != null && (
                <div className="mt-1 flex items-center justify-between rounded-xl bg-sand-100 p-4">
                  <div>
                    <p className="text-xs font-bold uppercase tracking-wider text-muted">
                      Tiền mặt dự kiến trong két (Sổ cái)
                    </p>
                  </div>
                  <span className="ops-nums text-2xl font-black text-primary-500">
                    {formatVND(shift.expectedCashInDrawer)}
                  </span>
                </div>
              )}

              {/* Danh sách phiếu chi két */}
              {shift.payoutLogs.length > 0 && (
                <div className="rounded-xl border border-sand-200 bg-sand-50/50 p-3">
                  <p className="text-xs font-bold text-ink">Lịch sử phiếu chi két trong ca:</p>
                  <ul className="mt-2 divide-y divide-sand-200 text-xs">
                    {shift.payoutLogs.map((pn) => (
                      <li
                        key={pn.id}
                        className="flex flex-wrap items-center justify-between gap-2 py-2"
                      >
                        <div className="min-w-0 flex-1">
                          <p className="font-semibold text-ink">
                            {pn.note}{' '}
                            <span className="font-normal text-muted">({pn.spenderName})</span>
                          </p>
                          <p className="text-[11px] text-muted">
                            {formatTimeVn(pn.createdAt)} •{' '}
                            {pn.approvedByName ? `Đã duyệt: ${pn.approvedByName}` : 'Chờ Quản lý duyệt'} •{' '}
                            {pn.receiptStatus === 'RECONCILED' ? 'Đã hoàn ứng' : 'Chờ hóa đơn'}
                          </p>
                        </div>
                        <div className="flex items-center gap-2">
                          <ReceiptPreviewButton url={pn.receiptImageUrl} />
                          <strong className="ops-nums text-danger-600">
                            -{formatVND(pn.actualSpentAmount ?? pn.amount)}
                          </strong>
                          {shift.status === 'OPEN' && pn.receiptStatus !== 'RECONCILED' && (
                            <button
                              type="button"
                              onClick={() => {
                                setReconcileError(null);
                                setReconcileTarget(pn);
                                setActualSpentStr(String(pn.amount));
                                setReceiptUrlStr(pn.receiptImageUrl ?? '');
                              }}
                              className="cursor-pointer rounded-md border border-sand-300 bg-white px-2 py-1 text-[11px] font-bold text-primary-600 hover:bg-sand-100"
                            >
                              Hoàn ứng
                            </button>
                          )}
                        </div>
                      </li>
                    ))}
                  </ul>
                </div>
              )}
            </div>

            {/* Pre-close checklist khi đang OPEN */}
            {shift.status === 'OPEN' && preCloseCheck && !preCloseCheck.canCloseCleanly && (
              <div className="rounded-xl border border-amber-300 bg-amber-50/80 p-3.5 text-xs text-amber-900">
                <p className="font-bold flex items-center gap-1.5">
                  <AlertTriangle className="h-4 w-4 text-amber-700" />
                  Lưu ý kiểm tra trước khi chốt ca:
                </p>
                <ul className="mt-1.5 list-disc space-y-1 pl-5">
                  {preCloseCheck.warnings.map((w, i) => (
                    <li key={i}>{w}</li>
                  ))}
                </ul>
              </div>
            )}

            {/* Form Chốt ca (Blind Count) hoặc Kết quả PENDING_APPROVAL */}
            {shift.status === 'PENDING_APPROVAL' ? (
              <div className="flex flex-col gap-3 rounded-xl border border-amber-300 bg-amber-50 p-4 text-xs">
                <div className="flex items-center gap-2 text-amber-900">
                  <Lock className="h-5 w-5 shrink-0 text-amber-700" />
                  <div>
                    <p className="text-sm font-bold">
                      Ca đã chốt và đang chờ Quản lý ký duyệt biên bản chênh lệch
                    </p>
                    <p className="text-amber-800">
                      Thời điểm chốt: {formatTimeVn(shift.endTime)} • Chênh lệch:{' '}
                      <strong className="ops-nums">{formatVND(shift.discrepancy ?? 0)}</strong>
                    </p>
                  </div>
                </div>
                {shift.discrepancyReason && (
                  <p className="rounded-lg bg-white/80 p-2.5 text-ink">
                    <strong>Giải trình thu ngân:</strong> {shift.discrepancyReason}
                  </p>
                )}
              </div>
            ) : (
              <form
                onSubmit={handleConfirmClose}
                className="flex flex-col gap-4 border-t border-sand-200 pt-5"
              >
                <CashDenominationCalculator
                  value={closingDenoms}
                  onChange={(next, total) => {
                    setClosingDenoms(next);
                    setCountedStr(String(total));
                    setSettleIdempotencyKey(generateIdempotencyKey());
                  }}
                  title="Kiểm đếm mệnh giá cuối ca"
                />

                <div>
                  <label className="text-sm font-bold text-ink">
                    Tổng số tiền mặt thực tế kiểm đếm (VND) *
                  </label>
                  <input
                    type="text"
                    value={countedStr}
                    onChange={(e) => {
                      setCountedStr(e.target.value);
                      if (Object.keys(closingDenoms).length > 0) setClosingDenoms({});
                    }}
                    placeholder="Nhập tổng tiền mặt đếm được trong két..."
                    className="ops-nums mt-1.5 min-h-13 w-full rounded-xl border border-sand-300 bg-white px-4 text-xl font-black text-ink outline-none focus:border-primary-500"
                    required
                  />
                </div>

                {/* Chỉ hiện ô giải trình khi phát hiện chênh lệch (Blind Count bước 2) */}
                {discrepancyRequiredMsg && (
                  <div className="space-y-2 rounded-xl border border-danger-200 bg-kds-overdue-bg p-4">
                    <div className="flex items-start gap-2 text-xs font-bold text-danger-700">
                      <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />
                      <span>{discrepancyRequiredMsg}</span>
                    </div>
                    <textarea
                      rows={2}
                      value={reason}
                      onChange={(e) => setReason(e.target.value)}
                      placeholder="Nhập lý do giải trình chênh lệch (VD: Thối nhầm tiền, khách không lấy tiền lẻ...) *"
                      className="w-full rounded-xl border border-danger-300 bg-white p-3 text-sm text-ink outline-none focus:border-danger-500"
                      required
                    />
                  </div>
                )}

                {settleError && (
                  <div className="flex items-center gap-2 rounded-lg border border-danger-200 bg-kds-overdue-bg p-3 text-xs font-bold text-danger-600">
                    <AlertTriangle className="h-4 w-4 shrink-0" />
                    <span>{settleError}</span>
                  </div>
                )}

                <button
                  type="submit"
                  disabled={submitting}
                  className="flex min-h-13 w-full cursor-pointer items-center justify-center gap-2 rounded-xl bg-primary-500 px-6 py-3.5 text-base font-bold text-white shadow-warm transition-all hover:bg-primary-600 disabled:opacity-60"
                >
                  <CheckCircle2 className="h-5 w-5" />
                  <span>
                    {submitting
                      ? 'Đang đối soát...'
                      : discrepancyRequiredMsg
                      ? 'Gửi biên bản chênh lệch & Chốt ca'
                      : 'Xác nhận & Chốt ca'}
                  </span>
                </button>
              </form>
            )}
          </div>

          {/* Cột phải: Doanh số không tiền mặt + Bảng kê mở ca + Nhật ký mở két No-Sale */}
          <div className="flex flex-col gap-5 rounded-2xl border border-sand-200 bg-white p-6 shadow-warm lg:col-span-5">
            <div className="border-b border-sand-200 pb-4">
              <h2 className="text-lg font-bold text-ink">Tổng hợp Giao dịch Ca</h2>
              <p className="text-xs text-muted">
                {shift.totalOrdersSettled} hóa đơn đã quyết toán trong ca
              </p>
            </div>

            <div className="flex flex-col gap-3">
              <div className="flex items-center justify-between rounded-xl border border-sand-200 bg-sand-50/60 p-3.5">
                <p className="text-xs font-bold text-ink">Tiền mặt</p>
                <strong className="ops-nums text-base font-extrabold text-ink">
                  {isBlindMode ? (
                    <span className="inline-flex items-center gap-1 text-xs font-semibold text-amber-700">
                      <EyeOff className="h-3.5 w-3.5" /> Đã ẩn
                    </span>
                  ) : (
                    formatVND(shift.cashSales ?? 0)
                  )}
                </strong>
              </div>

              <div className="flex items-center justify-between rounded-xl border border-sand-200 bg-sand-50/60 p-3.5">
                <p className="text-xs font-bold text-ink">Chuyển khoản VietQR</p>
                <strong className="ops-nums text-base font-extrabold text-ink">
                  {formatVND(shift.bankTransferSales)}
                </strong>
              </div>

              <div className="flex items-center justify-between rounded-xl border border-sand-200 bg-sand-50/60 p-3.5">
                <p className="text-xs font-bold text-ink">Quẹt thẻ POS (Card)</p>
                <strong className="ops-nums text-base font-extrabold text-ink">
                  {formatVND(shift.cardSales)}
                </strong>
              </div>

              {!isBlindMode && shift.totalRevenue != null && (
                <div className="mt-1 flex items-center justify-between rounded-xl bg-ink p-4 text-white">
                  <div>
                    <p className="text-xs font-bold uppercase tracking-wider text-sand-300">
                      Tổng Doanh Thu Ca
                    </p>
                    <p className="text-xs text-sand-400">
                      {shift.totalOrdersSettled} hóa đơn đã đóng
                    </p>
                  </div>
                  <span className="ops-nums text-2xl font-black text-honey-500">
                    {formatVND(shift.totalRevenue)}
                  </span>
                </div>
              )}
            </div>

            {/* Bảng kê mệnh giá lúc mở ca */}
            <div className="border-t border-sand-200 pt-4">
              <h3 className="mb-2 text-xs font-bold uppercase tracking-wider text-muted">
                Bảng kê mệnh giá quỹ đầu ca
              </h3>
              <DenominationSummaryBadges denominations={shift.openingDenominations} />
            </div>

            {/* Nhật ký mở két thủ công */}
            <div className="border-t border-sand-200 pt-4">
              <div className="flex items-center justify-between">
                <h3 className="text-xs font-bold uppercase tracking-wider text-muted">
                  Nhật ký mở két ({shift.drawerEvents?.length ?? 0})
                </h3>
              </div>
              {!shift.drawerEvents || shift.drawerEvents.length === 0 ? (
                <p className="mt-2 text-xs text-muted">
                  Chưa có thao tác mở két thủ công nào trong ca.
                </p>
              ) : (
                <ul className="mt-2 divide-y divide-sand-200 text-xs">
                  {shift.drawerEvents.map((ev) => (
                    <li key={ev.id} className="py-2">
                      <p className="font-semibold text-ink">{ev.reason}</p>
                      <p className="text-[11px] text-muted">
                        {formatTimeVn(ev.createdAt)} • {ev.actorName}
                        {ev.approverName ? ` • Duyệt: ${ev.approverName}` : ''}
                      </p>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </div>
        </div>
      )}

      {/* Modal Mở két thủ công (No-Sale) */}
      {drawerModalOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-stone-900/50 p-4 print:hidden">
          <div className="w-full max-w-md space-y-4 rounded-2xl border border-sand-200 bg-white p-6 shadow-2xl">
            <div className="flex items-center justify-between border-b border-sand-200 pb-3">
              <h3 className="text-base font-bold text-ink">Mở két tiền thủ công</h3>
              <button
                type="button"
                onClick={() => setDrawerModalOpen(false)}
                className="cursor-pointer text-muted hover:text-ink"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleDrawerEventSubmit} className="space-y-3">
              <p className="text-xs text-muted">
                Mọi thao tác mở két không gắn với hóa đơn thanh toán đều được lưu nhật ký kiểm toán cho Quản lý.
              </p>
              <div>
                <label className="text-xs font-bold text-ink">Lý do mở két *</label>
                <input
                  type="text"
                  value={drawerReason}
                  onChange={(e) => setDrawerReason(e.target.value)}
                  placeholder="VD: Đổi tiền lẻ cho khách, kiểm đếm giữa ca..."
                  className="mt-1 min-h-11 w-full rounded-xl border border-sand-300 px-3 text-sm outline-none focus:border-primary-500"
                  required
                />
              </div>
              {drawerError && <p className="text-xs font-semibold text-danger-600">{drawerError}</p>}
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setDrawerModalOpen(false)}
                  className="rounded-lg border border-sand-300 px-4 py-2 text-xs font-semibold"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting}
                  className="cursor-pointer rounded-lg bg-primary-500 px-4 py-2 text-xs font-bold text-white hover:bg-primary-600"
                >
                  {submitting ? 'Đang ghi log...' : 'Mở két & Ghi nhật ký'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Modal Hoàn ứng phiếu chi */}
      {reconcileTarget && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-stone-900/50 p-4 print:hidden">
          <div className="w-full max-w-md space-y-4 rounded-2xl border border-sand-200 bg-white p-6 shadow-2xl">
            <div className="flex items-center justify-between border-b border-sand-200 pb-3">
              <h3 className="text-base font-bold text-ink">Hoàn ứng &amp; Đính kèm hóa đơn</h3>
              <button
                type="button"
                onClick={() => setReconcileTarget(null)}
                className="cursor-pointer text-muted hover:text-ink"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleReconcileSubmit} className="space-y-3">
              <div className="rounded-lg bg-sand-50 p-3 text-xs">
                <p>
                  Phiếu chi: <strong>{reconcileTarget.note}</strong>
                </p>
                <p>
                  Đã tạm ứng: <strong className="ops-nums">{formatVND(reconcileTarget.amount)}</strong>
                </p>
              </div>
              <div>
                <label className="text-xs font-bold text-ink">Số tiền thực chi trên hóa đơn (VND) *</label>
                <input
                  type="number"
                  min={0}
                  max={reconcileTarget.amount}
                  value={actualSpentStr}
                  onChange={(e) => setActualSpentStr(e.target.value)}
                  className="ops-nums mt-1 min-h-11 w-full rounded-xl border border-sand-300 px-3 text-sm font-bold outline-none focus:border-primary-500"
                  required
                />
              </div>
              <ReceiptImageUploader
                value={receiptUrlStr}
                onChange={setReceiptUrlStr}
                onUploadingChange={setReceiptUploading}
                disabled={submitting}
              />
              {reconcileError && (
                <div className="flex items-center gap-2 rounded-lg border border-danger-200 bg-kds-overdue-bg p-2.5 text-xs font-semibold text-danger-600">
                  <AlertTriangle className="h-4 w-4 shrink-0" />
                  <span>{reconcileError}</span>
                </div>
              )}
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setReconcileTarget(null)}
                  className="rounded-lg border border-sand-300 px-4 py-2 text-xs font-semibold"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting || receiptUploading}
                  className="cursor-pointer rounded-lg bg-primary-500 px-4 py-2 text-xs font-bold text-white hover:bg-primary-600 disabled:opacity-60"
                >
                  {receiptUploading ? 'Đang tải ảnh...' : submitting ? 'Đang lưu...' : 'Xác nhận hoàn ứng'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
export default ShiftSettlementView;
