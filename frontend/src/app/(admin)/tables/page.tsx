'use client';
import { toast as globalToast } from '@/stores/useToastStore';

import * as React from 'react';
import {
  Split,
  Plus,
  Clock,
  QrCode,
  X,
  CalendarDays,
  Layers,
  Search,
  GitMerge,
  AlertCircle,
  Loader2,
  Users,
} from 'lucide-react';
import {
  adminFloorPlanService,
  type AdminOrderDetailDto,
  type AdminTableDto,
  type AdminZoneDto,
  type BackendTableStatus,
  type TableMutationPayload,
  type ZoneMutationPayload,
} from '@/services/adminFloorPlanService';
import { ApiError } from '@/lib/api-client';
import { createStaffStompClient } from '@/lib/stomp';
import { generateIdempotencyKey } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import {
  TABLE_STATUS_META,
  computeStatusCounts,
  filterAdminTables,
  getElapsedMinutes,
  getMergedGroupCapacity,
  getMergedGroupLabel,
  isTableOverdue,
  type TableFilterStatus,
} from './tables-helpers';
import { ZoneManagerModal } from './components/ZoneManagerModal';
import { TableFormModal } from './components/TableFormModal';
import { TableQrModal } from './components/TableQrModal';
import { TableDetailDrawer } from './components/TableDetailDrawer';

function getErrorMessage(err: unknown, fallback: string): string {
  if (err instanceof ApiError) return err.message;
  if (err instanceof Error && err.message) return err.message;
  return fallback;
}

