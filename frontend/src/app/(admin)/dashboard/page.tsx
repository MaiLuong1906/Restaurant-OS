'use client';

import * as React from 'react';
import Link from 'next/link';
import {
  ArrowRight,
  ShieldAlert,
  Search,
  Flame,
  Clock,
  Zap,
  CheckCircle2,
} from 'lucide-react';
import { formatVND } from '@/lib/utils';
import { createStaffStompClient } from '@/lib/stomp';
import { useAuthStore } from '@/stores/useAuthStore';
import { AdminToast, useAdminToast, KpiCard, AdminPagination, useClientPagination } from '@/components/admin';
import {
  adminOpsService,
  DashboardSummaryDto,
  KdsSlaMonitorDto,
} from '@/services/adminOpsService';

function formatItemStatusVi(status?: string | null): string {
  switch ((status ?? '').toUpperCase()) {
    case 'WAITING':
      return 'Chờ chế biến';
    case 'COOKING':
    case 'PREPARING':
      return 'Đang chế biến';
    case 'READY':
      return 'Sẵn sàng';
    case 'SERVED':
      return 'Đã phục vụ';
    default:
      return status || '—';
  }
}

function formatApprovalTitleVi(title: string): string {
  return title
    .replace(/\(ANNUAL\)/gi, '(Nghỉ phép năm)')
    .replace(/\(SICK\)/gi, '(Nghỉ ốm)')
    .replace(/\(UNPAID\)/gi, '(Nghỉ không lương)')
    .replace(/\(PERSONAL\)/gi, '(Nghỉ việc riêng)');
}

function formatTimeVn(iso?: string | null): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '—';
  return new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).format(d);
}

