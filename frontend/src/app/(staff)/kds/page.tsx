'use client';

import * as React from 'react';
import Link from 'next/link';
import {
  Ticket,
  Batch,
  OrderChangeAlertData,
  StockItemWithStatus,
  IngredientCountItem,
} from '@/types';
import { stockService } from '@/lib/stockService';
import { buildKdsAlerts, KDS_ALERT_PRIORITY_LABEL } from './kdsAlerts';
import { kdsService as mockKdsService } from '@/services/mock';
import {
  ApiKdsService,
  KdsService,
  applyKdsOrderStatusEvent,
  deriveTicketStatus,
  filterActiveTickets,
  sortKdsTickets,
} from '@/services/kds';
import { getStompClient } from '@/lib/stomp';
import { useAuthStore } from '@/stores/useAuthStore';
import { useKdsStore } from '@/stores/useKdsStore';
import { KdsTicketCard } from '@/components/kds/KdsTicketCard';
import { KdsBatchCard } from '@/components/kds/KdsBatchCard';
import { TicketDetailDrawer } from '@/components/kds/TicketDetailDrawer';
import { OrderChangeAlert } from '@/components/kds/OrderChangeAlert';
import {
  buildKdsBatches,
  scheduleItemCompletion,
  scheduleTicketCompletion,
} from './kdsCompleteTicket';
import { toast } from '@/stores/useToastStore';
import { AlertCircle, Bell, RefreshCw, X } from 'lucide-react';

const isLiveMode = process.env.NEXT_PUBLIC_KDS_MODE === 'live';
const kdsService: KdsService = isLiveMode ? new ApiKdsService() : mockKdsService;
const API_BASE_URL = process.env.NEXT_PUBLIC_API_URL || 'http://localhost:8080/api/v1';
const PENDING_COMPLETE_KEY = 'kds_pending_complete_ticket';

type PendingCompletePayload =
  | {
      targetType?: 'ticket';
      ticketId: string;
      requestId: string;
    }
  | {
      targetType: 'batch';
      itemIds: string[];
      requestId: string;
    }
  | {
      targetType: 'item';
      ticketId: string;
      itemId: string;
      completesTicket: boolean;
      requestId: string;
    };

function readPendingComplete(): PendingCompletePayload | null {
  if (typeof window === 'undefined') return null;
  try {
    const raw = window.sessionStorage.getItem(PENDING_COMPLETE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as PendingCompletePayload;
    if (!parsed?.requestId) return null;
    if (parsed.targetType === 'batch' && Array.isArray(parsed.itemIds) && parsed.itemIds.length > 0) {
      return parsed;
    }
    if (parsed.targetType === 'item' && parsed.ticketId && parsed.itemId) {
      return parsed;
    }
    if ('ticketId' in parsed && parsed.ticketId) {
      return parsed;
    }
  } catch {
    // ignore storage parse error
  }
  return null;
}

function writePendingComplete(payload: PendingCompletePayload | null) {
  if (typeof window === 'undefined') return;
  try {
    if (payload) {
      window.sessionStorage.setItem(PENDING_COMPLETE_KEY, JSON.stringify(payload));
    } else {
      window.sessionStorage.removeItem(PENDING_COMPLETE_KEY);
    }
  } catch {
    // ignore storage error
  }
}

function flushPendingCompleteKeepalive(): Promise<void> | null {
  const pending = readPendingComplete();
  if (!pending) return null;
  writePendingComplete(null);

  if (!isLiveMode) {
    if (pending.targetType === 'batch') {
      return kdsService.completeBatch(pending.itemIds, pending.requestId).then(() => undefined).catch(() => undefined);
    }
    if (pending.targetType === 'item') {
      return kdsService
        .updateItemStatus(pending.ticketId, pending.itemId, 'READY', pending.requestId)
        .then(() => undefined)
        .catch(() => undefined);
    }
    return kdsService.updateTicketStatus(pending.ticketId, 'READY', pending.requestId).then(() => undefined).catch(() => undefined);
  }

  const token = useAuthStore.getState().getAccessToken();
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    'X-Request-ID': pending.requestId,
  };
  if (token) {
    headers['Authorization'] = `Bearer ${token}`;
  }

  if (pending.targetType === 'batch') {
    return fetch(`${API_BASE_URL}/kds/batches/complete`, {
      method: 'POST',
      headers,
      body: JSON.stringify({ itemIds: pending.itemIds }),
      keepalive: true,
    })
      .then(() => undefined)
      .catch(() => undefined);
  }

  if (pending.targetType === 'item') {
    return fetch(`${API_BASE_URL}/kds/items/${pending.itemId}/status`, {
      method: 'PATCH',
      headers,
      body: JSON.stringify({ status: 'READY' }),
      keepalive: true,
    })
      .then(() => undefined)
      .catch(() => undefined);
  }

  return fetch(`${API_BASE_URL}/kds/tickets/${pending.ticketId}/complete`, {
    method: 'PATCH',
    headers,
    body: JSON.stringify({}),
    keepalive: true,
  })
    .then(() => undefined)
    .catch(() => undefined);
}

