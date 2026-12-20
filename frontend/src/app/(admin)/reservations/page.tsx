'use client';

import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  CalendarCheck,
  Check,
  Copy,
  Search,
} from 'lucide-react';
import { fetchApi } from '@/lib/api-client';
import { AdminPagination, useClientPagination } from '@/components/admin';

interface ReservationItem {
  id: string;
  tableId?: string | null;
  tableNumber?: string | null;
  tableCapacity?: number | null;
  zoneName?: string | null;
  customerName: string;
  customerPhone: string;
  guestCount: number;
  reservationTime: string;
  status: string;
  notes?: string | null;
  source?: string | null;
  createdBy?: string | null;
  createdAt?: string | null;
  customerEmail?: string | null;
  shortCode?: string | null;
}

interface TableOption {
  id: string;
  tableNumber: string;
  capacity: number;
  zoneName?: string | null;
}

const STATUS_MAP: Record<string, { label: string; cls: string }> = {
  PENDING: { label: 'Chờ xác nhận', cls: 'bg-[#FEF3C7] text-[#92400E] border-[#FDE68A]' },
  CONFIRMED: { label: 'Đã xác nhận', cls: 'bg-[#DCFCE7] text-[#166534] border-[#BBF7D0]' },
  SEATED: { label: 'Đang phục vụ', cls: 'bg-[#DBEAFE] text-[#1E40AF] border-[#BFDBFE]' },
  CHECKED_IN: { label: 'Đang phục vụ', cls: 'bg-[#DBEAFE] text-[#1E40AF] border-[#BFDBFE]' },
  CANCELLED: { label: 'Đã hủy', cls: 'bg-[#FEE2E2] text-[#D14B3A] border-[#FECACA]' },
  NO_SHOW: { label: 'Không đến', cls: 'bg-[#F3F4F6] text-[#4B5563] border-[#E5E7EB]' },
  COMPLETED: { label: 'Hoàn thành', cls: 'bg-[#EDE9FE] text-[#5B21B6] border-[#DDD6FE]' },
};

function getVnDateKey(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  return d.toLocaleDateString('en-CA', { timeZone: 'Asia/Ho_Chi_Minh' });
}

function getTodayVnKey(): string {
  return new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Ho_Chi_Minh' });
}

function formatDateTimeVn(iso?: string | null): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return d.toLocaleString('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  });
}

function getRelativeLabel(iso: string): string {
  const key = getVnDateKey(iso);
  const today = getTodayVnKey();
  if (!key) return '';
  if (key === today) return 'Hôm nay';
  const diffDays = Math.round(
    (new Date(`${key}T00:00:00Z`).getTime() - new Date(`${today}T00:00:00Z`).getTime()) / 86400000
  );
  if (diffDays === 1) return 'Ngày mai';
  if (diffDays === -1) return 'Hôm qua';
  if (diffDays > 1) return `Còn ${diffDays} ngày`;
  return `${Math.abs(diffDays)} ngày trước`;
}

function getSource(item: ReservationItem): 'AI chat' | 'Web form' | 'Nhân viên nhập' {
  if (item.source === 'AI_CHAT') return 'AI chat';
  if (item.source === 'STAFF') return 'Nhân viên nhập';
  if (item.source === 'WEB_FORM') return 'Web form';
  if (item.createdBy) return 'Nhân viên nhập';
  return 'Web form';
}

function formatTableCompact(item: ReservationItem): string {
  if (!item.tableNumber) return 'Chưa gán bàn';
  const zone = item.zoneName ? ` · ${item.zoneName.split('-')[0].trim()}` : '';
  return `${item.tableNumber}${zone}`;
}

