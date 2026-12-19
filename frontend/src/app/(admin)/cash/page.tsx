'use client';

import * as React from 'react';
import {
  PlusCircle,
  Lock,
  Unlock,
  X,
  Search,
  CheckCircle2,
  AlertTriangle,
  Eye,
  Receipt,
  History,
} from 'lucide-react';
import { formatVND, generateIdempotencyKey } from '@/lib/utils';
import { ApiError } from '@/lib/api-client';
import { createStaffStompClient } from '@/lib/stomp';
import { useAuthStore } from '@/stores/useAuthStore';
import { AdminToast, useAdminToast, KpiCard, AdminPagination, useClientPagination } from '@/components/admin';
import { DenominationSummaryBadges } from '@/components/pos/CashDenominationCalculator';
import {
  ReceiptImageUploader,
  ReceiptPreviewButton,
} from '@/components/pos/ReceiptImageUploader';
import { adminOpsService, CashPayoutDto, CashShiftDto } from '@/services/adminOpsService';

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

export default function AdminCashPage() {
  const [currentShift, setCurrentShift] = React.useState<CashShiftDto | null>(null);
  const [history, setHistory] = React.useState<CashShiftDto[]>([]);
  const [, setLoading] = React.useState(true);
  const [errorMsg, setErrorMsg] = React.useState<string | null>(null);
  const [searchQuery, setSearchQuery] = React.useState('');
  const [activeTab, setActiveTab] = React.useState<'current' | 'history'>('current');
  const [detailShift, setDetailShift] = React.useState<CashShiftDto | null>(null);
  const [approvalNoteInput, setApprovalNoteInput] = React.useState('');
  const { toastMsg, showToast } = useAdminToast(3500);

  // Open Shift Modal
  const [openModal, setOpenModal] = React.useState(false);
  const [openingCashInput, setOpeningCashInput] = React.useState('2000000');
  const [openingNotes, setOpeningNotes] = React.useState('');
  const [submitting, setSubmitting] = React.useState(false);

  // Petty Cash Modal
  const [pettyCashModalOpen, setPettyCashModalOpen] = React.useState(false);
  const [pettyReason, setPettyReason] = React.useState('');
  const [pettyAmount, setPettyAmount] = React.useState('');
  const [pettySpender, setPettySpender] = React.useState('');
  const [pettyKey, setPettyKey] = React.useState('');

  // Reconcile Receipt Modal (UC_MGR_06)
  const [reconcileTarget, setReconcileTarget] = React.useState<CashPayoutDto | null>(null);
  const [actualSpentInput, setActualSpentInput] = React.useState('');
  const [receiptUrlInput, setReceiptUrlInput] = React.useState('');
  const [receiptUploading, setReceiptUploading] = React.useState(false);

  // Settle Shift Modal
  const [shiftCloseModalOpen, setShiftCloseModalOpen] = React.useState(false);
  const [actualCashCount, setActualCashCount] = React.useState('');
  const [discrepancyReason, setDiscrepancyReason] = React.useState('');
  const [settleKey, setSettleKey] = React.useState('');

  const loadData = React.useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const [shiftRes, historyRes] = await Promise.allSettled([
        adminOpsService.getCurrentShift(),
        adminOpsService.getShiftHistory(),
      ]);

      if (shiftRes.status === 'fulfilled') {
        setCurrentShift(shiftRes.value);
      } else if (shiftRes.reason instanceof ApiError && shiftRes.reason.status === 404) {
        setCurrentShift(null);
      } else {
        setErrorMsg(
          shiftRes.reason instanceof Error ? shiftRes.reason.message : 'Không thể tải ca thu ngân.'
        );
      }

      if (historyRes.status === 'fulfilled') {
        setHistory(historyRes.value);
      }
    } finally {
      setLoading(false);
    }
  }, []);

  React.useEffect(() => {
    void loadData();
  }, [loadData]);

  // STOMP realtime + Reconnect REST sync
  React.useEffect(() => {
    const token = useAuthStore.getState().getAccessToken();
    if (!token) return;
    let cancelled = false;
    const client = createStaffStompClient(token);
    client.onConnect = () => {
      if (!cancelled) void loadData();
      client.subscribe('/topic/manager/shifts', () => {
        if (!cancelled) void loadData();
      });
    };
    client.activate();
    return () => {
      cancelled = true;
      void client.deactivate();
    };
  }, [loadData]);

  const handleOpenShift = async (e: React.FormEvent) => {
    e.preventDefault();
    const amount = Number.parseInt(openingCashInput.replace(/\D/g, ''), 10);
    if (Number.isNaN(amount) || amount < 0) {
      showToast('Số tiền quỹ đầu ca không hợp lệ.');
      return;
    }
    setSubmitting(true);
    try {
      const created = await adminOpsService.openShift(amount, openingNotes.trim() || undefined);
      setCurrentShift(created);
      setOpenModal(false);
      setOpeningNotes('');
      showToast(`Đã mở ca mới & niêm phong quỹ ${formatVND(amount)}`);
      void loadData();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể mở ca thu ngân.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleCreatePayout = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!currentShift) return;
    const amount = Number.parseInt(pettyAmount.replace(/\D/g, ''), 10);
    if (Number.isNaN(amount) || amount <= 0 || !pettyReason.trim()) {
      showToast('Vui lòng nhập đầy đủ số tiền (>0) và lý do chi.');
      return;
    }
    setSubmitting(true);
    try {
      const updated = await adminOpsService.recordPayout(
        {
          shiftId: currentShift.id,
          amount,
          note: pettyReason.trim(),
          spenderName: pettySpender.trim() || undefined,
        },
        pettyKey || generateIdempotencyKey()
      );
      setCurrentShift(updated);
      setPettyCashModalOpen(false);
      setPettyReason('');
      setPettyAmount('');
      setPettySpender('');
      showToast(`Đã duyệt chi két khẩn cấp ${formatVND(amount)}`);
      void loadData();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể tạo phiếu chi.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleReconcilePayout = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!reconcileTarget) return;
    const actual = Number.parseInt(actualSpentInput.replace(/\D/g, ''), 10);
    if (Number.isNaN(actual) || actual < 0) {
      showToast('Số tiền thực chi không hợp lệ.');
      return;
    }
    setSubmitting(true);
    try {
      const updated = await adminOpsService.reconcilePayout(reconcileTarget.id, {
        actualSpentAmount: actual,
        receiptImageUrl: receiptUrlInput.trim() || undefined,
        receiptStatus: 'RECONCILED',
      });
      setCurrentShift(updated);
      setReconcileTarget(null);
      const refundBack = reconcileTarget.amount - actual;
      showToast(
        refundBack > 0
          ? `Đã hoàn ứng ${formatVND(refundBack)} vào két & lưu hóa đơn.`
          : 'Đã cập nhật chứng từ phiếu chi.'
      );
      void loadData();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể hoàn ứng phiếu chi.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleSettleShift = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!currentShift) return;
    const actual = Number.parseInt(actualCashCount.replace(/\D/g, ''), 10);
    if (Number.isNaN(actual) || actual < 0) {
      showToast('Vui lòng nhập số tiền kiểm đếm thực tế hợp lệ.');
      return;
    }
    const diff = actual - (currentShift.expectedCashInDrawer ?? 0);
    if (diff !== 0 && !discrepancyReason.trim()) {
      showToast('Số tiền thực tế đang lệch két — bắt buộc nhập biên bản giải trình.');
      return;
    }
    setSubmitting(true);
    try {
      const settled = await adminOpsService.settleShift(
        {
          shiftId: currentShift.id,
          actualCountedCash: actual,
          discrepancyReason: discrepancyReason.trim() || undefined,
        },
        settleKey || generateIdempotencyKey()
      );
      setCurrentShift(settled);
      setShiftCloseModalOpen(false);
      setDiscrepancyReason('');
      showToast(
        settled.status === 'CLOSED'
          ? 'Đã chốt & niêm phong ca thu ngân thành công!'
          : 'Ca đã gửi biên bản chênh lệch chờ Quản lý ký duyệt.'
      );
      void loadData();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể chốt ca thu ngân.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleApprovePendingShift = async (shiftId: string, note?: string) => {
    setSubmitting(true);
    try {
      await adminOpsService.approveShift(
        shiftId,
        note?.trim() || 'Quản lý đã kiểm toán biên bản chênh lệch'
      );
      showToast('Đã phê duyệt & đóng băng ca thu ngân.');
      setDetailShift(null);
      setApprovalNoteInput('');
      void loadData();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể phê duyệt ca.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleApprovePayout = async (payoutId: string) => {
    setSubmitting(true);
    try {
      const updated = await adminOpsService.approvePayout(payoutId);
      setCurrentShift(updated);
      showToast('Đã phê duyệt phiếu chi khẩn cấp.');
      void loadData();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể phê duyệt phiếu chi.');
    } finally {
      setSubmitting(false);
    }
  };

  const payouts = currentShift?.payoutLogs ?? [];
  const filteredPayouts = React.useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (!q) return payouts;
    return payouts.filter(
      (p) =>
        p.note.toLowerCase().includes(q) ||
        p.spenderName.toLowerCase().includes(q) ||
        p.receiptStatus.toLowerCase().includes(q)
    );
  }, [payouts, searchQuery]);

  const hasTypedActualCash = actualCashCount.trim().length > 0;
  const parsedActualCash = hasTypedActualCash ? Number.parseInt(actualCashCount.replace(/\D/g, ''), 10) : null;
  const liveDiscrepancy =
    currentShift && parsedActualCash !== null && !Number.isNaN(parsedActualCash)
      ? parsedActualCash - (currentShift.expectedCashInDrawer ?? 0)
      : 0;

  const payoutsPagination = useClientPagination(filteredPayouts, 10);
  const historyPagination = useClientPagination(history, 10);

  return (
    <div className="p-4 sm:p-6 lg:p-8 max-w-7xl mx-auto space-y-6">
      {/* Header */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Két Tiền &amp; Chốt Ca</h1>

        <div className="flex items-center gap-2.5 shrink-0">
          {(!currentShift || currentShift.status !== 'OPEN') && (
            <button
              type="button"
              onClick={() => setOpenModal(true)}
              className="inline-flex items-center gap-2 whitespace-nowrap px-4 py-2 bg-emerald-700 hover:bg-emerald-800 text-white rounded-lg text-xs font-bold shadow-xs cursor-pointer"
            >
              <Unlock className="h-4 w-4" />
              Mở Ca Mới
            </button>
          )}

          {currentShift?.status === 'OPEN' && (
            <>
              <button
                type="button"
                onClick={() => {
                  setPettyKey(generateIdempotencyKey());
                  setPettyCashModalOpen(true);
                }}
                className="inline-flex items-center gap-2 whitespace-nowrap px-4 py-2 bg-amber-600 hover:bg-amber-700 text-white rounded-lg text-xs font-bold shadow-xs cursor-pointer"
              >
                <PlusCircle className="h-4 w-4" />
                Tạo Phiếu Chi
              </button>
              <button
                type="button"
                onClick={() => {
                  setSettleKey(generateIdempotencyKey());
                  setActualCashCount('');
                  setDiscrepancyReason('');
                  setShiftCloseModalOpen(true);
                }}
                className="inline-flex items-center gap-2 whitespace-nowrap px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold shadow-xs cursor-pointer"
              >
                <Lock className="h-4 w-4" />
                Chốt Ca
              </button>
            </>
          )}
        </div>
      </div>

      {/* Tabs */}
      <div className="flex items-center gap-2 border-b border-ops-border">
        <button
          type="button"
          onClick={() => setActiveTab('current')}
          className={`px-4 py-2.5 text-xs font-bold border-b-2 transition-colors cursor-pointer ${
            activeTab === 'current'
              ? 'border-ops-brand text-ops-brand'
              : 'border-transparent text-ops-muted hover:text-ops-ink'
          }`}
        >
          <Receipt className="h-3.5 w-3.5 inline mr-1.5" />
          Ca Hiện Tại
        </button>
        <button
          type="button"
          onClick={() => setActiveTab('history')}
          className={`px-4 py-2.5 text-xs font-bold border-b-2 transition-colors cursor-pointer ${
            activeTab === 'history'
              ? 'border-ops-brand text-ops-brand'
              : 'border-transparent text-ops-muted hover:text-ops-ink'
          }`}
        >
          <History className="h-3.5 w-3.5 inline mr-1.5" />
          Lịch Sử & Duyệt Lệch Két ({history.length})
        </button>
      </div>

      {errorMsg && (
        <div className="p-4 rounded-xl bg-rose-50 border border-rose-200 text-rose-800 text-sm font-medium">
          {errorMsg}
        </div>
      )}

      {activeTab === 'current' ? (
        !currentShift ? (
          <div className="bg-white border border-ops-border rounded-xl p-10 text-center space-y-3">
            <Lock className="h-10 w-10 text-ops-muted mx-auto" />
            <h2 className="text-lg font-bold text-ops-ink">Chưa có ca thu ngân nào được mở hôm nay</h2>
            <p className="text-sm text-ops-muted max-w-md mx-auto">
              Nhấn &quot;Mở Ca Mới&quot; để niêm phong tiền quỹ đầu ca và bắt đầu ghi nhận doanh thu, phiếu chi két.
            </p>
            <button
              type="button"
              onClick={() => setOpenModal(true)}
              className="inline-flex items-center gap-2 px-5 py-2.5 bg-emerald-700 hover:bg-emerald-800 text-white rounded-lg text-xs font-bold cursor-pointer"
            >
              <Unlock className="h-4 w-4" />
              Mở Ca & Niêm Phong Két
            </button>
          </div>
        ) : (
          <>
            {/* Status Banner */}
            <div className="bg-white border border-ops-border rounded-xl p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
              <div className="flex items-center gap-3">
                <span
                  className={`px-2.5 py-1 rounded-full text-xs font-mono font-bold border ${
                    currentShift.status === 'OPEN'
                      ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                      : currentShift.status === 'PENDING_APPROVAL'
                      ? 'bg-amber-50 text-amber-800 border-amber-300'
                      : 'bg-stone-100 text-stone-700 border-stone-300'
                  }`}
                >
                  {currentShift.status === 'OPEN'
                    ? 'ĐANG MỞ CA'
                    : currentShift.status === 'PENDING_APPROVAL'
                    ? 'CHỜ DUYỆT CHÊNH LỆCH'
                    : 'ĐÃ ĐÓNG CA'}
                </span>
                <div className="text-xs text-ops-muted">
                  Thu ngân: <strong className="text-ops-ink">{currentShift.cashierName}</strong> · Bắt đầu:{' '}
                  <strong className="text-ops-ink">{formatTimeVn(currentShift.startTime)}</strong>
                  {currentShift.endTime && (
                    <>
                      {' '}
                      · Kết thúc: <strong className="text-ops-ink">{formatTimeVn(currentShift.endTime)}</strong>
                    </>
                  )}
                </div>
              </div>

              {currentShift.status === 'PENDING_APPROVAL' && (
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => {
                      setApprovalNoteInput('');
                      setDetailShift(currentShift);
                    }}
                    className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-white border border-ops-border hover:bg-ops-bg text-ops-ink text-xs font-bold rounded-lg cursor-pointer"
                  >
                    <Eye className="h-4 w-4" />
                    Xem chi tiết
                  </button>
                  <button
                    type="button"
                    disabled={submitting}
                    onClick={() => void handleApprovePendingShift(currentShift.id)}
                    className="inline-flex items-center gap-1.5 px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white text-xs font-bold rounded-lg cursor-pointer"
                  >
                    <CheckCircle2 className="h-4 w-4" />
                    Ký Duyệt Đóng Ca
                  </button>
                </div>
              )}
            </div>

            {/* KPI Grid */}
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
              <KpiCard
                title="Quỹ Đầu Ca + Thu Tiền Mặt"
                value={formatVND(currentShift.openingCash + (currentShift.cashSales ?? 0) + currentShift.depositCashCollected)}
              />
              <KpiCard
                title="Tổng Chi Két Nội Bộ"
                value={formatVND(currentShift.cashRefundsOrPayouts)}
                badge={{ text: `${payouts.length} phiếu`, variant: 'warning' }}
              />
              <KpiCard
                title="Tiền Mặt Dự Kiến Trong Két"
                value={formatVND(currentShift.expectedCashInDrawer ?? 0)}
                badge={{ text: 'Sổ cái', variant: 'success' }}
              />
              <KpiCard
                title="Doanh Thu VietQR & Thẻ"
                value={formatVND(currentShift.qrAndCardSales)}
              />
            </div>

            {/* Payout Ledger */}
            <div className="bg-white border border-ops-border rounded-xl p-5 space-y-4">
              <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <h2 className="text-base font-bold text-ops-ink">Sổ Nhật Ký Chi Két</h2>
                <div className="relative w-full sm:w-64">
                  <Search className="h-4 w-4 text-ops-muted absolute left-3 top-1/2 -translate-y-1/2" />
                  <input
                    type="text"
                    value={searchQuery}
                    onChange={(e) => setSearchQuery(e.target.value)}
                    placeholder="Tìm lý do, người đi mua..."
                    className="w-full pl-9 pr-3 py-2 text-xs bg-ops-bg border border-ops-border rounded-lg focus:outline-none focus:border-ops-brand"
                  />
                </div>
              </div>

              <div className="overflow-x-auto">
                <table className="w-full text-left border-collapse text-xs">
                  <thead>
                    <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
                      <th className="py-2.5 px-3">Thời gian</th>
                      <th className="py-2.5 px-3">Mục đích chi</th>
                      <th className="py-2.5 px-3">Người chi</th>
                      <th className="py-2.5 px-3 text-right">Tạm ứng</th>
                      <th className="py-2.5 px-3 text-right">Thực chi</th>
                      <th className="py-2.5 px-3">Chứng từ</th>
                      <th className="py-2.5 px-3 text-right">Thao tác</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-ops-border">
                    {payoutsPagination.pageItems.length === 0 ? (
                      <tr>
                        <td colSpan={7} className="py-8 text-center text-ops-muted">
                          Chưa có phiếu chi khẩn cấp nào trong ca này.
                        </td>
                      </tr>
                    ) : (
                      payoutsPagination.pageItems.map((p) => (
                        <tr key={p.id} className="hover:bg-ops-bg/60">
                          <td className="py-3 px-3 font-mono text-ops-muted">{formatTimeVn(p.createdAt)}</td>
                          <td className="py-3 px-3 font-medium text-ops-ink">{p.note}</td>
                          <td className="py-3 px-3 text-ops-ink">{p.spenderName}</td>
                          <td className="py-3 px-3 text-right font-mono font-bold text-rose-700">
                            -{formatVND(p.amount)}
                          </td>
                          <td className="py-3 px-3 text-right font-mono text-ops-ink">
                            {p.actualSpentAmount != null ? formatVND(p.actualSpentAmount) : '—'}
                          </td>
                          <td className="py-3 px-3">
                            <div className="flex items-center gap-1.5">
                              <span
                                className={`px-2 py-0.5 rounded-full text-[11px] font-semibold border ${
                                  p.receiptStatus === 'RECONCILED'
                                    ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                                    : 'bg-amber-50 text-amber-800 border-amber-200'
                                }`}
                              >
                                {p.receiptStatus === 'RECONCILED' ? 'Đã hoàn ứng' : 'Chờ hóa đơn'}
                              </span>
                              <ReceiptPreviewButton url={p.receiptImageUrl} />
                            </div>
                          </td>
                          <td className="py-3 px-3 text-right space-x-1.5">
                            {currentShift.status === 'OPEN' && !p.approvedByName && (
                              <button
                                type="button"
                                disabled={submitting}
                                onClick={() => void handleApprovePayout(p.id)}
                                className="px-2.5 py-1 bg-emerald-50 border border-emerald-200 hover:bg-emerald-100 rounded text-[11px] font-bold text-emerald-800 cursor-pointer"
                              >
                                Duyệt chi
                              </button>
                            )}
                            {currentShift.status === 'OPEN' && p.receiptStatus !== 'RECONCILED' && (
                              <button
                                type="button"
                                onClick={() => {
                                  setReconcileTarget(p);
                                  setActualSpentInput(String(p.amount));
                                  setReceiptUrlInput(p.receiptImageUrl ?? '');
                                }}
                                className="px-2.5 py-1 bg-white border border-ops-border hover:bg-ops-bg rounded text-[11px] font-bold text-ops-brand cursor-pointer"
                              >
                                Hoàn ứng / HĐ
                              </button>
                            )}
                          </td>
                        </tr>
                      ))
                    )}
                  </tbody>
                </table>
              </div>
              <AdminPagination
                page={payoutsPagination.page}
                totalPages={payoutsPagination.totalPages}
                totalItems={payoutsPagination.totalItems}
                pageSize={payoutsPagination.pageSize}
                onPageChange={payoutsPagination.setPage}
                onPageSizeChange={payoutsPagination.setPageSize}
                itemLabel="phiếu chi"
              />
            </div>
            {/* Bảng kê mệnh giá & Nhật ký mở két */}
            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              <div className="bg-white border border-ops-border rounded-xl p-5 space-y-3">
                <h2 className="text-sm font-bold text-ops-ink">Bảng Kê Mệnh Giá Tiền Mặt</h2>
                <div>
                  <p className="text-[11px] font-semibold uppercase text-ops-muted mb-1.5">Đầu ca</p>
                  <DenominationSummaryBadges denominations={currentShift.openingDenominations} />
                </div>
                <div className="border-t border-ops-border pt-3">
                  <p className="text-[11px] font-semibold uppercase text-ops-muted mb-1.5">Cuối ca</p>
                  <DenominationSummaryBadges denominations={currentShift.closingDenominations} />
                </div>
              </div>

              <div className="bg-white border border-ops-border rounded-xl p-5 space-y-3">
                <h2 className="text-sm font-bold text-ops-ink">
                  Nhật Ký Mở Két ({currentShift.drawerEvents?.length ?? 0})
                </h2>
                {!currentShift.drawerEvents || currentShift.drawerEvents.length === 0 ? (
                  <p className="text-xs text-ops-muted">Chưa có thao tác mở két không gắn hóa đơn trong ca này.</p>
                ) : (
                  <ul className="divide-y divide-ops-border text-xs">
                    {currentShift.drawerEvents.map((ev) => (
                      <li key={ev.id} className="py-2 flex items-start justify-between gap-2">
                        <div>
                          <p className="font-semibold text-ops-ink">{ev.reason}</p>
                          <p className="text-[11px] text-ops-muted">
                            {ev.actorName}
                            {ev.approverName ? ` · Duyệt: ${ev.approverName}` : ''}
                          </p>
                        </div>
                        <span className="font-mono text-[11px] text-ops-muted shrink-0">
                          {formatTimeVn(ev.createdAt)}
                        </span>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            </div>
          </>
        )
      ) : (
        /* History & Pending Approvals Tab */
        <div className="bg-white border border-ops-border rounded-xl p-5 overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs">
            <thead>
              <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
                <th className="py-2.5 px-3">Thời gian ca</th>
                <th className="py-2.5 px-3">Thu ngân</th>
                <th className="py-2.5 px-3 text-right">Dự kiến két</th>
                <th className="py-2.5 px-3 text-right">Thực đếm</th>
                <th className="py-2.5 px-3 text-right">Chênh lệch</th>
                <th className="py-2.5 px-3">Trạng thái</th>
                <th className="py-2.5 px-3 text-right">Duyệt</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-ops-border">
              {historyPagination.pageItems.length === 0 ? (
                <tr>
                  <td colSpan={7} className="py-8 text-center text-ops-muted">
                    Chưa có lịch sử ca thu ngân nào.
                  </td>
                </tr>
              ) : (
                historyPagination.pageItems.map((s) => (
                  <tr key={s.id} className="hover:bg-ops-bg/60">
                    <td className="py-3 px-3 font-mono text-ops-muted">
                      {formatTimeVn(s.startTime)} → {formatTimeVn(s.endTime)}
                    </td>
                    <td className="py-3 px-3 font-semibold text-ops-ink">{s.cashierName}</td>
                    <td className="py-3 px-3 text-right font-mono">{formatVND(s.expectedCashInDrawer ?? 0)}</td>
                    <td className="py-3 px-3 text-right font-mono">
                      {s.actualCountedCash != null ? formatVND(s.actualCountedCash) : '—'}
                    </td>
                    <td
                      className={`py-3 px-3 text-right font-mono font-bold ${
                        (s.discrepancy ?? 0) === 0
                          ? 'text-emerald-700'
                          : (s.discrepancy ?? 0) < 0
                          ? 'text-rose-700'
                          : 'text-amber-700'
                      }`}
                    >
                      {s.discrepancy != null ? formatVND(s.discrepancy) : '—'}
                      {s.discrepancyReason && (
                        <span className="block text-[10px] font-sans font-normal text-ops-muted truncate max-w-[200px] ml-auto">
                          {s.discrepancyReason}
                        </span>
                      )}
                    </td>
                    <td className="py-3 px-3">
                      <span
                        className={`px-2 py-0.5 rounded-full text-[11px] font-semibold border ${
                          s.status === 'OPEN'
                            ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                            : s.status === 'PENDING_APPROVAL'
                            ? 'bg-amber-50 text-amber-800 border-amber-300'
                            : 'bg-stone-100 text-stone-700 border-stone-200'
                        }`}
                      >
                        {s.status === 'OPEN'
                          ? 'Đang mở'
                          : s.status === 'PENDING_APPROVAL'
                          ? 'Chờ duyệt'
                          : 'Đã đóng'}
                      </span>
                    </td>
                    <td className="py-3 px-3 text-right">
                      <div className="inline-flex items-center justify-end gap-1.5">
                        <button
                          type="button"
                          onClick={() => {
                            setApprovalNoteInput('');
                            setDetailShift(s);
                          }}
                          className="inline-flex items-center gap-1 px-2.5 py-1 bg-white border border-ops-border hover:bg-ops-bg text-ops-ink rounded text-[11px] font-semibold cursor-pointer"
                        >
                          <Eye className="h-3.5 w-3.5" />
                          Chi tiết
                        </button>
                        {s.status === 'PENDING_APPROVAL' && (
                          <button
                            type="button"
                            disabled={submitting}
                            onClick={() => void handleApprovePendingShift(s.id)}
                            className="px-3 py-1 bg-ops-brand hover:bg-ops-brand-dark text-white rounded text-[11px] font-bold cursor-pointer"
                          >
                            Ký Duyệt
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
          <AdminPagination
            page={historyPagination.page}
            totalPages={historyPagination.totalPages}
            totalItems={historyPagination.totalItems}
            pageSize={historyPagination.pageSize}
            onPageChange={historyPagination.setPage}
            onPageSizeChange={historyPagination.setPageSize}
            itemLabel="ca thu ngân"
          />
        </div>
      )}

      {/* Modal Mở Ca Mới */}
      {openModal && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">Mở Ca Thu Ngân & Niêm Phong Quỹ Đầu Ca</h3>
              <button type="button" onClick={() => setOpenModal(false)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleOpenShift} className="space-y-4">
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Số tiền mặt quỹ đầu ca (VND)</label>
                <input
                  type="number"
                  min={0}
                  step={1000}
                  value={openingCashInput}
                  onChange={(e) => setOpeningCashInput(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm"
                  required
                />
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Ghi chú niêm phong</label>
                <input
                  type="text"
                  value={openingNotes}
                  onChange={(e) => setOpeningNotes(e.target.value)}
                  placeholder="VD: Ca tối — đủ tiền lẻ thối khách"
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-sm"
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setOpenModal(false)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting}
                  className="px-4 py-2 bg-emerald-700 hover:bg-emerald-800 text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  {submitting ? 'Đang mở...' : 'Xác Nhận Mở Ca'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Modal Phiếu Chi Khẩn Cấp */}
      {pettyCashModalOpen && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">Tạo & Duyệt Phiếu Chi Két Khẩn Cấp</h3>
              <button type="button" onClick={() => setPettyCashModalOpen(false)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleCreatePayout} className="space-y-3">
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Số tiền tạm ứng (VND)</label>
                <input
                  type="number"
                  min={1000}
                  step={1000}
                  value={pettyAmount}
                  onChange={(e) => setPettyAmount(e.target.value)}
                  placeholder="350000"
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm"
                  required
                />
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Người đi mua / Nhận tiền</label>
                <input
                  type="text"
                  value={pettySpender}
                  onChange={(e) => setPettySpender(e.target.value)}
                  placeholder="VD: Nguyễn Văn Tuấn (Bếp trưởng)"
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Mục đích chi</label>
                <textarea
                  rows={2}
                  value={pettyReason}
                  onChange={(e) => setPettyReason(e.target.value)}
                  placeholder="VD: Mua gấp đá bi + rau thơm bổ sung giờ cao điểm"
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-sm"
                  required
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setPettyCashModalOpen(false)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting}
                  className="px-4 py-2 bg-amber-600 hover:bg-amber-700 text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  {submitting ? 'Đang lưu...' : 'Duyệt Xuất Két'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Modal Hoàn Ứng & Hóa Đơn */}
      {reconcileTarget && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">Hoàn Ứng & Đính Kèm Hóa Đơn Bán Lẻ</h3>
              <button type="button" onClick={() => setReconcileTarget(null)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleReconcilePayout} className="space-y-3">
              <div className="p-3 bg-ops-bg rounded-lg text-xs">
                <div>Phiếu chi: <strong>{reconcileTarget.note}</strong></div>
                <div>Số tiền đã tạm ứng: <strong className="font-mono">{formatVND(reconcileTarget.amount)}</strong></div>
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Số tiền thực chi trên hóa đơn (VND)</label>
                <input
                  type="number"
                  min={0}
                  max={reconcileTarget.amount}
                  value={actualSpentInput}
                  onChange={(e) => setActualSpentInput(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm"
                  required
                />
              </div>
              <ReceiptImageUploader
                value={receiptUrlInput}
                onChange={setReceiptUrlInput}
                onUploadingChange={setReceiptUploading}
                disabled={submitting}
              />
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setReconcileTarget(null)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting || receiptUploading}
                  className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer disabled:opacity-60"
                >
                  {receiptUploading ? 'Đang tải ảnh...' : submitting ? 'Đang lưu...' : 'Xác Nhận Hoàn Ứng'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Modal Đối Soát & Chốt Ca */}
      {shiftCloseModalOpen && currentShift && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">Đối Soát Két Tiền & Chốt Ca</h3>
              <button type="button" onClick={() => setShiftCloseModalOpen(false)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleSettleShift} className="space-y-4">
              <div className="p-3 rounded-lg bg-ops-bg border border-ops-border text-xs space-y-1">
                <div className="flex justify-between">
                  <span className="text-ops-muted">Tiền mặt sổ cái dự kiến:</span>
                  <strong className="font-mono text-ops-ink">{formatVND(currentShift.expectedCashInDrawer ?? 0)}</strong>
                </div>
                <div className="flex justify-between">
                  <span className="text-ops-muted">Chênh lệch tạm tính:</span>
                  <strong
                    className={`font-mono ${
                      !hasTypedActualCash
                        ? 'text-ops-muted'
                        : liveDiscrepancy === 0
                        ? 'text-emerald-700'
                        : 'text-rose-700'
                    }`}
                  >
                    {!hasTypedActualCash
                      ? 'Nhập tiền thực đếm'
                      : liveDiscrepancy > 0
                      ? `+${formatVND(liveDiscrepancy)}`
                      : formatVND(liveDiscrepancy)}
                  </strong>
                </div>
              </div>

              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Tiền mặt kiểm đếm thực tế (VND)</label>
                <input
                  type="number"
                  min={0}
                  value={actualCashCount}
                  onChange={(e) => setActualCashCount(e.target.value)}
                  placeholder="Tự kiểm đếm và nhập chính xác số tiền mặt trong két..."
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm font-bold"
                  required
                />
              </div>

              {hasTypedActualCash && liveDiscrepancy !== 0 && (
                <div className="p-3 rounded-lg bg-amber-50 border border-amber-300 space-y-2">
                  <div className="flex items-center gap-1.5 text-xs font-bold text-amber-900">
                    <AlertTriangle className="h-4 w-4" />
                    Bắt buộc lập biên bản giải trình chênh lệch
                  </div>
                  <textarea
                    rows={3}
                    value={discrepancyReason}
                    onChange={(e) => setDiscrepancyReason(e.target.value)}
                    placeholder="Ghi rõ nguyên nhân lệch (thối nhầm, thu thiếu...), người chịu trách nhiệm & phương án xử lý..."
                    className="w-full px-3 py-2 bg-white border border-amber-300 rounded-lg text-xs"
                    required
                  />
                </div>
              )}

              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setShiftCloseModalOpen(false)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting}
                  className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  {submitting ? 'Đang chốt ca...' : 'Ký Chốt & Niêm Phong Ca'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Modal Xem Chi Tiết Biên Bản Chốt Ca & Ký Duyệt */}
      {detailShift && (
        <div
          className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4"
          onClick={() => setDetailShift(null)}
        >
          <div
            className="bg-white border border-ops-border rounded-2xl shadow-2xl w-full max-w-2xl max-h-[90vh] flex flex-col overflow-hidden"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between border-b border-ops-border px-6 py-4">
              <div>
                <h3 className="text-base font-bold text-ops-ink">
                  Chi Tiết Biên Bản Ca — {detailShift.cashierName}
                </h3>
                <p className="text-xs text-ops-muted font-mono mt-0.5">
                  {formatTimeVn(detailShift.startTime)} → {formatTimeVn(detailShift.endTime)}
                </p>
              </div>
              <button
                type="button"
                onClick={() => setDetailShift(null)}
                className="text-ops-muted hover:text-ops-ink cursor-pointer"
                aria-label="Đóng chi tiết ca"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            <div className="p-6 overflow-y-auto space-y-5 text-xs">
              {/* Tổng hợp dòng tiền đối soát */}
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                <div className="rounded-xl border border-ops-border bg-ops-bg/60 p-3">
                  <p className="text-[11px] text-ops-muted">Quỹ đầu ca</p>
                  <p className="font-mono font-bold text-sm text-ops-ink mt-1">
                    {formatVND(detailShift.openingCash)}
                  </p>
                </div>
                <div className="rounded-xl border border-ops-border bg-ops-bg/60 p-3">
                  <p className="text-[11px] text-ops-muted">Dự kiến sổ cái</p>
                  <p className="font-mono font-bold text-sm text-ops-ink mt-1">
                    {formatVND(detailShift.expectedCashInDrawer ?? 0)}
                  </p>
                </div>
                <div className="rounded-xl border border-ops-border bg-ops-bg/60 p-3">
                  <p className="text-[11px] text-ops-muted">Thực đếm</p>
                  <p className="font-mono font-bold text-sm text-ops-ink mt-1">
                    {detailShift.actualCountedCash != null
                      ? formatVND(detailShift.actualCountedCash)
                      : '—'}
                  </p>
                </div>
                <div className="rounded-xl border border-ops-border bg-ops-bg/60 p-3">
                  <p className="text-[11px] text-ops-muted">Chênh lệch</p>
                  <p
                    className={`font-mono font-bold text-sm mt-1 ${
                      (detailShift.discrepancy ?? 0) === 0
                        ? 'text-emerald-700'
                        : (detailShift.discrepancy ?? 0) < 0
                        ? 'text-rose-700'
                        : 'text-amber-700'
                    }`}
                  >
                    {detailShift.discrepancy != null ? formatVND(detailShift.discrepancy) : '—'}
                  </p>
                </div>
              </div>

              {/* Chi tiết doanh thu & chi két */}
              <div className="rounded-xl border border-ops-border p-4 space-y-2">
                <div className="flex justify-between">
                  <span className="text-ops-muted">Doanh thu tiền mặt</span>
                  <strong className="font-mono">{formatVND(detailShift.cashSales ?? 0)}</strong>
                </div>
                <div className="flex justify-between">
                  <span className="text-ops-muted">Thu cọc đặt bàn tiền mặt</span>
                  <strong className="font-mono">{formatVND(detailShift.depositCashCollected)}</strong>
                </div>
                <div className="flex justify-between">
                  <span className="text-ops-muted">Tổng chi két nội bộ</span>
                  <strong className="font-mono text-rose-700">
                    -{formatVND(detailShift.cashRefundsOrPayouts)}
                  </strong>
                </div>
                <div className="flex justify-between border-t border-ops-border pt-2">
                  <span className="text-ops-muted">Doanh thu VietQR &amp; Thẻ</span>
                  <strong className="font-mono">{formatVND(detailShift.qrAndCardSales)}</strong>
                </div>
                <div className="flex justify-between">
                  <span className="text-ops-muted">
                    Tổng doanh thu ca ({detailShift.totalOrdersSettled} hóa đơn)
                  </span>
                  <strong className="font-mono text-ops-ink">
                    {formatVND(detailShift.totalRevenue ?? 0)}
                  </strong>
                </div>
              </div>

              {/* Lý do giải trình chênh lệch & ghi chú */}
              {(detailShift.discrepancyReason || detailShift.notes || detailShift.verifiedByName) && (
                <div className="rounded-xl border border-amber-200 bg-amber-50/70 p-4 space-y-1.5">
                  {detailShift.discrepancyReason && (
                    <p className="text-amber-950">
                      <strong>Giải trình chênh lệch:</strong> {detailShift.discrepancyReason}
                    </p>
                  )}
                  {detailShift.notes && (
                    <p className="text-ops-ink">
                      <strong>Ghi chú ca:</strong> {detailShift.notes}
                    </p>
                  )}
                  {detailShift.verifiedByName && (
                    <p className="text-emerald-800">
                      <strong>Người duyệt:</strong> {detailShift.verifiedByName}
                    </p>
                  )}
                </div>
              )}

              {/* Bảng kê mệnh giá */}
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div className="rounded-xl border border-ops-border p-3.5 space-y-1.5">
                  <p className="text-[11px] font-bold uppercase text-ops-muted">Mệnh giá đầu ca</p>
                  <DenominationSummaryBadges denominations={detailShift.openingDenominations} />
                </div>
                <div className="rounded-xl border border-ops-border p-3.5 space-y-1.5">
                  <p className="text-[11px] font-bold uppercase text-ops-muted">Mệnh giá cuối ca</p>
                  <DenominationSummaryBadges denominations={detailShift.closingDenominations} />
                </div>
              </div>

              {/* Danh sách phiếu chi */}
              <div className="rounded-xl border border-ops-border p-4 space-y-2">
                <p className="text-[11px] font-bold uppercase text-ops-muted">
                  Phiếu chi két ({detailShift.payoutLogs.length})
                </p>
                {detailShift.payoutLogs.length === 0 ? (
                  <p className="text-ops-muted">Không có phiếu chi trong ca này.</p>
                ) : (
                  <ul className="divide-y divide-ops-border">
                    {detailShift.payoutLogs.map((p) => (
                      <li key={p.id} className="py-2 flex items-center justify-between gap-2">
                        <div>
                          <p className="font-semibold text-ops-ink">{p.note}</p>
                          <p className="text-[11px] text-ops-muted">
                            {p.spenderName} · {formatTimeVn(p.createdAt)}
                            {p.approvedByName ? ` · Duyệt: ${p.approvedByName}` : ''}
                          </p>
                        </div>
                        <div className="flex items-center gap-2 shrink-0">
                          <ReceiptPreviewButton url={p.receiptImageUrl} />
                          <strong className="font-mono text-rose-700">
                            -{formatVND(p.actualSpentAmount ?? p.amount)}
                          </strong>
                        </div>
                      </li>
                    ))}
                  </ul>
                )}
              </div>

              {/* Nhật ký mở két */}
              <div className="rounded-xl border border-ops-border p-4 space-y-2">
                <p className="text-[11px] font-bold uppercase text-ops-muted">
                  Nhật ký mở két ({detailShift.drawerEvents?.length ?? 0})
                </p>
                {!detailShift.drawerEvents || detailShift.drawerEvents.length === 0 ? (
                  <p className="text-ops-muted">Không có lượt mở két thủ công.</p>
                ) : (
                  <ul className="divide-y divide-ops-border">
                    {detailShift.drawerEvents.map((ev) => (
                      <li key={ev.id} className="py-2 flex items-center justify-between gap-2">
                        <div>
                          <p className="font-semibold text-ops-ink">{ev.reason}</p>
                          <p className="text-[11px] text-ops-muted">{ev.actorName}</p>
                        </div>
                        <span className="font-mono text-[11px] text-ops-muted shrink-0">
                          {formatTimeVn(ev.createdAt)}
                        </span>
                      </li>
                    ))}
                  </ul>
                )}
              </div>

              {/* Khu vực Ký duyệt nếu đang PENDING_APPROVAL */}
              {detailShift.status === 'PENDING_APPROVAL' && (
                <div className="rounded-xl border border-ops-brand/30 bg-ops-bg/60 p-4 space-y-3">
                  <div>
                    <label className="block text-xs font-bold text-ops-ink mb-1">
                      Ghi chú phê duyệt của Quản lý (tuỳ chọn)
                    </label>
                    <input
                      type="text"
                      value={approvalNoteInput}
                      onChange={(e) => setApprovalNoteInput(e.target.value)}
                      placeholder="VD: Đã đối chiếu camera quầy & xác nhận biên bản..."
                      className="w-full px-3 py-2 bg-white border border-ops-border rounded-lg text-xs"
                    />
                  </div>
                  <div className="flex justify-end gap-2">
                    <button
                      type="button"
                      onClick={() => setDetailShift(null)}
                      className="px-4 py-2 border border-ops-border bg-white rounded-lg text-xs font-semibold cursor-pointer"
                    >
                      Đóng
                    </button>
                    <button
                      type="button"
                      disabled={submitting}
                      onClick={() =>
                        void handleApprovePendingShift(detailShift.id, approvalNoteInput)
                      }
                      className="inline-flex items-center gap-1.5 px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
                    >
                      <CheckCircle2 className="h-4 w-4" />
                      {submitting ? 'Đang duyệt...' : 'Ký Duyệt Đóng Ca'}
                    </button>
                  </div>
                </div>
              )}
            </div>
          </div>
        </div>
      )}

      <AdminToast message={toastMsg} />
    </div>
  );
}