export default function AdminDashboardPage() {
  const [period, setPeriod] = React.useState<'live' | 'week' | 'month'>('live');
  const [summary, setSummary] = React.useState<DashboardSummaryDto | null>(null);
  const [sla, setSla] = React.useState<KdsSlaMonitorDto | null>(null);
  const [errorMsg, setErrorMsg] = React.useState<string | null>(null);
  const [searchQuery, setSearchQuery] = React.useState('');
  const [prioritizingId, setPrioritizingId] = React.useState<string | null>(null);
  const { toastMsg, showToast } = useAdminToast(3200);

  const loadAll = React.useCallback(async () => {
    setErrorMsg(null);
    try {
      const [sumRes, slaRes] = await Promise.all([
        adminOpsService.getDashboardSummary(period),
        adminOpsService.getKdsSlaMonitor(),
      ]);
      setSummary(sumRes);
      setSla(slaRes);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Không thể tải dữ liệu Dashboard.');
    }  }, [period]);

  React.useEffect(() => {
    void loadAll();
  }, [loadAll]);

  // STOMP realtime + Reconnect REST sync cho Dashboard & KDS SLA
  React.useEffect(() => {
    const token = useAuthStore.getState().getAccessToken();
    if (!token) return;
    let cancelled = false;
    const client = createStaffStompClient(token);
    client.onConnect = () => {
      if (!cancelled) void loadAll();
      client.subscribe('/topic/kds/main', () => {
        if (!cancelled) void loadAll();
      });
      client.subscribe('/topic/pos/tables', () => {
        if (!cancelled) void loadAll();
      });
      client.subscribe('/topic/admin/bills', () => {
        if (!cancelled) void loadAll();
      });
    };
    client.activate();
    return () => {
      cancelled = true;
      void client.deactivate();
    };
  }, [loadAll]);

  const handlePrioritize = async (orderItemId: string, dishName: string) => {
    setPrioritizingId(orderItemId);
    try {
      await adminOpsService.prioritizeKdsItem(orderItemId);
      showToast(`Đã gửi tín hiệu ƯU TIÊN NẤU GẤP món "${dishName}" tới bếp KDS!`);
      void loadAll();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể ưu tiên món.');
    } finally {
      setPrioritizingId(null);
    }
  };

  const filteredOrders = React.useMemo(() => {
    const list = summary?.recentOrders ?? [];
    const q = searchQuery.trim().toLowerCase();
    if (!q) return list;
    return list.filter(
      (ord) =>
        ord.code.toLowerCase().includes(q) ||
        ord.tableNumber.toLowerCase().includes(q) ||
        ord.itemsSummary.toLowerCase().includes(q)
    );
  }, [summary, searchQuery]);

  const ordersPagination = useClientPagination(filteredOrders, 10);

  return (
    <div className="p-4 sm:p-6 lg:p-8 max-w-7xl mx-auto space-y-6">
      {/* Header & Period Switcher */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Tổng Quan Điều Hành & Giám Sát SLA Bếp</h1>
        </div>

        <div className="flex items-center gap-2">
          <div className="inline-flex bg-white border border-ops-border rounded-lg p-1 text-xs font-semibold">
            {(
              [
                { id: 'live', label: 'Hôm nay' },
                { id: 'week', label: '7 ngày' },
                { id: 'month', label: 'Tháng này' },
              ] as const
            ).map((p) => (
              <button
                key={p.id}
                type="button"
                onClick={() => setPeriod(p.id)}
                className={`px-3 py-1.5 rounded-md transition-colors cursor-pointer ${
                  period === p.id ? 'bg-ops-brand text-white' : 'text-ops-muted hover:text-ops-ink'
                }`}
              >
                {p.label}
              </button>
            ))}
          </div>
        </div>
      </div>

      {errorMsg && (
        <div className="p-4 rounded-xl bg-rose-50 border border-rose-200 text-rose-800 text-sm">{errorMsg}</div>
      )}

      {/* KPI Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard
          title="Doanh Thu Thực Tế"
          value={formatVND(summary?.revenue ?? 0)}
          badge={{ text: `${summary?.orderCount ?? 0} đơn`, variant: 'success' }}
        />
        <KpiCard
          title="Công Suất Bàn Phục Vụ"
          value={`${summary?.occupiedTables ?? 0} / ${summary?.totalTables ?? 0}`}
        />
        <KpiCard
          title="Thất Thoát Hủy / Hoàn Tiền"
          value={formatVND(summary?.voidLossAmount ?? 0)}
          badge={{
            text: `${summary?.voidRatePercent ?? 0}%`,
            variant: (summary?.voidRatePercent ?? 0) > 3 ? 'danger' : 'warning',
          }}
        />
        <KpiCard
          title="Chờ Quản Lý Xử Lý"
          value={String(summary?.pendingApprovalsCount ?? 0)}
          badge={{
            text: (summary?.pendingApprovalsCount ?? 0) > 0 ? 'Cần duyệt' : 'Ổn định',
            variant: (summary?.pendingApprovalsCount ?? 0) > 0 ? 'danger' : 'success',
          }}
        />
      </div>

      {/* Main 2-column grid: Giám sát bếp + Trung tâm phê duyệt */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
        {/* Giám sát tiến độ bếp */}
        <div className="lg:col-span-7 bg-white border border-ops-border rounded-xl p-5 space-y-4">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
            <div>
              <h2 className="text-base font-bold text-ops-ink flex items-center gap-2">
                <Flame className="h-4 w-4 text-ops-brand" />
                Giám Sát Tiến Độ Bếp
              </h2>
            </div>
            <div className="flex items-center gap-1.5 text-[11px] font-mono font-bold">
              <span className="px-2 py-0.5 rounded bg-emerald-50 text-emerald-800 border border-emerald-200">
                Xanh: {sla?.greenCount ?? 0}
              </span>
              <span className="px-2 py-0.5 rounded bg-amber-50 text-amber-800 border border-amber-300">
                Vàng: {sla?.yellowCount ?? 0}
              </span>
              <span className="px-2 py-0.5 rounded bg-rose-50 text-rose-800 border border-rose-300">
                Đỏ: {sla?.redCount ?? 0}
              </span>
            </div>
          </div>

          <div className="space-y-2 max-h-[340px] overflow-y-auto pr-1">
            {(sla?.items ?? []).length === 0 ? (
              <div className="py-10 text-center text-xs text-ops-muted flex flex-col items-center gap-2">
                <CheckCircle2 className="h-7 w-7 text-emerald-600" />
                Bếp hiện không có món tồn đọng — SLA đạt chuẩn 100%.
              </div>
            ) : (
              sla!.items.map((item) => (
                <div
                  key={item.orderItemId}
                  className={`p-3 rounded-lg border flex items-center justify-between gap-3 ${
                    item.slaLevel === 'RED'
                      ? 'bg-rose-50/70 border-rose-300'
                      : item.slaLevel === 'YELLOW'
                      ? 'bg-amber-50/70 border-amber-300'
                      : 'bg-ops-bg border-ops-border'
                  }`}
                >
                  <div className="min-w-0">
                    <div className="flex items-center gap-2 text-xs">
                      <span className="font-mono font-bold text-ops-ink">{item.tableNumber}</span>
                      <span className="font-bold text-ops-ink truncate">
                        {item.quantity}× {item.dishName}
                      </span>
                      {item.isExpedited && (
                        <span className="px-1.5 py-0.5 bg-rose-700 text-white text-[10px] font-bold rounded">
                          ƯU TIÊN
                        </span>
                      )}
                    </div>
                    <div className="text-[11px] text-ops-muted flex items-center gap-2 mt-0.5">
                      <Clock className="h-3 w-3" />
                      <span>Đã chờ {item.elapsedMinutes} phút · {formatItemStatusVi(item.status)}</span>
                      {item.allergyNote && <span className="text-rose-700 font-semibold">· Dị ứng: {item.allergyNote}</span>}
                    </div>
                  </div>
                  <button
                    type="button"
                    disabled={prioritizingId === item.orderItemId}
                    onClick={() => void handlePrioritize(item.orderItemId, item.dishName)}
                    className="shrink-0 inline-flex items-center gap-1 px-3 py-1.5 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-[11px] font-bold cursor-pointer"
                  >
                    <Zap className="h-3.5 w-3.5" />
                    Ưu tiên
                  </button>
                </div>
              ))
            )}
          </div>
        </div>

        {/* Pending Approvals */}
        <div className="lg:col-span-5 bg-white border border-ops-border rounded-xl p-5 space-y-4">
          <div className="flex items-center justify-between">
            <h2 className="text-base font-bold text-ops-ink flex items-center gap-2">
              <ShieldAlert className="h-4 w-4 text-amber-600" />
              Trung Tâm Phê Duyệt & Cảnh Báo
            </h2>
            <span className="text-xs font-mono text-ops-muted">
              {summary?.pendingApprovalsCount ?? 0} mục
            </span>
          </div>

          <div className="space-y-2.5 max-h-[340px] overflow-y-auto pr-1">
            {(summary?.pendingApprovals ?? []).length === 0 ? (
              <div className="py-10 text-center text-xs text-ops-muted">
                Không có yêu cầu chờ duyệt hay cảnh báo khẩn nào.
              </div>
            ) : (
              summary!.pendingApprovals.map((item) => (
                <Link
                  key={`${item.type}-${item.id}`}
                  href={item.linkHref}
                  className="block p-3 rounded-lg border border-ops-border hover:border-ops-brand bg-ops-bg/60 transition-colors"
                >
                  <div className="flex items-start justify-between gap-2">
                    <div className="min-w-0">
                      <div className="text-xs font-bold text-ops-ink truncate">{formatApprovalTitleVi(item.title)}</div>
                      <div className="text-[11px] text-ops-muted mt-0.5 line-clamp-2">{item.subtitle}</div>
                    </div>
                    <ArrowRight className="h-4 w-4 text-ops-brand shrink-0 mt-0.5" />
                  </div>
                </Link>
              ))
            )}
          </div>
        </div>
      </div>

      {/* Recent Orders */}
      <div className="bg-white border border-ops-border rounded-xl p-5 space-y-4">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <h2 className="text-base font-bold text-ops-ink">Đơn Hàng Gần Nhất</h2>
          <div className="relative w-full sm:w-72">
            <Search className="h-4 w-4 text-ops-muted absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Tìm mã đơn, bàn, món ăn..."
              className="w-full pl-9 pr-3 py-2 text-xs bg-ops-bg border border-ops-border rounded-lg"
            />
          </div>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs min-w-[720px]">
            <thead>
              <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
                <th className="py-2.5 px-3">Mã Đơn</th>
                <th className="py-2.5 px-3">Bàn</th>
                <th className="py-2.5 px-3">Chi tiết món</th>
                <th className="py-2.5 px-3">PTTT</th>
                <th className="py-2.5 px-3 text-right">Tổng tiền</th>
                <th className="py-2.5 px-3">Trạng thái</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-ops-border">
              {ordersPagination.pageItems.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-8 text-center text-ops-muted">
                    Chưa có đơn hàng nào.
                  </td>
                </tr>
              ) : (
                ordersPagination.pageItems.map((ord) => (
                  <tr key={ord.id} className="hover:bg-ops-bg/50">
                    <td className="py-3 px-3">
                      <div className="font-mono font-bold text-ops-ink">{ord.code}</div>
                      <div className="text-[10px] text-ops-muted font-mono">{formatTimeVn(ord.createdAt)}</div>
                    </td>
                    <td className="py-3 px-3 font-semibold text-ops-ink">{ord.tableNumber}</td>
                    <td className="py-3 px-3 text-ops-ink max-w-xs truncate">{ord.itemsSummary}</td>
                    <td className="py-3 px-3 font-mono text-ops-muted">{ord.paymentMethod}</td>
                    <td className="py-3 px-3 text-right font-mono font-bold text-ops-ink">
                      {formatVND(ord.totalAmount)}
                    </td>
                    <td className="py-3 px-3">
                      <span className="px-2 py-0.5 rounded-full text-[11px] font-semibold bg-stone-100 text-stone-800 border border-stone-200">
                        {ord.status}
                      </span>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
        <AdminPagination
          page={ordersPagination.page}
          totalPages={ordersPagination.totalPages}
          totalItems={ordersPagination.totalItems}
          pageSize={ordersPagination.pageSize}
          onPageChange={ordersPagination.setPage}
          onPageSizeChange={ordersPagination.setPageSize}
          itemLabel="đơn hàng"
        />
      </div>

      <AdminToast message={toastMsg} />
    </div>
  );
}