export default function AdminReservationsPage() {
  const [items, setItems] = useState<ReservationItem[]>([]);
  const [tables, setTables] = useState<TableOption[]>([]);
  const [loading, setLoading] = useState(true);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const [quickRange, setQuickRange] = useState<'upcoming' | 'today' | 'week' | 'all'>('upcoming');
  const [dateFilter, setDateFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [search, setSearch] = useState('');
  const [assigningItem, setAssigningItem] = useState<ReservationItem | null>(null);
  const [selectedTableId, setSelectedTableId] = useState('');

  const fetchReservations = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const params = new URLSearchParams();
      if (dateFilter) params.set('date', dateFilter);
      if (statusFilter) params.set('status', statusFilter);
      if (search.trim()) params.set('search', search.trim());
      const qs = params.toString();
      const res = await fetchApi<ReservationItem[]>(`/reservations${qs ? `?${qs}` : ''}`);
      const list = Array.isArray(res) ? res : [];
      list.sort((a, b) => new Date(b.reservationTime).getTime() - new Date(a.reservationTime).getTime());
      setItems(list);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Không thể tải danh sách đặt bàn');
    } finally {
      setLoading(false);
    }
  }, [dateFilter, statusFilter, search]);

  useEffect(() => {
    void fetchReservations();
  }, [fetchReservations]);

  useEffect(() => {
    fetchApi<TableOption[]>('/tables')
      .then((res) => setTables(Array.isArray(res) ? res : []))
      .catch(() => {});
  }, []);

  const todayKey = getTodayVnKey();

  const filteredItems = useMemo(() => {
    if (dateFilter) return items;
    if (quickRange === 'today') {
      return items.filter((i) => getVnDateKey(i.reservationTime) === todayKey);
    }
    if (quickRange === 'week') {
      const end = new Date(`${todayKey}T00:00:00Z`);
      end.setUTCDate(end.getUTCDate() + 7);
      const endKey = end.toISOString().slice(0, 10);
      return items.filter((i) => {
        const k = getVnDateKey(i.reservationTime);
        return k >= todayKey && k <= endKey;
      });
    }
    if (quickRange === 'upcoming') {
      return items.filter((i) => getVnDateKey(i.reservationTime) >= todayKey);
    }
    return items;
  }, [items, dateFilter, quickRange, todayKey]);

  const reservationsPagination = useClientPagination(filteredItems, 10);

  const grouped = useMemo(() => {
    const today: ReservationItem[] = [];
    const upcoming: ReservationItem[] = [];
    const past: ReservationItem[] = [];
    for (const item of reservationsPagination.pageItems) {
      const k = getVnDateKey(item.reservationTime);
      if (k === todayKey) today.push(item);
      else if (k > todayKey) upcoming.push(item);
      else past.push(item);
    }
    return [
      { key: 'today', title: 'Hôm nay', items: today },
      { key: 'upcoming', title: 'Sắp tới', items: upcoming },
      { key: 'past', title: 'Đã qua', items: past },
    ].filter((g) => g.items.length > 0);
  }, [reservationsPagination.pageItems, todayKey]);

  const { dupPhoneIds, dupNameIds } = useMemo(() => {
    const byPhone = new Map<string, string[]>();
    const byName = new Map<string, string[]>();
    for (const item of filteredItems) {
      if (item.status === 'CANCELLED' || item.status === 'NO_SHOW') continue;
      const slot = `${getVnDateKey(item.reservationTime)}|${formatDateTimeVn(item.reservationTime).slice(-5)}`;
      const phoneKey = `${item.customerPhone.trim()}|${slot}`;
      const nameKey = `${item.customerName.trim().toLowerCase()}|${slot}`;
      byPhone.set(phoneKey, [...(byPhone.get(phoneKey) ?? []), item.id]);
      byName.set(nameKey, [...(byName.get(nameKey) ?? []), item.id]);
    }
    const phoneSet = new Set<string>();
    const nameSet = new Set<string>();
    for (const ids of byPhone.values()) {
      if (ids.length > 1) ids.forEach((id) => phoneSet.add(id));
    }
    for (const ids of byName.values()) {
      if (ids.length > 1) ids.forEach((id) => nameSet.add(id));
    }
    return { dupPhoneIds: phoneSet, dupNameIds: nameSet };
  }, [filteredItems]);

  const sourceCounts = useMemo(() => {
    const counts = { 'AI chat': 0, 'Web form': 0, 'Nhân viên nhập': 0 };
    for (const item of filteredItems) {
      counts[getSource(item)]++;
    }
    return counts;
  }, [filteredItems]);

  const handleCopy = async (id: string) => {
    try {
      await navigator.clipboard.writeText(id);
      setCopiedId(id);
      setTimeout(() => setCopiedId((prev) => (prev === id ? null : prev)), 1500);
    } catch {
      // ignore clipboard errors
    }
  };

  const runAction = async (id: string, action: 'confirm' | 'check-in' | 'no-show' | 'cancel') => {
    setBusyId(id);
    setError(null);
    try {
      if (action === 'check-in') {
        await fetchApi(`/reservations/${id}/check-in`, { method: 'POST' });
      } else if (action === 'no-show') {
        await fetchApi(`/reservations/${id}/no-show`, { method: 'POST' });
      } else if (action === 'cancel') {
        await fetchApi(`/reservations/${id}/cancel`, {
          method: 'POST',
          body: JSON.stringify({ reason: 'Quản trị viên hủy đơn' }),
        });
      } else if (action === 'confirm') {
        await fetchApi(`/reservations/${id}`, {
          method: 'PUT',
          body: JSON.stringify({ status: 'CONFIRMED' }),
        });
      }
      await fetchReservations();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Thao tác thất bại');
    } finally {
      setBusyId(null);
    }
  };

  const handleAssignTable = async () => {
    if (!assigningItem || !selectedTableId) return;
    setBusyId(assigningItem.id);
    setError(null);
    try {
      await fetchApi(`/reservations/${assigningItem.id}`, {
        method: 'PUT',
        body: JSON.stringify({ tableId: selectedTableId }),
      });
      setAssigningItem(null);
      setSelectedTableId('');
      await fetchReservations();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Không thể gán bàn');
    } finally {
      setBusyId(null);
    }
  };

  const renderActions = (item: ReservationItem) => {
    const isBusy = busyId === item.id;
    const isClosed = item.status === 'CANCELLED' || item.status === 'NO_SHOW' || item.status === 'COMPLETED';
    return (
      <div className="flex flex-wrap items-center gap-1.5">
        {!item.tableNumber && !isClosed && (
          <button
            type="button"
            disabled={isBusy}
            onClick={() => {
              setAssigningItem(item);
              setSelectedTableId(item.tableId || '');
            }}
            className="rounded-lg bg-[#8C1D2C] px-2.5 py-1 text-xs font-semibold text-white hover:bg-[#6F1623] disabled:opacity-50"
          >
            Gán bàn
          </button>
        )}
        {item.tableNumber && !isClosed && (
          <button
            type="button"
            disabled={isBusy}
            onClick={() => {
              setAssigningItem(item);
              setSelectedTableId(item.tableId || '');
            }}
            className="rounded-lg border border-[#E9E4DC] bg-white px-2 py-1 text-xs font-medium text-[#2B2118] hover:bg-[#F6F4F0] disabled:opacity-50"
          >
            Đổi bàn
          </button>
        )}
        {item.status === 'PENDING' && (
          <button
            type="button"
            disabled={isBusy}
            onClick={() => void runAction(item.id, 'confirm')}
            className="rounded-lg border border-[#BBF7D0] bg-[#DCFCE7] px-2 py-1 text-xs font-medium text-[#166534] hover:opacity-90 disabled:opacity-50"
          >
            Xác nhận
          </button>
        )}
        {(item.status === 'CONFIRMED' || item.status === 'PENDING') && (
          <button
            type="button"
            disabled={isBusy}
            onClick={() => void runAction(item.id, 'check-in')}
            className="rounded-lg border border-[#BFDBFE] bg-[#DBEAFE] px-2 py-1 text-xs font-medium text-[#1E40AF] hover:opacity-90 disabled:opacity-50"
          >
            Check-in
          </button>
        )}
        {item.status === 'CONFIRMED' && (
          <button
            type="button"
            disabled={isBusy}
            onClick={() => void runAction(item.id, 'no-show')}
            className="rounded-lg border border-[#E9E4DC] bg-[#F6F4F0] px-2 py-1 text-xs font-medium text-[#7A6A58] hover:bg-[#E9E4DC]/50 disabled:opacity-50"
          >
            Không đến
          </button>
        )}
        {!isClosed && (
          <button
            type="button"
            disabled={isBusy}
            onClick={() => void runAction(item.id, 'cancel')}
            className="rounded-lg border border-[#FECACA] bg-white px-2 py-1 text-xs font-medium text-[#D14B3A] hover:bg-[#FEE2E2] disabled:opacity-50"
          >
            Hủy
          </button>
        )}
      </div>
    );
  };

  return (
    <div className="min-h-screen bg-[#F6F4F0] text-[#141210]">
      <header className="sticky top-0 z-20 border-b border-[#E9E4DC] bg-[#F6F4F0] px-6 py-4">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#8C1D2C] text-white">
              <CalendarCheck className="h-5 w-5" />
            </div>
            <div>
              <h1 className="text-xl font-bold text-[#141210]">Danh sách đặt bàn</h1>
              <p className="text-xs text-[#6F6659]">
                Tổng: {filteredItems.length} đơn · Trợ lý ảo: {sourceCounts['AI chat']} · Trực tuyến:{' '}
                {sourceCounts['Web form']} · Nhân viên nhập: {sourceCounts['Nhân viên nhập']}
              </p>
            </div>
          </div>
        </div>
      </header>

      <div className="space-y-5 p-6">
        <div className="flex flex-wrap items-center gap-3 rounded-2xl border border-[#E9E4DC] bg-white p-4">
          <div className="flex items-center gap-1.5">
            {(
              [
                ['upcoming', 'Từ hôm nay'],
                ['today', 'Hôm nay'],
                ['week', 'Tuần này'],
                ['all', 'Tất cả'],
              ] as const
            ).map(([k, label]) => (
              <button
                key={k}
                type="button"
                onClick={() => {
                  setDateFilter('');
                  setQuickRange(k);
                }}
                className={`rounded-xl px-3 py-1.5 text-xs font-semibold transition-colors ${
                  !dateFilter && quickRange === k
                    ? 'bg-[#8C1D2C] text-white'
                    : 'border border-[#E9E4DC] bg-[#F6F4F0] text-[#2B2118] hover:bg-[#E9E4DC]/50'
                }`}
              >
                {label}
              </button>
            ))}
          </div>

          <div className="relative min-w-[200px] flex-1">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-[#7A6A58]" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Tìm mã ngắn, tên khách hoặc SĐT..."
              className="w-full rounded-xl border border-[#E9E4DC] bg-[#F6F4F0] py-2 pl-9 pr-3 text-sm text-[#141210] placeholder:text-[#7A6A58] focus:border-[#8C1D2C] focus:outline-none"
            />
          </div>

          <input
            type="date"
            value={dateFilter}
            onChange={(e) => setDateFilter(e.target.value)}
            className="rounded-xl border border-[#E9E4DC] bg-[#F6F4F0] px-3 py-2 text-sm text-[#141210] focus:border-[#8C1D2C] focus:outline-none"
          />

          <select
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
            className="rounded-xl border border-[#E9E4DC] bg-[#F6F4F0] px-3 py-2 text-sm text-[#141210] focus:border-[#8C1D2C] focus:outline-none"
          >
            <option value="">Tất cả trạng thái</option>
            <option value="PENDING">Chờ xác nhận</option>
            <option value="CONFIRMED">Đã xác nhận</option>
            <option value="SEATED">Đang phục vụ</option>
            <option value="COMPLETED">Hoàn thành</option>
            <option value="CANCELLED">Đã hủy</option>
            <option value="NO_SHOW">Không đến</option>
          </select>
        </div>

        {error && (
          <div className="rounded-xl border border-[#FECACA] bg-[#FEE2E2] p-3 text-sm text-[#D14B3A]">
            {error}
          </div>
        )}

        {loading ? (
          <div className="rounded-2xl border border-[#E9E4DC] bg-white p-8 text-center text-sm text-[#7A6A58]">
            Đang tải danh sách đặt bàn...
          </div>
        ) : grouped.length === 0 ? (
          <div className="rounded-2xl border border-[#E9E4DC] bg-white p-8 text-center text-sm text-[#7A6A58]">
            Chưa có đơn đặt bàn nào phù hợp bộ lọc.
          </div>
        ) : (
          grouped.map((group) => (
            <section key={group.key} className="space-y-2.5">
              <h2 className="text-sm font-bold uppercase tracking-wide text-[#7A6A58]">
                {group.title} ({group.items.length})
              </h2>

              {/* Desktop Table */}
              <div className="hidden overflow-x-auto rounded-2xl border border-[#E9E4DC] bg-white md:block">
                <table className="w-full min-w-[980px] border-collapse text-left text-sm">
                  <thead>
                    <tr className="border-b border-[#E9E4DC] bg-[#F6F4F0]/70 text-xs uppercase text-[#7A6A58]">
                      <th className="px-3 py-2.5">Mã</th>
                      <th className="px-3 py-2.5">Khách hàng</th>
                      <th className="px-3 py-2.5">SĐT</th>
                      <th className="px-3 py-2.5">Bàn</th>
                      <th className="px-3 py-2.5">Ngày giờ</th>
                      <th className="px-3 py-2.5">Khách</th>
                      <th className="px-3 py-2.5">Nguồn</th>
                      <th className="px-3 py-2.5 whitespace-nowrap">Trạng thái</th>
                      <th className="sticky right-0 bg-[#F6F4F0] px-3 py-2.5 shadow-[-4px_0_8px_-4px_rgba(0,0,0,0.06)]">
                        Thao tác
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {group.items.map((item) => {
                      const st = STATUS_MAP[item.status] ?? {
                        label: item.status,
                        cls: 'bg-[#F3F4F6] text-[#4B5563] border-[#E5E7EB]',
                      };
                      const overCap = Boolean(item.tableCapacity && item.guestCount > item.tableCapacity);
                      const isDupPhone = dupPhoneIds.has(item.id);
                      const isDupName = dupNameIds.has(item.id);
                      return (
                        <tr key={item.id} className="border-b border-[#E9E4DC]/70 hover:bg-[#F6F4F0]/50">
                          <td className="px-3 py-2 font-mono text-xs text-[#2B2118]">
                            <div className="flex items-center gap-1">
                              <span className="font-bold tracking-wide">{item.shortCode ?? item.id.slice(-8)}</span>
                              <button
                                type="button"
                                onClick={() => void handleCopy(item.shortCode ?? item.id)}
                                title="Sao chép mã đặt bàn"
                                className="rounded p-1 text-[#7A6A58] hover:bg-[#E9E4DC]/60"
                              >
                                {copiedId === item.id ? (
                                  <Check className="h-3 w-3 text-[#166534]" />
                                ) : (
                                  <Copy className="h-3 w-3" />
                                )}
                              </button>
                            </div>
                          </td>
                          <td className="max-w-[160px] truncate px-3 py-2 font-medium text-[#141210]">
                            {item.customerName}
                            {(overCap || isDupPhone || isDupName) && (
                              <span
                                title={[
                                  overCap ? `Vượt sức chứa bàn (${item.guestCount}/${item.tableCapacity})` : '',
                                  isDupPhone ? 'Trùng SĐT & khung giờ' : '',
                                  isDupName ? 'Trùng tên & khung giờ' : '',
                                ]
                                  .filter(Boolean)
                                  .join(' · ')}
                                className="ml-1.5 inline-flex align-middle text-[#D14B3A]"
                              >
                                <AlertTriangle className="h-3.5 w-3.5" />
                              </span>
                            )}
                          </td>
                          <td className="px-3 py-2 font-mono text-xs text-[#2B2118]">{item.customerPhone}</td>
                          <td className="px-3 py-2 text-xs text-[#2B2118]">{formatTableCompact(item)}</td>
                          <td className="px-3 py-2 text-xs text-[#2B2118]">
                            <div>{formatDateTimeVn(item.reservationTime)}</div>
                            <div className="text-[11px] text-[#7A6A58]">{getRelativeLabel(item.reservationTime)}</div>
                          </td>
                          <td className="px-3 py-2 text-xs font-medium text-[#141210]">{item.guestCount}</td>
                          <td className="px-3 py-2 text-xs text-[#6F6659]">{getSource(item)}</td>
                          <td className="px-3 py-2 whitespace-nowrap">
                            <span className={`inline-flex rounded-full border px-2.5 py-0.5 text-xs font-semibold ${st.cls}`}>
                              {st.label}
                            </span>
                          </td>
                          <td className="sticky right-0 bg-white px-3 py-2 shadow-[-4px_0_8px_-4px_rgba(0,0,0,0.06)]">
                            {renderActions(item)}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>

              {/* Mobile Cards */}
              <div className="space-y-3 md:hidden">
                {group.items.map((item) => {
                  const st = STATUS_MAP[item.status] ?? {
                    label: item.status,
                    cls: 'bg-[#F3F4F6] text-[#4B5563] border-[#E5E7EB]',
                  };
                  return (
                    <div key={item.id} className="space-y-2 rounded-2xl border border-[#E9E4DC] bg-white p-4">
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-semibold text-[#141210]">{item.customerName}</span>
                        <span className={`inline-flex rounded-full border px-2.5 py-0.5 text-xs font-semibold ${st.cls}`}>
                          {st.label}
                        </span>
                      </div>
                      <div className="text-xs text-[#6F6659]">
                        Mã <span className="font-mono font-bold text-[#141210]">{item.shortCode ?? item.id.slice(-8)}</span>
                        {' · '}{item.customerPhone} · {formatTableCompact(item)} · {item.guestCount} khách
                      </div>
                      <div className="text-xs text-[#7A6A58]">
                        {formatDateTimeVn(item.reservationTime)} ({getRelativeLabel(item.reservationTime)}) ·{' '}
                        {getSource(item)}
                      </div>
                      <div className="pt-1">{renderActions(item)}</div>
                    </div>
                  );
                })}
              </div>
            </section>
          ))
        )}

        <AdminPagination
          page={reservationsPagination.page}
          totalPages={reservationsPagination.totalPages}
          totalItems={reservationsPagination.totalItems}
          pageSize={reservationsPagination.pageSize}
          onPageChange={reservationsPagination.setPage}
          onPageSizeChange={reservationsPagination.setPageSize}
          itemLabel="đơn đặt bàn"
        />
      </div>

      {assigningItem && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4">
          <div className="w-full max-w-sm space-y-4 rounded-2xl border border-[#E9E4DC] bg-white p-5">
            <h3 className="text-base font-bold text-[#141210]">
              Gán / đổi bàn cho {assigningItem.customerName}
            </h3>
            <select
              value={selectedTableId}
              onChange={(e) => setSelectedTableId(e.target.value)}
              className="w-full rounded-xl border border-[#E9E4DC] bg-[#F6F4F0] px-3 py-2 text-sm text-[#141210]"
            >
              <option value="">-- Chọn bàn --</option>
              {tables.map((t) => (
                <option key={t.id} value={t.id}>
                  {t.tableNumber} ({t.capacity} chỗ{t.zoneName ? ` · ${t.zoneName}` : ''})
                </option>
              ))}
            </select>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setAssigningItem(null)}
                className="rounded-xl border border-[#E9E4DC] px-3.5 py-2 text-xs font-semibold text-[#2B2118]"
              >
                Đóng
              </button>
              <button
                type="button"
                disabled={!selectedTableId || busyId === assigningItem.id}
                onClick={() => void handleAssignTable()}
                className="rounded-xl bg-[#8C1D2C] px-3.5 py-2 text-xs font-semibold text-white disabled:opacity-50"
              >
                Lưu bàn
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
