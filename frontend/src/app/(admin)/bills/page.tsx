'use client';

import * as React from 'react';
import {
  Search,
  Eye,
  Ban,
  Lock,
  X,
  RefreshCw,
  Receipt,
  Printer,
  ChevronLeft,
  ChevronRight,
} from 'lucide-react';
import { formatVND, generateIdempotencyKey } from '@/lib/utils';
import { createStaffStompClient } from '@/lib/stomp';
import { useAuthStore } from '@/stores/useAuthStore';
import { AdminToast, useAdminToast, KpiCard } from '@/components/admin';
import { AdminBillDto, AdminBillsSummaryDto, BillItemSnapshotDto, adminOpsService } from '@/services/adminOpsService';

function formatDateTimeVn(iso?: string | null): string {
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

export default function AdminBillsPage() {
  const [summary, setSummary] = React.useState<AdminBillsSummaryDto | null>(null);
  const [loading, setLoading] = React.useState(true);
  const [errorMsg, setErrorMsg] = React.useState<string | null>(null);
  const [searchQuery, setSearchQuery] = React.useState('');
  const [statusFilter, setStatusFilter] = React.useState<string>('ALL');
  const [methodFilter, setMethodFilter] = React.useState<string>('ALL');
  const [page, setPage] = React.useState(0);
  const [pageSize, setPageSize] = React.useState(20);
  const { toastMsg, showToast } = useAdminToast(3500);

  // Modals
  const [selectedBill, setSelectedBill] = React.useState<AdminBillDto | null>(null);
  const [voidTarget, setVoidTarget] = React.useState<AdminBillDto | null>(null);
  const [voidReason, setVoidReason] = React.useState('Khách hủy món / Hoàn tiền theo xác nhận quản lý');
  const [voidPin, setVoidPin] = React.useState('');
  const [recordAsWastage, setRecordAsWastage] = React.useState(false);
  const [voidKey, setVoidKey] = React.useState('');
  const [voidItemTarget, setVoidItemTarget] = React.useState<BillItemSnapshotDto | null>(null);
  const [voidItemQty, setVoidItemQty] = React.useState('1');
  const [voidItemReason, setVoidItemReason] = React.useState('Khách đổi ý / Hủy món trước khi ra bàn');
  const [voidItemPin, setVoidItemPin] = React.useState('');
  const [voidItemWasted, setVoidItemWasted] = React.useState(false);
  const [voidItemKey, setVoidItemKey] = React.useState('');
  const [submitting, setSubmitting] = React.useState(false);

  const loadBills = React.useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const data = await adminOpsService.getBills({
        status: statusFilter,
        method: methodFilter,
        search: searchQuery,
        page,
        size: pageSize,
      });
      setSummary(data);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Không thể tải danh sách hóa đơn.');
    } finally {
      setLoading(false);
    }
  }, [statusFilter, methodFilter, searchQuery, page, pageSize]);

  React.useEffect(() => {
    const timer = setTimeout(() => void loadBills(), 150);
    return () => clearTimeout(timer);
  }, [loadBills]);

  // STOMP realtime + Reconnect REST sync
  React.useEffect(() => {
    const token = useAuthStore.getState().getAccessToken();
    if (!token) return;
    let cancelled = false;
    const client = createStaffStompClient(token);
    client.onConnect = () => {
      if (!cancelled) void loadBills();
      client.subscribe('/topic/admin/bills', () => {
        if (!cancelled) void loadBills();
      });
    };
    client.activate();
    return () => {
      cancelled = true;
      void client.deactivate();
    };
  }, [loadBills]);

  const handleConfirmVoid = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!voidTarget) return;
    if (!voidPin.trim() || voidPin.trim().length < 4) {
      showToast('Vui lòng nhập mã PIN Quản lý hợp lệ (4–6 số).');
      return;
    }
    setSubmitting(true);
    try {
      const updated = await adminOpsService.voidOrRefundBill(
        voidTarget.id,
        {
          reason: voidReason.trim(),
          managerPin: voidPin.trim(),
          refundAmount: voidTarget.status === 'PAID' ? voidTarget.finalAmount : 0,
          recordAsWastage,
        },
        voidKey || generateIdempotencyKey()
      );
      setVoidTarget(null);
      setVoidPin('');
      setSelectedBill((prev) => (prev?.id === updated.id ? updated : prev));
      showToast(`Đã duyệt ${updated.status === 'REFUNDED' ? 'hoàn tiền' : 'hủy'} hóa đơn ${updated.billCode}`);
      void loadBills();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Xác thực PIN hoặc thao tác hủy/hoàn thất bại.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleConfirmVoidItem = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!voidItemTarget) return;
    const qty = Number.parseInt(voidItemQty, 10);
    if (Number.isNaN(qty) || qty <= 0 || qty > voidItemTarget.quantity) {
      showToast(`Số lượng hủy phải từ 1 đến ${voidItemTarget.quantity}.`);
      return;
    }
    if (!voidItemPin.trim() || voidItemPin.trim().length < 4) {
      showToast('Vui lòng nhập mã PIN Quản lý hợp lệ (4–6 số).');
      return;
    }
    setSubmitting(true);
    try {
      await adminOpsService.approveItemVoid(
        voidItemTarget.orderItemId,
        {
          quantityVoided: qty,
          reason: voidItemReason.trim(),
          managerPin: voidItemPin.trim(),
          wasted: voidItemWasted,
        },
        voidItemKey || generateIdempotencyKey()
      );
      setVoidItemTarget(null);
      setVoidItemPin('');
      showToast(`Đã duyệt hủy ${qty}× ${voidItemTarget.dishName}`);
      await loadBills();
      setSelectedBill(null);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể duyệt hủy món.');
    } finally {
      setSubmitting(false);
    }
  };

  const bills = summary?.bills ?? [];
  const totalElements = summary?.totalElements ?? bills.length;
  const totalPages = summary?.totalPages ?? (bills.length > 0 ? 1 : 0);
  const currentPage = summary?.page ?? page;
  const currentSize = summary?.size ?? pageSize;
  const rangeStart = totalElements === 0 ? 0 : currentPage * currentSize + 1;
  const rangeEnd = Math.min((currentPage + 1) * currentSize, totalElements);

  return (
    <div className="p-4 sm:p-6 lg:p-8 max-w-7xl mx-auto space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Quản Lý Hóa Đơn & Duyệt Hủy / Hoàn Tiền</h1>
          <p className="text-sm text-ops-muted mt-0.5">
            Theo dõi toàn bộ hóa đơn thực tế, xác thực mã PIN Quản lý khi hủy/hoàn tiền và lưu vết kiểm toán (UC_MGR_04)
          </p>
        </div>
        <button
          type="button"
          onClick={() => void loadBills()}
          className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-white border border-ops-border rounded-lg text-xs font-semibold text-ops-ink hover:bg-ops-bg cursor-pointer self-start"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} />
          Làm mới
        </button>
      </div>

      {/* KPI Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard
          title="Doanh Thu Hóa Đơn Đã Thu"
          value={formatVND(summary?.totalRevenue ?? 0)}
          badge={{ text: `${summary?.paidCount ?? 0} PAID`, variant: 'success' }}
        />
        <KpiCard
          title="Giá Trị Hóa Đơn Trung Bình"
          value={formatVND(summary?.avgBillValue ?? 0)}
          subtext="Tính trên các hóa đơn đã thanh toán"
        />
        <KpiCard
          title="Hóa Đơn Chưa Thanh Toán"
          value={String(summary?.unpaidCount ?? 0)}
          badge={{ text: 'UNPAID', variant: 'warning' }}
        />
        <KpiCard
          title="Tổng Giá Trị Hủy / Hoàn Tiền"
          value={formatVND(summary?.totalRefundedOrVoided ?? 0)}
          badge={{ text: `${summary?.voidOrRefundCount ?? 0} hóa đơn`, variant: 'danger' }}
        />
      </div>

      {errorMsg && (
        <div className="p-4 rounded-xl bg-rose-50 border border-rose-200 text-rose-800 text-sm">{errorMsg}</div>
      )}

      {/* Filters & Table */}
      <div className="bg-white border border-ops-border rounded-xl p-5 space-y-4">
        <div className="flex flex-col md:flex-row gap-3 justify-between">
          <div className="relative flex-1 max-w-md">
            <Search className="h-4 w-4 text-ops-muted absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => {
                setSearchQuery(e.target.value);
                setPage(0);
              }}
              placeholder="Tìm mã hóa đơn, mã đơn, bàn, thu ngân..."
              className="w-full pl-9 pr-3 py-2 text-xs bg-ops-bg border border-ops-border rounded-lg focus:outline-none focus:border-ops-brand"
            />
          </div>
          <div className="flex flex-wrap gap-2">
            <select
              value={statusFilter}
              onChange={(e) => {
                setStatusFilter(e.target.value);
                setPage(0);
              }}
              className="px-3 py-2 text-xs bg-ops-bg border border-ops-border rounded-lg"
            >
              <option value="ALL">Tất cả trạng thái</option>
              <option value="PAID">Đã thanh toán (PAID)</option>
              <option value="UNPAID">Chờ thanh toán (UNPAID)</option>
              <option value="REFUNDED">Đã hoàn tiền (REFUNDED)</option>
              <option value="CANCELLED">Đã hủy (CANCELLED)</option>
            </select>
            <select
              value={methodFilter}
              onChange={(e) => {
                setMethodFilter(e.target.value);
                setPage(0);
              }}
              className="px-3 py-2 text-xs bg-ops-bg border border-ops-border rounded-lg"
            >
              <option value="ALL">Tất cả PTTT</option>
              <option value="VIETQR">VietQR</option>
              <option value="CASH">Tiền mặt</option>
              <option value="POS_CARD">Thẻ POS</option>
            </select>
          </div>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs min-w-[820px]">
            <thead>
              <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
                <th className="py-2.5 px-3">Mã Hóa Đơn</th>
                <th className="py-2.5 px-3">Bàn / Thời gian</th>
                <th className="py-2.5 px-3">Thu ngân</th>
                <th className="py-2.5 px-3">PTTT</th>
                <th className="py-2.5 px-3 text-right">Tổng tiền</th>
                <th className="py-2.5 px-3">Trạng thái</th>
                <th className="py-2.5 px-3 text-right">Thao tác</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-ops-border">
              {loading && bills.length === 0 ? (
                <tr>
                  <td colSpan={7} className="py-10 text-center text-ops-muted">
                    Đang tải danh sách hóa đơn...
                  </td>
                </tr>
              ) : bills.length === 0 ? (
                <tr>
                  <td colSpan={7} className="py-10 text-center text-ops-muted">
                    Không có hóa đơn nào phù hợp bộ lọc.
                  </td>
                </tr>
              ) : (
                bills.map((b) => (
                  <tr key={b.id} className="hover:bg-ops-bg/60">
                    <td className="py-3 px-3">
                      <div className="font-mono font-bold text-ops-ink">{b.billCode}</div>
                      <div className="text-[11px] text-ops-muted">Đơn: {b.orderCode}</div>
                    </td>
                    <td className="py-3 px-3">
                      <div className="font-semibold text-ops-ink">{b.tableNumber}</div>
                      <div className="text-[11px] text-ops-muted font-mono">{formatDateTimeVn(b.createdAt)}</div>
                    </td>
                    <td className="py-3 px-3 text-ops-ink">{b.cashierName}</td>
                    <td className="py-3 px-3 font-mono text-ops-muted">{b.paymentMethod}</td>
                    <td className="py-3 px-3 text-right font-mono font-bold text-ops-ink">
                      {formatVND(b.finalAmount)}
                      {b.discountAmount > 0 && (
                        <span className="block text-[10px] text-amber-700">
                          Giảm {formatVND(b.discountAmount)}
                        </span>
                      )}
                    </td>
                    <td className="py-3 px-3">
                      <span
                        className={`px-2 py-0.5 rounded-full text-[11px] font-semibold border ${
                          b.status === 'PAID'
                            ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                            : b.status === 'UNPAID'
                            ? 'bg-amber-50 text-amber-800 border-amber-300'
                            : 'bg-rose-50 text-rose-800 border-rose-200'
                        }`}
                      >
                        {b.status}
                      </span>
                    </td>
                    <td className="py-3 px-3 text-right space-x-1.5">
                      <button
                        type="button"
                        onClick={() => setSelectedBill(b)}
                        className="inline-flex items-center gap-1 px-2.5 py-1 bg-white border border-ops-border hover:bg-ops-bg rounded text-[11px] font-semibold cursor-pointer"
                      >
                        <Eye className="h-3.5 w-3.5" />
                        Chi tiết
                      </button>
                      {(b.status === 'PAID' || b.status === 'UNPAID') && (
                        <button
                          type="button"
                          onClick={() => {
                            setVoidTarget(b);
                            setVoidPin('');
                            setVoidKey(generateIdempotencyKey());
                          }}
                          className="inline-flex items-center gap-1 px-2.5 py-1 bg-rose-50 border border-rose-200 hover:bg-rose-100 text-rose-700 rounded text-[11px] font-bold cursor-pointer"
                        >
                          <Ban className="h-3.5 w-3.5" />
                          {b.status === 'PAID' ? 'Hoàn tiền' : 'Hủy'}
                        </button>
                      )}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>

        {/* Pagination */}
        <div className="flex flex-col sm:flex-row items-center justify-between gap-3 pt-3 border-t border-ops-border text-xs text-ops-muted">
          <div className="flex items-center gap-3">
            <span>
              {totalElements === 0
                ? 'Không có hóa đơn'
                : `Hiển thị ${rangeStart}–${rangeEnd} / ${totalElements} hóa đơn`}
            </span>
            <select
              aria-label="Số hóa đơn mỗi trang"
              value={pageSize}
              onChange={(e) => {
                setPageSize(Number(e.target.value));
                setPage(0);
              }}
              className="px-2 py-1 text-xs bg-ops-bg border border-ops-border rounded-lg text-ops-ink"
            >
              <option value={10}>10 / trang</option>
              <option value={20}>20 / trang</option>
              <option value={50}>50 / trang</option>
            </select>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={loading || page <= 0}
              onClick={() => setPage((p) => Math.max(0, p - 1))}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 bg-white border border-ops-border rounded-lg font-semibold text-ops-ink hover:bg-ops-bg disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer"
            >
              <ChevronLeft className="h-3.5 w-3.5" />
              Trước
            </button>
            <span className="font-mono font-semibold text-ops-ink px-2">
              Trang {totalPages === 0 ? 0 : page + 1} / {totalPages}
            </span>
            <button
              type="button"
              disabled={loading || totalPages === 0 || page + 1 >= totalPages}
              onClick={() => setPage((p) => p + 1)}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 bg-white border border-ops-border rounded-lg font-semibold text-ops-ink hover:bg-ops-bg disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer"
            >
              Sau
              <ChevronRight className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>
      </div>

      {/* Modal Chi tiết Hóa Đơn */}
      {selectedBill && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-lg p-6 space-y-4 max-h-[90vh] overflow-y-auto">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <div className="flex items-center gap-2">
                <Receipt className="h-5 w-5 text-ops-brand" />
                <div>
                  <h3 className="font-bold text-ops-ink">{selectedBill.billCode}</h3>
                  <span className="text-xs text-ops-muted">
                    {selectedBill.tableNumber} · {formatDateTimeVn(selectedBill.createdAt)}
                  </span>
                </div>
              </div>
              <button type="button" onClick={() => setSelectedBill(null)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>

            <div className="space-y-2 text-xs">
              {selectedBill.items.map((item) => (
                <div key={item.orderItemId} className="flex items-center justify-between gap-2 py-1.5 border-b border-ops-border/60">
                  <div>
                    <span className="font-semibold text-ops-ink">{item.dishName}</span>
                    <span className="text-ops-muted ml-1">({item.portionName}) × {item.quantity}</span>
                    <span className="ml-1.5 text-[10px] font-mono uppercase text-ops-muted">[{item.status}]</span>
                  </div>
                  <div className="flex items-center gap-2">
                    <span className="font-mono font-semibold">{formatVND(item.lineTotal)}</span>
                    {selectedBill.status === 'UNPAID' &&
                      (item.status === 'WAITING' || item.status === 'READY') && (
                        <button
                          type="button"
                          onClick={() => {
                            setVoidItemTarget(item);
                            setVoidItemQty('1');
                            setVoidItemPin('');
                            setVoidItemWasted(item.status === 'READY');
                            setVoidItemKey(generateIdempotencyKey());
                          }}
                          className="px-2 py-0.5 bg-rose-50 border border-rose-200 hover:bg-rose-100 text-rose-700 rounded text-[11px] font-bold cursor-pointer"
                        >
                          Hủy món
                        </button>
                      )}
                  </div>
                </div>
              ))}
            </div>

            <div className="bg-ops-bg p-3 rounded-lg space-y-1 text-xs">
              <div className="flex justify-between">
                <span className="text-ops-muted">Tạm tính</span>
                <span className="font-mono">{formatVND(selectedBill.subtotal)}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-ops-muted">Giảm giá {selectedBill.discountReason ? `(${selectedBill.discountReason})` : ''}</span>
                <span className="font-mono text-amber-700">-{formatVND(selectedBill.discountAmount)}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-ops-muted">Thuế VAT & Phí dịch vụ</span>
                <span className="font-mono">{formatVND(selectedBill.taxAmount + selectedBill.serviceCharge)}</span>
              </div>
              <div className="flex justify-between font-bold text-sm pt-1 border-t border-ops-border">
                <span>Tổng thanh toán</span>
                <span className="font-mono text-ops-brand">{formatVND(selectedBill.finalAmount)}</span>
              </div>
            </div>

            {selectedBill.voidReason && (
              <div className="p-3 rounded-lg bg-rose-50 border border-rose-200 text-xs text-rose-900">
                <strong>Lý do hủy/hoàn:</strong> {selectedBill.voidReason}
                {selectedBill.voidedByName && (
                  <span className="block text-[11px] mt-0.5">
                    Duyệt bởi: {selectedBill.voidedByName} ({formatDateTimeVn(selectedBill.voidedAt)})
                  </span>
                )}
              </div>
            )}

            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => window.print()}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
              >
                <Printer className="h-3.5 w-3.5" />
                In hóa đơn
              </button>
              <button
                type="button"
                onClick={() => setSelectedBill(null)}
                className="px-4 py-2 bg-ops-ink text-white rounded-lg text-xs font-bold cursor-pointer"
              >
                Đóng
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Modal Phê Duyệt Hủy / Hoàn Tiền bằng Manager PIN thật */}
      {voidTarget && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <div className="flex items-center gap-2">
                <Lock className="h-5 w-5 text-rose-700" />
                <h3 className="font-bold text-ops-ink">
                  {voidTarget.status === 'PAID' ? 'Hoàn Tiền Hóa Đơn' : 'Hủy Hóa Đơn'} {voidTarget.billCode}
                </h3>
              </div>
              <button type="button" onClick={() => setVoidTarget(null)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleConfirmVoid} className="space-y-3">
              <div className="p-3 bg-rose-50 border border-rose-200 rounded-lg text-xs text-rose-900">
                Giá trị hóa đơn: <strong className="font-mono">{formatVND(voidTarget.finalAmount)}</strong>. Thao tác này sẽ ghi vết vào <code>admin_audit_logs</code>.
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Lý do hủy / hoàn tiền</label>
                <textarea
                  rows={2}
                  value={voidReason}
                  onChange={(e) => setVoidReason(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  required
                />
              </div>
              <label className="flex items-center gap-2 text-xs text-ops-ink cursor-pointer">
                <input
                  type="checkbox"
                  checked={recordAsWastage}
                  onChange={(e) => setRecordAsWastage(e.target.checked)}
                />
                Hạch toán vào kho hao hụt bếp (món đã chế biến)
              </label>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Mã PIN Quản lý / Chủ quán</label>
                <input
                  type="password"
                  maxLength={6}
                  value={voidPin}
                  onChange={(e) => setVoidPin(e.target.value.replace(/\D/g, ''))}
                  placeholder="Nhập mã PIN thực tế"
                  className="w-full px-3 py-2.5 bg-ops-bg border border-ops-border rounded-lg font-mono text-center text-lg tracking-[0.4em]"
                  required
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setVoidTarget(null)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting}
                  className="px-4 py-2 bg-rose-700 hover:bg-rose-800 text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  {submitting ? 'Đang xác thực...' : 'Xác Nhận PIN & Duyệt'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Modal Duyệt Hủy Từng Món bằng Manager PIN */}
      {voidItemTarget && (
        <div className="fixed inset-0 z-[60] bg-stone-900/60 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <div className="flex items-center gap-2">
                <Lock className="h-5 w-5 text-rose-700" />
                <h3 className="font-bold text-ops-ink">Duyệt Hủy Món — {voidItemTarget.dishName}</h3>
              </div>
              <button type="button" onClick={() => setVoidItemTarget(null)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleConfirmVoidItem} className="space-y-3">
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">
                  Số lượng hủy (tối đa {voidItemTarget.quantity})
                </label>
                <input
                  type="number"
                  min={1}
                  max={voidItemTarget.quantity}
                  value={voidItemQty}
                  onChange={(e) => setVoidItemQty(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm"
                  required
                />
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Lý do hủy món</label>
                <textarea
                  rows={2}
                  value={voidItemReason}
                  onChange={(e) => setVoidItemReason(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  required
                />
              </div>
              <label className="flex items-center gap-2 text-xs text-ops-ink cursor-pointer">
                <input
                  type="checkbox"
                  checked={voidItemWasted}
                  onChange={(e) => setVoidItemWasted(e.target.checked)}
                />
                Ghi nhận hao hụt bếp (món đã chế biến)
              </label>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Mã PIN Quản lý / Chủ quán</label>
                <input
                  type="password"
                  maxLength={6}
                  value={voidItemPin}
                  onChange={(e) => setVoidItemPin(e.target.value.replace(/\D/g, ''))}
                  placeholder="Nhập mã PIN thực tế"
                  className="w-full px-3 py-2.5 bg-ops-bg border border-ops-border rounded-lg font-mono text-center text-lg tracking-[0.4em]"
                  required
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setVoidItemTarget(null)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting}
                  className="px-4 py-2 bg-rose-700 hover:bg-rose-800 text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  {submitting ? 'Đang duyệt...' : 'Xác Nhận Hủy Món'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      <AdminToast message={toastMsg} />
    </div>
  );
}