function getDefaultDateInput(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  const d = String(now.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export default function AdminTablesPage() {
  const accessToken = useAuthStore((s) => s.staffToken);
  const canManageLayout = useAuthStore((s) => s.hasPermission('TABLE:FLOOR_LAYOUT:UPDATE'));
  const canUpdateState = useAuthStore((s) => s.hasPermission('TABLE:STATE:UPDATE'));
  const canMergeSplit = useAuthStore((s) => s.hasPermission('POS:BILL_SPLIT_MERGE:EXECUTE'));

  const [zones, setZones] = React.useState<AdminZoneDto[]>([]);
  const [tables, setTables] = React.useState<AdminTableDto[]>([]);
  const [isLoading, setIsLoading] = React.useState(true);
  const [loadError, setLoadError] = React.useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = React.useState(false);
  const [, setIsRealtimeConnected] = React.useState(false);

  // Filters
  const [activeZoneId, setActiveZoneId] = React.useState<string>('ALL');
  const [statusFilter, setStatusFilter] = React.useState<TableFilterStatus>('ALL');
  const [searchQuery, setSearchQuery] = React.useState('');
  const [nowMs, setNowMs] = React.useState(() => Date.now());

  // Selected Table Drawer + Active Order Detail
  const [selectedTableId, setSelectedTableId] = React.useState<string | null>(null);
  const [orderDetail, setOrderDetail] = React.useState<AdminOrderDetailDto | null>(null);
  const [isOrderLoading, setIsOrderLoading] = React.useState(false);

  // Modals
  const [zoneModalOpen, setZoneModalOpen] = React.useState(false);
  const [tableFormState, setTableFormState] = React.useState<{
    open: boolean;
    mode: 'create' | 'edit';
    table: AdminTableDto | null;
  }>({ open: false, mode: 'create', table: null });
  const [qrTableId, setQrTableId] = React.useState<string | null>(null);

  // Merge Modal
  const [mergeModalOpen, setMergeModalOpen] = React.useState(false);
  const [mergeSourceId, setMergeSourceId] = React.useState('');
  const [mergeTargetId, setMergeTargetId] = React.useState('');

  // Reservation Modal
  const [bookingModalOpen, setBookingModalOpen] = React.useState(false);
  const [newBooking, setNewBooking] = React.useState({
    customerName: '',
    customerPhone: '',
    guestCount: '4',
    tableId: '',
    date: getDefaultDateInput(),
    time: '19:30',
    notes: '',
  });

  // Toast & Stable Idempotency Keys (giữ nguyên key qua các lần retry cùng thao tác)
  const syncDebounceRef = React.useRef<ReturnType<typeof setTimeout> | null>(null);
  const pendingOpKeysRef = React.useRef<Map<string, string>>(new Map());

  const getOrCreateStableKey = React.useCallback((signature: string): string => {
    const existing = pendingOpKeysRef.current.get(signature);
    if (existing) return existing;
    const created = generateIdempotencyKey();
    pendingOpKeysRef.current.set(signature, created);
    return created;
  }, []);

  const clearStableKey = React.useCallback((signature: string) => {
    pendingOpKeysRef.current.delete(signature);
  }, []);

  const [confirmDialog, setConfirmDialog] = React.useState<{
    open: boolean;
    title: string;
    message: string;
    confirmLabel: string;
    tone: 'warning' | 'danger';
    onConfirm: () => Promise<void>;
  } | null>(null);

  const showToast = React.useCallback((msg: string, tone: 'info' | 'error' = 'info') => {
    globalToast.show(msg, { variant: tone === 'error' ? 'error' : 'success' });
  }, []);

  React.useEffect(() => {
    return () => {
      if (syncDebounceRef.current) clearTimeout(syncDebounceRef.current);
    };
  }, []);

  // Tick elapsed minutes every 30s
  React.useEffect(() => {
    const id = setInterval(() => setNowMs(Date.now()), 30000);
    return () => clearInterval(id);
  }, []);

  // Escape key closes modals/drawer
  React.useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setSelectedTableId(null);
        setZoneModalOpen(false);
        setTableFormState((prev) => ({ ...prev, open: false }));
        setQrTableId(null);
        setMergeModalOpen(false);
        setBookingModalOpen(false);
        setConfirmDialog(null);
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, []);

  // REST sync function (used on mount, manual refresh, and STOMP reconnect)
  const syncFloorPlan = React.useCallback(async (silent = false) => {
    if (!silent) setIsLoading(true);
    try {
      const [fetchedZones, fetchedTables] = await Promise.all([
        adminFloorPlanService.getZones(),
        adminFloorPlanService.getTables(canManageLayout),
      ]);
      setZones(fetchedZones);
      setTables(fetchedTables);
      setLoadError(null);
    } catch (err) {
      const message = getErrorMessage(err, 'Không thể tải dữ liệu sơ đồ bàn từ máy chủ.');
      setLoadError(message);
    } finally {
      setIsLoading(false);
    }
  }, [canManageLayout]);

  React.useEffect(() => {
    void syncFloorPlan(false);
  }, [syncFloorPlan]);

  // STOMP Realtime + Reconnect REST Sync on /topic/pos/tables
  React.useEffect(() => {
    if (!accessToken) return;

    const client = createStaffStompClient(accessToken);
    let subscription: { unsubscribe: () => void } | null = null;

    client.onConnect = () => {
      setIsRealtimeConnected(true);
      // Luật thép Reconnect REST Sync: luôn gọi REST đồng bộ mới nhất khi vừa (re)connect
      void syncFloorPlan(true);

      subscription = client.subscribe('/topic/pos/tables', () => {
        if (syncDebounceRef.current) clearTimeout(syncDebounceRef.current);
        syncDebounceRef.current = setTimeout(() => {
          void syncFloorPlan(true);
        }, 200);
      });
    };

    client.onWebSocketClose = () => {
      setIsRealtimeConnected(false);
    };

    client.onStompError = () => {
      setIsRealtimeConnected(false);
    };

    client.activate();

    return () => {
      subscription?.unsubscribe();
      void client.deactivate();
      setIsRealtimeConnected(false);
    };
  }, [accessToken, syncFloorPlan]);

  const selectedTable = React.useMemo(
    () => (selectedTableId ? tables.find((t) => t.id === selectedTableId) ?? null : null),
    [tables, selectedTableId]
  );

  const qrTable = React.useMemo(
    () => (qrTableId ? tables.find((t) => t.id === qrTableId) ?? null : null),
    [tables, qrTableId]
  );

  // Fetch active order details when opening drawer for a table with currentOrderId
  React.useEffect(() => {
    const orderId = selectedTable?.currentOrderId;
    if (!orderId) {
      setOrderDetail(null);
      setIsOrderLoading(false);
      return;
    }

    let cancelled = false;
    setIsOrderLoading(true);
    adminFloorPlanService
      .getOrderDetail(orderId)
      .then((detail) => {
        if (!cancelled) setOrderDetail(detail);
      })
      .catch(() => {
        if (!cancelled) setOrderDetail(null);
      })
      .finally(() => {
        if (!cancelled) setIsOrderLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [selectedTable?.currentOrderId]);

  // Keep merge/booking defaults valid when tables list changes
  React.useEffect(() => {
    if (tables.length === 0) return;
    setMergeSourceId((prev) => (prev && tables.some((t) => t.id === prev) ? prev : tables[0].id));
    setMergeTargetId((prev) =>
      prev && tables.some((t) => t.id === prev)
        ? prev
        : tables[Math.min(1, tables.length - 1)].id
    );
    setNewBooking((prev) => ({
      ...prev,
      tableId:
        prev.tableId && tables.some((t) => t.id === prev.tableId)
          ? prev.tableId
          : tables.find((t) => t.status === 'VACANT')?.id ?? tables[0].id,
    }));
  }, [tables]);

  const statusCounts = React.useMemo(() => computeStatusCounts(tables, nowMs), [tables, nowMs]);
  const displayedTables = React.useMemo(
    () => filterAdminTables(tables, activeZoneId, statusFilter, searchQuery, nowMs),
    [tables, activeZoneId, statusFilter, searchQuery, nowMs]
  );

  // ─── Action Handlers ──────────────────────────────────────────────────────

  const handleUpdateStatus = async (tableId: string, newStatus: BackendTableStatus) => {
    setIsSubmitting(true);
    try {
      await adminFloorPlanService.updateTableStatus(tableId, newStatus);
      await syncFloorPlan(true);
      showToast(`Đã cập nhật trạng thái bàn sang [${TABLE_STATUS_META[newStatus].label}]`);
    } catch (err) {
      showToast(getErrorMessage(err, 'Không thể cập nhật trạng thái bàn'), 'error');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleCreateZone = async (payload: ZoneMutationPayload) => {
    setIsSubmitting(true);
    try {
      await adminFloorPlanService.createZone(payload);
      await syncFloorPlan(true);
      showToast(`Đã tạo khu vực "${payload.name}"`);
    } catch (err) {
      showToast(getErrorMessage(err, 'Không thể tạo khu vực'), 'error');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleUpdateZone = async (zoneId: string, payload: ZoneMutationPayload) => {
    setIsSubmitting(true);
    try {
      await adminFloorPlanService.updateZone(zoneId, payload);
      await syncFloorPlan(true);
      showToast(`Đã cập nhật khu vực "${payload.name}"`);
    } catch (err) {
      showToast(getErrorMessage(err, 'Không thể cập nhật khu vực'), 'error');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleDeleteZone = async (zoneId: string) => {
    setIsSubmitting(true);
    try {
      await adminFloorPlanService.deleteZone(zoneId);
      if (activeZoneId === zoneId) setActiveZoneId('ALL');
      await syncFloorPlan(true);
      showToast('Đã xóa khu vực thành công');
    } catch (err) {
      showToast(getErrorMessage(err, 'Không thể xóa khu vực'), 'error');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleSubmitTableForm = async (payload: TableMutationPayload, tableId?: string) => {
    setIsSubmitting(true);
    try {
      if (tableId) {
        await adminFloorPlanService.updateTable(tableId, payload);
        showToast(`Đã cập nhật thông tin bàn ${payload.tableNumber}`);
      } else {
        await adminFloorPlanService.createTable(payload);
        showToast(`Đã thêm bàn ${payload.tableNumber} mới`);
      }
      setTableFormState({ open: false, mode: 'create', table: null });
      await syncFloorPlan(true);
    } catch (err) {
      showToast(getErrorMessage(err, 'Không thể lưu thông tin bàn'), 'error');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleDeleteTable = async (table: AdminTableDto) => {
    setConfirmDialog({
      open: true,
      title: `Xóa ${table.tableNumber}?`,
      message: `Bạn có chắc muốn xóa ${table.tableNumber}? Thao tác này không thể hoàn tác.`,
      confirmLabel: 'Xóa Bàn',
      tone: 'danger',
      onConfirm: async () => {
        setIsSubmitting(true);
        try {
          await adminFloorPlanService.deleteTable(table.id);
          setSelectedTableId(null);
          setConfirmDialog(null);
          await syncFloorPlan(true);
          showToast(`Đã xóa bàn ${table.tableNumber}`);
        } catch (err) {
          showToast(getErrorMessage(err, 'Không thể xóa bàn'), 'error');
        } finally {
          setIsSubmitting(false);
        }
      },
    });
  };

  const handleRegenerateQr = async (tableId: string) => {
    const targetTable = tables.find((t) => t.id === tableId);
    setConfirmDialog({
      open: true,
      title: `Làm mới mã QR${targetTable ? ` — ${targetTable.tableNumber}` : ''}?`,
      message:
        'Làm mới mã QR sẽ vô hiệu hóa ngay mã QR cũ đã in cho bàn này. Khách cần quét mã mới để gọi món. Bạn có chắc muốn tiếp tục?',
      confirmLabel: 'Làm Mới QR',
      tone: 'warning',
      onConfirm: async () => {
        setIsSubmitting(true);
        try {
          await adminFloorPlanService.regenerateQrToken(tableId);
          setConfirmDialog(null);
          await syncFloorPlan(true);
          showToast('Đã tạo mã QR mới cho bàn thành công');
        } catch (err) {
          showToast(getErrorMessage(err, 'Không thể làm mới mã QR'), 'error');
        } finally {
          setIsSubmitting(false);
        }
      },
    });
  };

  const handleConfirmMerge = async () => {
    if (!mergeSourceId || !mergeTargetId || mergeSourceId === mergeTargetId) {
      showToast('Vui lòng chọn 2 bàn khác nhau để gộp', 'error');
      return;
    }
    const opSignature = `MERGE:${mergeSourceId}->${mergeTargetId}`;
    const idempotencyKey = getOrCreateStableKey(opSignature);
    setIsSubmitting(true);
    try {
      await adminFloorPlanService.mergeTables([mergeSourceId], mergeTargetId, idempotencyKey);
      clearStableKey(opSignature);
      setMergeModalOpen(false);
      await syncFloorPlan(true);
      showToast('Đã gộp bàn thành công và đồng bộ tới POS!');
    } catch (err) {
      showToast(getErrorMessage(err, 'Không thể gộp bàn'), 'error');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleSplitMember = async (masterTableId: string, memberTableId: string) => {
    const opSignature = `SPLIT:${masterTableId}:${memberTableId}`;
    const idempotencyKey = getOrCreateStableKey(opSignature);
    setIsSubmitting(true);
    try {
      await adminFloorPlanService.splitMergedTables(masterTableId, [memberTableId], idempotencyKey);
      clearStableKey(opSignature);
      await syncFloorPlan(true);
      showToast('Đã tách bàn khỏi nhóm gộp thành công');
    } catch (err) {
      showToast(getErrorMessage(err, 'Không thể tách bàn'), 'error');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleCreateBooking = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newBooking.customerName.trim() || !newBooking.customerPhone.trim() || !newBooking.tableId) {
      showToast('Vui lòng nhập đủ tên khách, SĐT và bàn đặt', 'error');
      return;
    }

    const reservationDate = new Date(`${newBooking.date}T${newBooking.time}:00`);
    if (Number.isNaN(reservationDate.getTime())) {
      showToast('Ngày hoặc giờ đặt bàn không hợp lệ', 'error');
      return;
    }

    const opSignature = `BOOKING:${newBooking.tableId}:${newBooking.customerPhone.trim()}:${newBooking.date}:${newBooking.time}`;
    const idempotencyKey = getOrCreateStableKey(opSignature);
    setIsSubmitting(true);
    try {
      await adminFloorPlanService.createReservation(
        {
          customerName: newBooking.customerName.trim(),
          customerPhone: newBooking.customerPhone.trim(),
          guestCount: Number(newBooking.guestCount) || 2,
          reservationTime: reservationDate.toISOString(),
          tableId: newBooking.tableId,
          notes: newBooking.notes.trim() || undefined,
        },
        idempotencyKey
      );
      clearStableKey(opSignature);
      setBookingModalOpen(false);
      setNewBooking((prev) => ({
        ...prev,
        customerName: '',
        customerPhone: '',
        notes: '',
      }));
      await syncFloorPlan(true);
      showToast('Đã tiếp nhận đặt bàn thành công!');
    } catch (err) {
      showToast(getErrorMessage(err, 'Không thể tạo đặt bàn'), 'error');
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <div className="w-full">
      <div className="px-4 sm:px-6 lg:px-8 py-5 sm:py-6 space-y-5 sm:space-y-6 max-w-[1720px] mx-auto w-full">
        {/* Top Header */}
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-4 pb-5 border-b border-stone-200">
          <div className="space-y-1">
            <div className="flex items-center gap-2.5 flex-wrap">
              <h1 className="font-ops text-xl sm:text-2xl lg:text-3xl font-bold tracking-tight text-stone-900">
                Sơ Đồ Bàn Ăn &amp; Điều Phối
              </h1>
            </div>
          </div>

          <div className="flex items-center flex-wrap gap-2">

            {canManageLayout && (
              <>
                <button
                  type="button"
                  onClick={() => setZoneModalOpen(true)}
                  className="inline-flex items-center gap-1.5 px-3 py-2 bg-white text-stone-800 border border-stone-200 hover:bg-stone-50 text-xs font-bold rounded-lg shadow-2xs cursor-pointer"
                >
                  <Layers className="h-3.5 w-3.5 text-ops-brand" />
                  <span>Khu Vực ({zones.length})</span>
                </button>
                <button
                  type="button"
                  disabled={zones.length === 0}
                  onClick={() => setTableFormState({ open: true, mode: 'create', table: null })}
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-stone-900 hover:bg-stone-800 disabled:opacity-50 text-white text-xs font-bold rounded-lg shadow-2xs cursor-pointer"
                >
                  <Plus className="h-3.5 w-3.5" />
                  <span>Thêm Bàn</span>
                </button>
              </>
            )}

            {canMergeSplit && (
              <button
                type="button"
                disabled={tables.length < 2}
                onClick={() => setMergeModalOpen(true)}
                className="inline-flex items-center gap-1.5 px-3 py-2 bg-white text-stone-800 border border-stone-200 hover:bg-stone-50 disabled:opacity-50 text-xs font-bold rounded-lg shadow-2xs cursor-pointer"
              >
                <Split className="h-3.5 w-3.5 text-ops-brand" />
                <span>Gộp Bàn</span>
              </button>
            )}

            <button
              type="button"
              disabled={tables.length === 0}
              onClick={() => setBookingModalOpen(true)}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-ops-brand hover:bg-ops-brand-dark disabled:opacity-50 text-white text-xs font-bold rounded-lg shadow-xs cursor-pointer"
            >
              <CalendarDays className="h-3.5 w-3.5" />
              <span>Đặt Bàn</span>
            </button>
          </div>
        </div>

        {/* Error banner */}
        {loadError && (
          <div className="p-4 rounded-xl bg-rose-50 border border-rose-200 text-rose-800 text-xs flex items-center justify-between gap-3">
            <div className="flex items-center gap-2">
              <AlertCircle className="w-4 h-4 shrink-0" />
              <span>{loadError}</span>
            </div>
            <button
              type="button"
              onClick={() => void syncFloorPlan(false)}
              className="px-3 py-1 bg-rose-700 text-white rounded font-bold cursor-pointer"
            >
              Thử lại
            </button>
          </div>
        )}

        {/* Zone Tabs + Search */}
        <div className="flex flex-col xl:flex-row xl:items-center justify-between gap-3">
          <div className="flex items-center gap-1.5 p-1 bg-white rounded-xl border border-stone-200 shadow-2xs flex-wrap">
            <button
              type="button"
              onClick={() => setActiveZoneId('ALL')}
              className={`py-1.5 px-3 rounded-lg text-xs font-bold transition-all flex items-center gap-1.5 cursor-pointer ${activeZoneId === 'ALL'
                  ? 'bg-stone-900 text-white shadow-2xs'
                  : 'text-stone-600 hover:text-stone-900'
                }`}
            >
              <span>Tất cả</span>
              <span className="text-[11px] px-1.5 py-0.5 rounded-full bg-white/15 font-mono">
                {tables.length}
              </span>
            </button>
            {zones.map((z) => {
              const count = tables.filter((t) => t.zoneId === z.id).length;
              const isActive = activeZoneId === z.id;
              return (
                <button
                  key={z.id}
                  type="button"
                  onClick={() => setActiveZoneId(z.id)}
                  className={`py-1.5 px-3 rounded-lg text-xs font-bold transition-all flex items-center gap-1.5 cursor-pointer ${isActive
                      ? 'bg-stone-100 text-stone-900 border border-stone-300 shadow-2xs'
                      : 'text-stone-600 hover:text-stone-900'
                    }`}
                >
                  <span>{z.name}</span>
                  <span className="text-[11px] px-1.5 py-0.5 rounded-full bg-white font-mono text-stone-700 border border-stone-200">
                    {count}
                  </span>
                </button>
              );
            })}
          </div>

          <div className="relative w-full xl:w-64">
            <Search className="w-4 h-4 text-stone-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Tìm mã bàn, khu vực..."
              className="w-full pl-9 pr-3 py-2 text-xs bg-white border border-stone-200 rounded-xl text-stone-800 focus:outline-none focus:border-ops-brand"
            />
          </div>
        </div>

        {/* Quick Status Filter Cards */}
        <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-2 text-xs">
          {(
            [
              { key: 'VACANT', label: 'Trống', count: statusCounts.VACANT, dot: 'bg-emerald-600' },
              { key: 'RESERVED', label: 'Đã đặt', count: statusCounts.RESERVED, dot: 'bg-sky-600' },
              { key: 'SERVING', label: 'Đang phục vụ', count: statusCounts.SERVING, dot: 'bg-amber-500' },
              { key: 'BILLING', label: 'Chờ TT', count: statusCounts.BILLING, dot: 'bg-ops-brand' },
              { key: 'OVERDUE', label: 'Quá 90p', count: statusCounts.OVERDUE, dot: 'bg-rose-600' },
              { key: 'CLEANING', label: 'Đang dọn', count: statusCounts.CLEANING, dot: 'bg-stone-400' },
            ] as const
          ).map((item) => {
            const active = statusFilter === item.key;
            return (
              <button
                key={item.key}
                type="button"
                onClick={() => setStatusFilter(active ? 'ALL' : item.key)}
                className={`flex flex-col p-2.5 rounded-lg border text-left cursor-pointer transition-all ${active
                    ? 'bg-stone-900 text-white border-stone-900'
                    : 'bg-white border-stone-200 hover:bg-stone-50 text-stone-900'
                  }`}
              >
                <span
                  className={`font-mono text-[11px] uppercase font-bold tracking-wider ${active ? 'text-stone-300' : 'text-stone-600'
                    }`}
                >
                  {item.label}
                </span>
                <div className="flex items-center gap-1.5 mt-1">
                  <span className={`w-2.5 h-2.5 rounded-full ${item.dot}`} />
                  <span className="font-mono text-sm font-extrabold">{item.count} Bàn</span>
                </div>
              </button>
            );
          })}
        </div>

        {/* Table Cards Grid */}
        {isLoading && tables.length === 0 ? (
          <div className="py-16 flex flex-col items-center justify-center gap-2 text-stone-500 text-xs">
            <Loader2 className="w-6 h-6 animate-spin text-ops-brand" />
            <span>Đang tải sơ đồ bàn từ hệ thống...</span>
          </div>
        ) : displayedTables.length === 0 ? (
          <div className="py-14 px-6 text-center bg-white rounded-xl border border-dashed border-stone-300 space-y-2">
            <p className="text-sm font-bold text-stone-800">Không tìm thấy bàn ăn phù hợp</p>
            <p className="text-xs text-stone-500">
              Thử đổi bộ lọc khu vực/trạng thái hoặc thêm bàn mới vào sơ đồ.
            </p>
          </div>
        ) : (
          <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-3 xl:grid-cols-4 gap-4">
            {displayedTables.map((t) => {
              const meta = TABLE_STATUS_META[t.status];
              const elapsed = getElapsedMinutes(t.occupiedAt, nowMs);
              const overdue = isTableOverdue(t, nowMs);
              const groupLabel = getMergedGroupLabel(t);
              const groupCapacity = getMergedGroupCapacity(t);
              const memberCount = t.mergedMemberTables?.length ?? 0;
              return (
                <div
                  key={t.id}
                  onClick={() => setSelectedTableId(t.id)}
                  className={`bg-white rounded-xl border border-stone-200 p-4 flex flex-col justify-between shadow-2xs hover:shadow-md hover:border-ops-brand transition-all cursor-pointer group ${overdue ? 'border-l-4 border-l-rose-600 bg-rose-50/20' : meta.borderClass
                    }`}
                >
                  <div className="flex items-start justify-between gap-2 pb-2 border-b border-stone-100">
                    <div className="min-w-0">
                      <div className="flex items-center gap-2">
                        <h2 className="font-ops text-stone-900 text-base font-bold group-hover:text-ops-brand transition-colors truncate">
                          {groupLabel}
                        </h2>
                        <span className="font-mono text-[11px] px-1.5 py-0.5 rounded bg-stone-100 text-stone-700 font-bold border border-stone-200 inline-flex items-center gap-0.5 shrink-0">
                          <Users className="w-3 h-3" />
                          {groupCapacity}
                        </span>
                      </div>
                      <p className="text-[11px] text-stone-500 truncate mt-0.5">
                        {t.zoneName ?? 'Chưa phân khu'}
                        {memberCount > 0 ? ` · Nhóm gộp ${memberCount + 1} bàn` : ''}
                      </p>
                    </div>

                    {elapsed > 0 && (
                      <span
                        className={`font-mono text-xs font-bold flex items-center gap-1 shrink-0 ${overdue ? 'text-rose-700' : 'text-stone-600'
                          }`}
                      >
                        <Clock className="w-3.5 h-3.5" />
                        {elapsed}p
                      </span>
                    )}
                  </div>

                  <div className="flex items-center justify-between py-3 gap-2">
                    <div className="flex items-center gap-1.5">
                      <span
                        className={`w-2.5 h-2.5 rounded-full ${overdue ? 'bg-rose-600' : meta.dotClass
                          }`}
                      />
                      <span className="text-xs font-bold text-stone-900">
                        {overdue ? `${meta.shortLabel} (Quá 90p)` : meta.label}
                      </span>
                    </div>

                    {(canManageLayout || Boolean(t.qrCodeToken)) && (
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          setQrTableId(t.id);
                        }}
                        className="p-1.5 rounded-lg bg-stone-100 hover:bg-stone-200 text-stone-700 cursor-pointer"
                        title="Xem / In mã QR bàn"
                      >
                        <QrCode className="w-3.5 h-3.5" />
                      </button>
                    )}
                  </div>

                  <div className="pt-2 border-t border-stone-100 flex items-center justify-between text-[11px] text-stone-500 font-medium">
                    <span className="flex items-center gap-1 truncate">
                      {t.mergedIntoTableNumber ? (
                        <>
                          <GitMerge className="w-3.5 h-3.5 text-amber-600 shrink-0" />
                          <span className="text-amber-700 font-semibold truncate">
                            Gộp vào {t.mergedIntoTableNumber}
                          </span>
                        </>
                      ) : t.mergedMemberTables && t.mergedMemberTables.length > 0 ? (
                        <>
                          <GitMerge className="w-3.5 h-3.5 text-ops-brand shrink-0" />
                          <span className="text-stone-700 font-semibold truncate">
                            Gộp +{t.mergedMemberTables.length} bàn
                          </span>
                        </>
                      ) : t.currentOrderId ? (
                        <span className="text-stone-700 font-semibold">Đang có đơn mở</span>
                      ) : (
                        <span>Sẵn sàng phục vụ</span>
                      )}
                    </span>
                    <span className="text-stone-400 group-hover:text-ops-brand font-bold shrink-0">
                      Chi tiết &rarr;
                    </span>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* Table Detail Drawer */}
      <TableDetailDrawer
        table={selectedTable}
        orderDetail={orderDetail}
        isOrderLoading={isOrderLoading}
        isSubmitting={isSubmitting}
        nowMs={nowMs}
        canManageLayout={canManageLayout}
        canUpdateState={canUpdateState}
        canMergeSplit={canMergeSplit}
        onClose={() => setSelectedTableId(null)}
        onUpdateStatus={handleUpdateStatus}
        onOpenQr={(t) => setQrTableId(t.id)}
        onOpenMerge={(tableId) => {
          setMergeSourceId(tableId);
          setMergeModalOpen(true);
        }}
        onSplitMember={handleSplitMember}
        onEditTable={(t) => setTableFormState({ open: true, mode: 'edit', table: t })}
        onDeleteTable={handleDeleteTable}
      />

      {/* Zone Manager Modal */}
      <ZoneManagerModal
        open={zoneModalOpen}
        zones={zones}
        isSubmitting={isSubmitting}
        onClose={() => setZoneModalOpen(false)}
        onCreateZone={handleCreateZone}
        onUpdateZone={handleUpdateZone}
        onDeleteZone={handleDeleteZone}
      />

      {/* Create / Edit Table Modal */}
      <TableFormModal
        open={tableFormState.open}
        mode={tableFormState.mode}
        initialTable={tableFormState.table}
        zones={zones}
        defaultZoneId={activeZoneId}
        isSubmitting={isSubmitting}
        onClose={() => setTableFormState((prev) => ({ ...prev, open: false }))}
        onSubmit={handleSubmitTableForm}
      />

      {/* Table QR Modal */}
      <TableQrModal
        table={qrTable}
        canRegenerate={canManageLayout}
        isSubmitting={isSubmitting}
        onClose={() => setQrTableId(null)}
        onRegenerateQr={handleRegenerateQr}
      />

      {/* Merge Tables Modal */}
      {mergeModalOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Gộp Bàn Ăn"
          className="fixed inset-0 bg-stone-900/50 z-50 flex items-center justify-center p-4 backdrop-blur-xs"
        >
          <div className="bg-white rounded-xl max-w-sm w-full p-6 shadow-xl border border-ops-border space-y-4">
            <div className="flex items-center justify-between pb-2 border-b border-ops-border">
              <div className="flex items-center gap-2">
                <Split className="w-5 h-5 text-ops-brand" />
                <h3 className="font-ops text-base font-bold text-ops-ink">Gộp Bàn Ăn</h3>
              </div>
              <button
                type="button"
                onClick={() => setMergeModalOpen(false)}
                aria-label="Đóng modal gộp bàn"
                className="w-7 h-7 rounded hover:bg-ops-bg text-ops-muted flex items-center justify-center cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="space-y-3 text-xs">
              <div>
                <label className="font-semibold text-stone-700 block mb-1">Bàn nguồn</label>
                <select
                  value={mergeSourceId}
                  onChange={(e) => setMergeSourceId(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink font-mono font-bold cursor-pointer"
                >
                  {tables.map((t) => (
                    <option key={t.id} value={t.id}>
                      {t.tableNumber} ({TABLE_STATUS_META[t.status].shortLabel})
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="font-semibold text-stone-700 block mb-1">Bàn đích (nhận gộp)</label>
                <select
                  value={mergeTargetId}
                  onChange={(e) => setMergeTargetId(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink font-mono font-bold cursor-pointer"
                >
                  {tables.map((t) => (
                    <option key={t.id} value={t.id}>
                      {t.tableNumber} ({TABLE_STATUS_META[t.status].shortLabel})
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <div className="flex justify-end gap-2 pt-3 border-t border-ops-border">
              <button
                type="button"
                onClick={() => setMergeModalOpen(false)}
                className="px-3.5 py-2 bg-stone-100 hover:bg-stone-200 text-stone-700 text-xs font-bold rounded-lg cursor-pointer"
              >
                Hủy
              </button>
              <button
                type="button"
                disabled={isSubmitting}
                onClick={handleConfirmMerge}
                className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark disabled:opacity-50 text-white text-xs font-bold rounded-lg cursor-pointer"
              >
                Xác Nhận Gộp
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Create Reservation Modal */}
      {bookingModalOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Tiếp Nhận Đặt Bàn Mới"
          className="fixed inset-0 bg-stone-900/50 z-50 flex items-center justify-center p-4 backdrop-blur-xs"
        >
          <div className="bg-white rounded-xl max-w-md w-full p-6 shadow-xl border border-ops-border space-y-4">
            <div className="flex items-center justify-between pb-2 border-b border-ops-border">
              <div className="flex items-center gap-2">
                <CalendarDays className="w-5 h-5 text-ops-brand" />
                <h3 className="font-ops text-base font-bold text-ops-ink">Tiếp Nhận Đặt Bàn Mới</h3>
              </div>
              <button
                type="button"
                onClick={() => setBookingModalOpen(false)}
                aria-label="Đóng modal đặt bàn"
                className="w-7 h-7 rounded hover:bg-ops-bg text-ops-muted flex items-center justify-center cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <form onSubmit={handleCreateBooking} className="space-y-3 text-xs">
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label className="font-semibold text-stone-800 block mb-1">
                    Tên khách hàng <span className="text-rose-600">*</span>
                  </label>
                  <input
                    type="text"
                    required
                    value={newBooking.customerName}
                    onChange={(e) => setNewBooking((p) => ({ ...p, customerName: e.target.value }))}
                    placeholder="Nguyễn Văn A"
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink"
                  />
                </div>
                <div>
                  <label className="font-semibold text-stone-800 block mb-1">
                    Số điện thoại <span className="text-rose-600">*</span>
                  </label>
                  <input
                    type="tel"
                    required
                    value={newBooking.customerPhone}
                    onChange={(e) => setNewBooking((p) => ({ ...p, customerPhone: e.target.value }))}
                    placeholder="0901234567"
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink font-mono"
                  />
                </div>
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="font-semibold text-stone-800 block mb-1">Chọn bàn</label>
                  <select
                    value={newBooking.tableId}
                    onChange={(e) => setNewBooking((p) => ({ ...p, tableId: e.target.value }))}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink font-mono font-bold cursor-pointer"
                  >
                    {tables.map((t) => (
                      <option key={t.id} value={t.id}>
                        {t.tableNumber} ({t.capacity} chỗ)
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <label className="font-semibold text-stone-800 block mb-1">Số khách</label>
                  <input
                    type="number"
                    min={1}
                    max={50}
                    value={newBooking.guestCount}
                    onChange={(e) => setNewBooking((p) => ({ ...p, guestCount: e.target.value }))}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink font-mono font-bold"
                  />
                </div>
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="font-semibold text-stone-800 block mb-1">Ngày đến</label>
                  <input
                    type="date"
                    required
                    value={newBooking.date}
                    onChange={(e) => setNewBooking((p) => ({ ...p, date: e.target.value }))}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink font-mono"
                  />
                </div>
                <div>
                  <label className="font-semibold text-stone-800 block mb-1">Giờ đến</label>
                  <input
                    type="time"
                    required
                    value={newBooking.time}
                    onChange={(e) => setNewBooking((p) => ({ ...p, time: e.target.value }))}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink font-mono"
                  />
                </div>
              </div>

              <div>
                <label className="font-semibold text-stone-800 block mb-1">Ghi chú</label>
                <textarea
                  rows={2}
                  value={newBooking.notes}
                  onChange={(e) => setNewBooking((p) => ({ ...p, notes: e.target.value }))}
                  placeholder="Sinh nhật, ghế trẻ em, gần cửa sổ..."
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink"
                />
              </div>

              <div className="flex justify-end gap-2 pt-3 border-t border-ops-border">
                <button
                  type="button"
                  onClick={() => setBookingModalOpen(false)}
                  className="px-3.5 py-2 bg-stone-100 hover:bg-stone-200 text-stone-700 font-bold rounded-lg cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={isSubmitting}
                  className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark disabled:opacity-50 text-white font-bold rounded-lg cursor-pointer"
                >
                  Lưu Đặt Bàn
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Custom Confirm Modal — Thay thế window.confirm mặc định của trình duyệt */}
      {confirmDialog?.open && (
        <div
          role="alertdialog"
          aria-modal="true"
          aria-labelledby="confirm-dialog-title"
          aria-describedby="confirm-dialog-desc"
          className="fixed inset-0 z-[70] flex items-center justify-center bg-stone-900/55 p-4 backdrop-blur-xs"
        >
          <div className="w-full max-w-md rounded-2xl border border-ops-border bg-white p-5 shadow-2xl space-y-4">
            <div className="flex items-start justify-between gap-3">
              <div className="flex items-start gap-3">
                <div
                  className={`flex h-10 w-10 shrink-0 items-center justify-center rounded-xl border ${confirmDialog.tone === 'danger'
                      ? 'bg-rose-50 border-rose-200 text-rose-700'
                      : 'bg-amber-50 border-amber-200 text-amber-700'
                    }`}
                >
                  <AlertCircle className="h-5 w-5" />
                </div>
                <div className="space-y-1">
                  <h3 id="confirm-dialog-title" className="text-base font-bold text-ops-ink">
                    {confirmDialog.title}
                  </h3>
                  <p id="confirm-dialog-desc" className="text-xs leading-relaxed text-ops-muted">
                    {confirmDialog.message}
                  </p>
                </div>
              </div>
              <button
                type="button"
                disabled={isSubmitting}
                onClick={() => setConfirmDialog(null)}
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-ops-border text-ops-muted hover:bg-ops-bg cursor-pointer disabled:opacity-50"
                aria-label="Đóng hộp thoại xác nhận"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div className="flex items-center justify-end gap-2 pt-2 border-t border-ops-border">
              <button
                type="button"
                disabled={isSubmitting}
                onClick={() => setConfirmDialog(null)}
                className="px-4 py-2 rounded-lg border border-ops-border bg-white hover:bg-ops-bg text-xs font-bold text-stone-700 cursor-pointer disabled:opacity-50"
              >
                Hủy Bỏ
              </button>
              <button
                type="button"
                disabled={isSubmitting}
                onClick={() => void confirmDialog.onConfirm()}
                className={`px-4 py-2 rounded-lg text-xs font-bold text-white shadow-xs cursor-pointer disabled:opacity-50 transition-colors ${confirmDialog.tone === 'danger'
                    ? 'bg-rose-600 hover:bg-rose-700'
                    : 'bg-amber-600 hover:bg-amber-700'
                  }`}
              >
                {isSubmitting ? 'Đang xử lý...' : confirmDialog.confirmLabel}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Toast Alert — z-[100] luôn nổi trên tất cả Modal và Drawer */}
    </div>
  );
}