export default function KitchenDisplayScreen() {
  const tickets = useKdsStore((s) => s.tickets);
  const setTickets = useKdsStore((s) => s.setTickets);
  const [alerts, setAlerts] = React.useState<OrderChangeAlertData[]>([]);
  const [activeAlertId, setActiveAlertId] = React.useState<string | null>(null);
  const [stockItems, setStockItems] = React.useState<StockItemWithStatus[]>([]);
  const [ingredients, setIngredients] = React.useState<IngredientCountItem[]>([]);
  const [showAlerts, setShowAlerts] = React.useState(false);
  const [alertsNow, setAlertsNow] = React.useState<number>(Date.now());
  const [loading, setLoading] = React.useState<boolean>(true);
  const [error, setError] = React.useState<string | null>(null);
  const [viewMode, setViewMode] = React.useState<'ticket' | 'batch'>('ticket');
  const [selectedTicketId, setSelectedTicketId] = React.useState<string | null>(null);
  const [completingBatchId, setCompletingBatchId] = React.useState<string | null>(null);

  // Quản lý Toast và Hoàn tác 5 giây
  const [undoToast, setUndoToast] = React.useState<{
    id: string;
    message: string;
    targetType: 'ticket' | 'batch' | 'item';
    targetId: string;
    snapshot: Ticket[];
  } | null>(null);
  const undoTimeoutRef = React.useRef<NodeJS.Timeout | null>(null);

  const fetchTickets = React.useCallback(async (silent = false) => {
    try {
      if (!silent) {
        setLoading(true);
      }
      setError(null);
      const [ticketsData, alertsData, stockResult, ingredientResult] = await Promise.all([
        kdsService.getTickets(),
        kdsService.getPendingOrderChanges(),
        // Cảnh báo tồn kho chỉ đọc thêm; lỗi tải kho không được làm hỏng danh sách phiếu bếp.
        stockService.getStockItems().catch(() => null),
        stockService.getIngredientCountItems().catch(() => null),
      ]);
      setTickets(ticketsData);
      setAlerts(alertsData);
      if (stockResult) setStockItems(stockResult);
      if (ingredientResult) setIngredients(ingredientResult);
      setAlertsNow(Date.now());
      if (alertsData.length > 0) {
        setActiveAlertId(alertsData[0].id);
      }
    } catch (err) {
      setError((err as Error).message || 'Không thể tải danh sách đơn bếp');
    } finally {
      if (!silent) {
        setLoading(false);
      }
    }
  }, []);

  React.useEffect(() => {
    const init = async () => {
      const pendingFlush = flushPendingCompleteKeepalive();
      if (pendingFlush) {
        await pendingFlush;
      }
      await fetchTickets();
    };
    init();

    // Flush thao tác Hoàn tất đang chờ trong 5s khi reload / đóng tab / ẩn trang
    const handleBeforeUnload = () => {
      flushPendingCompleteKeepalive();
    };
    const handleVisibilityChange = () => {
      if (document.visibilityState === 'hidden') {
        flushPendingCompleteKeepalive();
      }
    };
    window.addEventListener('beforeunload', handleBeforeUnload);
    document.addEventListener('visibilitychange', handleVisibilityChange);

    // Live mode: subscribe trực tiếp STOMP /topic/kds/orders + giữ poll REST K1 mỗi 10s làm fallback
    // (Thống nhất hẳn sang useKdsStore vẫn để sprint sau)
    let intervalId: NodeJS.Timeout | null = null;
    let stompSub: { unsubscribe: () => void } | null = null;
    const client = isLiveMode ? getStompClient() : null;
    const prevOnConnect = client?.onConnect;

    if (isLiveMode && client) {
      const subscribeOrders = () => {
        stompSub?.unsubscribe();
        stompSub = client.subscribe('/topic/kds/orders', (message: { body: string }) => {
          try {
            const payload = JSON.parse(message.body);
            if (payload?.action === 'UPDATE_STATUS' && payload?.data?.id && payload?.data?.status) {
              setTickets((prev) =>
                applyKdsOrderStatusEvent(prev, payload.data.id, payload.data.status)
              );
            } else if (payload?.action === 'ITEM_NUDGED' && payload?.orderItemId) {
              // S3: Chỉ tin số liệu server gửi; payload thiếu số liệu thì tải lại ticket qua REST thay vì tự cộng
              if (typeof payload.nudgeCount === 'number' && typeof payload.lastNudgedAt === 'string') {
                setTickets((prev) =>
                  prev.map((ticket) => ({
                    ...ticket,
                    items: ticket.items.map((item) =>
                      item.id === payload.orderItemId &&
                      (payload.nudgeCount > (item.nudgeCount ?? 0) ||
                        (payload.isExpedited === true && !item.isExpedited))
                        ? {
                            ...item,
                            nudgeCount: Math.max(payload.nudgeCount, item.nudgeCount ?? 0),
                            lastNudgedAt: payload.lastNudgedAt,
                            isExpedited: payload.isExpedited === true ? true : item.isExpedited,
                          }
                        : item
                    ),
                  }))
                );
              } else {
                fetchTickets(true);
              }
            } else if (payload?.action === 'CREATE_ITEM') {
              fetchTickets(true);
            }
          } catch (e) {
            console.error('[KDS STOMP] Parse message error:', e);
          }
        });
      };

      client.onConnect = (frame) => {
        if (prevOnConnect) prevOnConnect(frame);
        subscribeOrders();
        // Rule 03: Bắt buộc gọi REST sync ngay khi STOMP kết nối lại để không bỏ sót đơn lúc mất mạng
        fetchTickets(true);
      };

      const handleOnline = () => {
        fetchTickets(true);
      };
      window.addEventListener('online', handleOnline);

      if (client.connected) {
        subscribeOrders();
      } else if (!client.active) {
        client.activate();
      }

      intervalId = setInterval(() => {
        fetchTickets(true);
      }, 10000);

      return () => {
        window.removeEventListener('online', handleOnline);
        window.removeEventListener('beforeunload', handleBeforeUnload);
        document.removeEventListener('visibilitychange', handleVisibilityChange);
        if (intervalId) clearInterval(intervalId);
        if (client) {
          client.onConnect = prevOnConnect ?? (() => {});
        }
        stompSub?.unsubscribe();
      };
    }
    return () => {
      window.removeEventListener('beforeunload', handleBeforeUnload);
      document.removeEventListener('visibilitychange', handleVisibilityChange);
      if (intervalId) clearInterval(intervalId);
      if (client) {
        client.onConnect = prevOnConnect ?? (() => {});
      }
      stompSub?.unsubscribe();
    };
  }, [fetchTickets]);

  // Thuật toán gom món thành mẻ (Batch Cooking) — đọc chung tickets từ useKdsStore
  const batches: Batch[] = React.useMemo(() => buildKdsBatches(tickets), [tickets]);

  // Hoàn tất 1 dòng món trong ticket kèm Hoàn tác 5s
  const handleCompleteItem = (ticketId: string, itemId: string, dishName: string) => {
    const requestId = crypto.randomUUID();
    const { timeoutId } = scheduleItemCompletion({
      ticketId,
      itemId,
      dishName,
      requestId,
      currentTickets: tickets,
      pendingUndoTimeout: undoTimeoutRef.current,
      readPending: readPendingComplete,
      writePending: writePendingComplete,
      flushPending: flushPendingCompleteKeepalive,
      setTickets,
      setUndoToast,
      updateItemStatus: (tId, iId, status, reqId) =>
        kdsService.updateItemStatus(tId, iId, status, reqId),
      onTicketAutoCompleted: (completedId) => {
        setSelectedTicketId((curr) => (curr === completedId ? null : curr));
      },
      onSyncError: (err, snapshot) => {
        console.error('Lỗi khi đồng bộ món sang READY:', err);
        setTickets(snapshot);
        setError((err as Error).message || 'Không thể hoàn tất món');
      },
    });
    undoTimeoutRef.current = timeoutId;
  };

  // Hoàn tất 1 ticket kèm Hoàn tác 5s
  const handleCompleteTicket = (ticketId: string) => {
    const requestId = crypto.randomUUID();
    const { timeoutId } = scheduleTicketCompletion({
      ticketId,
      requestId,
      currentTickets: tickets,
      pendingUndoTimeout: undoTimeoutRef.current,
      readPending: readPendingComplete,
      writePending: writePendingComplete,
      flushPending: flushPendingCompleteKeepalive,
      setTickets,
      setUndoToast,
      updateTicketStatus: (id, status, reqId) => kdsService.updateTicketStatus(id, status, reqId),
      onSyncSuccess: (completedId) => {
        setSelectedTicketId((curr) => (curr === completedId ? null : curr));
      },
      onSyncError: (err, snapshot) => {
        console.error('Lỗi khi đồng bộ ticket sang READY:', err);
        setTickets(snapshot);
        setError((err as Error).message || 'Không thể hoàn tất ticket');
      },
    });
    undoTimeoutRef.current = timeoutId;
  };

  // Báo sự cố 1 món (K4 REJECTED) kèm lý do bắt buộc 5-200 ký tự
  const handleReportIncident = async (ticketId: string, itemId: string, reason: string) => {
    const updatedTicket = await kdsService.updateItemStatus(
      ticketId,
      itemId,
      'REJECTED',
      crypto.randomUUID(),
      reason
    );
    setTickets((prev) => prev.map((t) => (t.id === updatedTicket.id ? updatedTicket : t)));
  };

  // Hoàn tất 1 mẻ kèm Hoàn tác 5s
  const handleCompleteBatch = (batchId: string) => {
    if (completingBatchId === batchId) return;
    if (undoToast?.targetType === 'batch' && undoToast.targetId === batchId) return;
    const batch = batches.find((b) => b.id === batchId);
    if (!batch) return;
    const currentPending = readPendingComplete();
    if (
      currentPending?.targetType === 'batch' &&
      currentPending.itemIds.length === batch.itemIds.length &&
      batch.itemIds.every((id) => currentPending.itemIds.includes(id))
    ) {
      return;
    }

    const snapshot = structuredClone(tickets);
    const affectedItemIds = new Set(batch.itemIds);
    const requestId = crypto.randomUUID();

    // Optimistic Update
    setTickets((prev) =>
      prev.map((t) => {
        const nextItems = t.items.map((i) =>
          affectedItemIds.has(i.id) ? { ...i, status: 'READY' as const } : i
        );
        return {
          ...t,
          items: nextItems,
          status: deriveTicketStatus(nextItems),
        };
      })
    );

    if (undoTimeoutRef.current) {
      clearTimeout(undoTimeoutRef.current);
      if (isLiveMode) {
        flushPendingCompleteKeepalive();
      }
    }

    if (isLiveMode) {
      writePendingComplete({ targetType: 'batch', itemIds: batch.itemIds, requestId });
    }

    setUndoToast({
      id: requestId,
      message: `Đã hoàn tất mẻ ${batch.dishName} (${batch.totalQuantity} phần)`,
      targetType: 'batch',
      targetId: batchId,
      snapshot,
    });

    undoTimeoutRef.current = setTimeout(async () => {
      if (!isLiveMode) {
        setUndoToast(null);
        return;
      }

      const stillPending = readPendingComplete();
      setUndoToast(null);
      if (!stillPending || stillPending.requestId !== requestId) return;
      writePendingComplete(null);

      setCompletingBatchId(batchId);
      try {
        const updatedTickets = await kdsService.completeBatch(batch.itemIds, requestId);
        const updatedById = new Map(updatedTickets.map((t) => [t.id, t]));
        setTickets((prev) => prev.map((t) => updatedById.get(t.id) ?? t));
      } catch (err) {
        console.error('Lỗi khi hoàn tất mẻ nấu:', err);
        setTickets(snapshot);
        setError((err as Error).message || 'Không thể hoàn tất mẻ nấu');
      } finally {
        setCompletingBatchId(null);
      }
    }, 5000);
  };

  // Xử lý xác nhận cảnh báo hủy/sửa
  const handleConfirmAlert = async (alertId: string) => {
    try {
      const { ticket } = await kdsService.acknowledgeOrderChange(alertId);
      setTickets((prev) => prev.map((t) => (t.id === ticket.id ? ticket : t)));
      setAlerts((prev) => prev.filter((a) => a.id !== alertId));
      setActiveAlertId(null);
    } catch (err) {
      console.error(err);
    }
  };

  const handleDeferAlert = (alertId: string) => {
    kdsService.deferOrderChange(alertId);
    setActiveAlertId(null);
  };

  // Nút bấm Hoàn tác
  const handleUndo = React.useCallback(() => {
    if (undoTimeoutRef.current) clearTimeout(undoTimeoutRef.current);
    writePendingComplete(null);
    if (undoToast) {
      setTickets(undoToast.snapshot);
      setUndoToast(null);
    }
    toast.dismiss('kds-undo-toast');
  }, [undoToast]);

  // Đồng bộ KDS Undo Toast sang GlobalToaster nền kem sáng thống nhất
  React.useEffect(() => {
    if (!undoToast) {
      toast.dismiss('kds-undo-toast');
      return;
    }
    toast.info(undoToast.message, {
      id: 'kds-undo-toast',
      duration: 5000,
      action: {
        label: 'Hoàn tác (5s)',
        onClick: handleUndo,
      },
    });
  }, [undoToast, handleUndo]);

  // Lọc các ticket còn việc cần làm (chưa bưng xong hết) và sắp xếp: dị ứng lên đầu, quá hạn/gần SLA lên trước
  const activeTickets = React.useMemo(() => {
    return sortKdsTickets(filterActiveTickets(tickets));
  }, [tickets]);

  React.useEffect(() => {
    const timer = setInterval(() => setAlertsNow(Date.now()), 30000);
    return () => clearInterval(timer);
  }, []);

  const pendingAlert = alerts.find((a) => a.id === activeAlertId) || null;

  // Cảnh báo tự nhận diện từ dữ liệu thật: phiếu quá SLA, dị ứng, hủy món,
  // món hết/sắp hết, nguyên liệu chạm ngưỡng tối thiểu.
  const kdsAlerts = React.useMemo(
    () =>
      buildKdsAlerts({
        tickets: activeTickets,
        stockItems,
        ingredients,
        orderChanges: alerts,
        now: alertsNow,
      }),
    [activeTickets, stockItems, ingredients, alerts, alertsNow]
  );

  return (
    <div className="min-h-screen bg-ops-bg text-ops-ink flex flex-col font-sans select-none">
      {/* Top Header */}
      <header className="h-16 px-6 bg-white border-b border-ops-border flex items-center justify-between shadow-xs sticky top-0 z-40">
        <div className="flex items-center gap-4">
          <h1 className="text-xl font-black text-ops-brand tracking-tight">KDS BẾP TRUNG TÂM</h1>
          <span className="text-xs bg-ops-border text-ops-ink px-2.5 py-1 rounded-full font-bold">
            {activeTickets.length} ticket đang chờ
          </span>

          {/* Nút Chuông cảnh báo */}
          <button
            type="button"
            onClick={() => setShowAlerts(true)}
            className="relative min-h-[48px] h-12 px-3 rounded-lg border border-ops-border bg-white hover:bg-neutral-100 text-[#2B2118] flex items-center gap-1.5 text-xs font-bold transition-colors"
            aria-label={`Cảnh báo bếp, ${kdsAlerts.length} cảnh báo`}
          >
            <Bell className="h-4 w-4" />
            <span>Cảnh báo</span>
            {kdsAlerts.length > 0 && (
              <span className="absolute -top-1.5 -right-1.5 min-w-[20px] h-5 px-1 rounded-full bg-danger-600 text-white text-[11px] font-black flex items-center justify-center">
                {kdsAlerts.length}
              </span>
            )}
          </button>

          {/* Đường vào K1 Kho bếp */}
          <Link
            href="/kds/stock?from=/kds"
            className="min-h-[48px] h-12 px-3.5 rounded-lg border border-ops-border bg-white hover:bg-neutral-100 text-[#2B2118] flex items-center gap-1.5 text-xs font-bold transition-colors"
          >
            <span>Kho</span>
          </Link>

          {/* Đường vào A7 Hết món */}
          <Link
            href="/kds/sold-out"
            className="min-h-[48px] h-12 px-3 rounded-lg border border-ops-border bg-white hover:bg-neutral-100 text-[#2B2118] flex items-center gap-1.5 text-xs font-bold transition-colors"
          >
            <span>Hết món</span>
          </Link>

          {/* Đường vào A9 Ghi hủy */}
          <Link
            href="/kds/waste"
            className="min-h-[48px] h-12 px-3 rounded-lg border border-ops-border bg-white hover:bg-neutral-100 text-[#2B2118] flex items-center gap-1.5 text-xs font-bold transition-colors"
          >
            <span>Ghi hủy</span>
          </Link>
        </div>

        {/* View Toggle */}
        <div className="flex items-center bg-ops-bg p-1 rounded-lg border border-ops-border text-sm">
          <button
            type="button"
            onClick={() => setViewMode('ticket')}
            className={`px-4 py-1.5 rounded-md font-bold transition-all ${
              viewMode === 'ticket' ? 'bg-white shadow-xs text-ops-brand' : 'text-ops-muted hover:text-ops-ink'
            }`}
          >
            Theo ticket
          </button>
          <button
            type="button"
            onClick={() => setViewMode('batch')}
            className={`px-4 py-1.5 rounded-md font-bold transition-all ${
              viewMode === 'batch' ? 'bg-white shadow-xs text-ops-brand' : 'text-ops-muted hover:text-ops-ink'
            }`}
          >
            Theo mẻ nấu ({batches.length})
          </button>
        </div>
      </header>

      {/* Main Content Area */}
      <main className="flex-1 p-6 max-w-7xl mx-auto w-full">
        {loading ? (
          <div className="h-64 flex flex-col items-center justify-center gap-3 text-ops-muted">
            <RefreshCw className="h-8 w-8 animate-spin text-ops-brand" />
            <p className="text-sm font-semibold">Đang nạp dữ liệu đơn bếp...</p>
          </div>
        ) : error ? (
          <div className="bg-red-50 border border-red-200 text-red-800 p-6 rounded-lg text-center max-w-md mx-auto my-12">
            <AlertCircle className="h-10 w-10 text-red-600 mx-auto mb-2" />
            <h2 className="font-bold text-lg mb-1">Đã xảy ra sự cố</h2>
            <p className="text-sm mb-4">{error}</p>
            <button
              onClick={() => fetchTickets()}
              className="px-4 py-2 bg-ops-brand text-white font-bold rounded-lg text-sm"
            >
              Thử lại
            </button>
          </div>
        ) : activeTickets.length === 0 ? (
          <div className="h-64 flex flex-col items-center justify-center text-ops-muted border-2 border-dashed border-ops-border rounded-xl">
            <p className="text-lg font-bold">Bếp đang trống!</p>
            <p className="text-sm">Hiện tại không có đơn gọi món nào cần chế biến.</p>
          </div>
        ) : viewMode === 'ticket' ? (
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-6">
            {activeTickets.map((ticket) => {
              const hasAlert = alerts.some((a) => a.ticketId === ticket.id && !a.acknowledged);
              return (
                <KdsTicketCard
                  key={ticket.id}
                  ticket={ticket}
                  hasPendingAlert={hasAlert}
                  onViewAlert={(tId) => {
                    const alert = alerts.find((a) => a.ticketId === tId && !a.acknowledged);
                    if (alert) setActiveAlertId(alert.id);
                  }}
                  onSelect={(t) => setSelectedTicketId(t.id)}
                  onComplete={handleCompleteTicket}
                  onCompleteItem={handleCompleteItem}
                />
              );
            })}
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-6">
            {batches.map((batch) => (
              <KdsBatchCard
                key={batch.id}
                batch={batch}
                isCompleting={
                  completingBatchId === batch.id ||
                  (undoToast?.targetType === 'batch' && undoToast.targetId === batch.id)
                }
                onComplete={handleCompleteBatch}
              />
            ))}
          </div>
        )}
      </main>

      {/* A5 Ticket Detail Drawer */}
      <TicketDetailDrawer
        ticket={tickets.find((t) => t.id === selectedTicketId) || null}
        open={Boolean(selectedTicketId)}
        hasPendingAlert={alerts.some((a) => a.ticketId === selectedTicketId && !a.acknowledged)}
        onClose={() => setSelectedTicketId(null)}
        onComplete={(ticketId) => {
          handleCompleteTicket(ticketId);
          setSelectedTicketId(null);
        }}
        onReportIncident={handleReportIncident}
      />

      {/* Danh sách cảnh báo bếp tự nhận diện từ dữ liệu thật */}
      {showAlerts && (
        <div
          className="fixed inset-0 z-50 bg-black/40 flex items-start justify-center p-4 overflow-y-auto"
          role="dialog"
          aria-modal="true"
          aria-label="Danh sách cảnh báo bếp"
          onClick={() => setShowAlerts(false)}
        >
          <div
            className="bg-white rounded-xl shadow-xl w-full max-w-2xl my-8"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between px-5 py-4 border-b border-ops-border">
              <h2 className="text-base font-black text-ops-ink">
                Cảnh báo bếp ({kdsAlerts.length})
              </h2>
              <button
                type="button"
                onClick={() => setShowAlerts(false)}
                className="min-h-[48px] min-w-[48px] rounded-lg border border-ops-border hover:bg-neutral-100 flex items-center justify-center"
                aria-label="Đóng danh sách cảnh báo"
              >
                <X className="h-5 w-5" />
              </button>
            </div>
            {kdsAlerts.length === 0 ? (
              <p className="px-5 py-8 text-sm text-ops-muted text-center">
                Hiện không có cảnh báo: không phiếu quá thời gian phục vụ, không món
                hết/sắp hết, nguyên liệu chưa chạm ngưỡng tối thiểu.
              </p>
            ) : (
              <ul className="divide-y divide-ops-border max-h-[70vh] overflow-y-auto">
                {kdsAlerts.map((alert) => (
                  <li key={alert.id} className="px-5 py-3.5 flex items-start gap-3">
                    <span
                      className={`shrink-0 mt-0.5 px-2 py-0.5 rounded text-[11px] font-black border ${
                        alert.priority === 1
                          ? 'bg-[#FDEAE6] text-[#D14B3A] border-[#FBE3DE]'
                          : 'bg-[#FDF3D7] text-[#9A6B12] border-[#D9A441]'
                      }`}
                    >
                      {KDS_ALERT_PRIORITY_LABEL[alert.priority]}
                    </span>
                    <div className="min-w-0">
                      <p className="text-sm font-bold text-ops-ink">{alert.title}</p>
                      <p className="text-xs text-ops-muted mt-0.5">{alert.detail}</p>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </div>
      )}

      {/* A6 Order Change Alert Modal */}
      <OrderChangeAlert
        alert={pendingAlert}
        open={Boolean(pendingAlert)}
        onConfirm={handleConfirmAlert}
        onDefer={handleDeferAlert}
      />
    </div>
  );
}
