'use client';

import * as React from 'react';
import { useSearchParams } from 'next/navigation';
import { useWaiterStore } from '@/stores/useWaiterStore';
import { useAuthStore } from '@/stores/useAuthStore';
import { createStaffStompClient } from '@/lib/stomp';
import {
  formatWaiterRealtimeAlert,
  type WaiterRealtimeAlertPayload,
} from '@/lib/waiterRealtimeAlerts';
import { WaiterBottomNav } from '@/components/waiter/WaiterBottomNav';
import { WaiterFloorPlan } from '@/components/waiter/WaiterFloorPlan';
import { WaiterOrderView } from '@/components/waiter/WaiterOrderView';
import { WaiterOrderTracking } from '@/components/waiter/WaiterOrderTracking';
import { WaiterSendKitchenModal } from '@/components/waiter/WaiterSendKitchenModal';
import { WaiterTransferModal } from '@/components/waiter/WaiterTransferModal';
import { WaiterToast } from '@/components/waiter/WaiterToast';
import { WaiterTab } from '@/types/waiter';
import { BellRing, CheckCheck, Trash2, X } from 'lucide-react';
import type { Client } from '@stomp/stompjs';

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function WaiterMainContent() {
  const activeTab = useWaiterStore((s) => s.activeTab);
  const setActiveTab = useWaiterStore((s) => s.setActiveTab);
  const setSelectedTable = useWaiterStore((s) => s.setSelectedTable);
  const syncFromBackend = useWaiterStore((s) => s.syncFromBackend);
  const tables = useWaiterStore((s) => s.tables);
  const showToast = useWaiterStore((s) => s.showToast);
  const realtimeAlerts = useWaiterStore((s) => s.realtimeAlerts);
  const pushRealtimeAlert = useWaiterStore((s) => s.pushRealtimeAlert);
  const markAllRealtimeAlertsRead = useWaiterStore((s) => s.markAllRealtimeAlertsRead);
  const dismissRealtimeAlert = useWaiterStore((s) => s.dismissRealtimeAlert);
  const clearAllRealtimeAlerts = useWaiterStore((s) => s.clearAllRealtimeAlerts);
  const accessToken = useAuthStore((s) => s.staffToken);

  const [isAlertsOpen, setIsAlertsOpen] = React.useState(false);
  const [stompConnected, setStompConnected] = React.useState(false);
  const unreadAlertsCount = realtimeAlerts.filter((a) => !a.read).length;

  const stompClientRef = React.useRef<Client | null>(null);
  const syncTimerRef = React.useRef<ReturnType<typeof setTimeout> | null>(null);
  const tableOrderSubsRef = React.useRef<Map<string, { unsubscribe: () => void }>>(new Map());

  const scheduleSync = React.useCallback(() => {
    if (syncTimerRef.current) {
      clearTimeout(syncTimerRef.current);
    }
    syncTimerRef.current = setTimeout(() => {
      syncTimerRef.current = null;
      void syncFromBackend();
    }, 200);
  }, [syncFromBackend]);

  const searchParams = useSearchParams();

  // Danh sách UUID bàn hiện có để tự động đăng ký nhận cập nhật trạng thái món từ KDS
  const tableUuidList = React.useMemo(
    () =>
      Object.keys(tables)
        .filter((id) => UUID_REGEX.test(id))
        .sort(),
    [tables]
  );
  const tableUuidKey = tableUuidList.join(',');

  // AC-09 + Realtime Floor/Orders Sync: lắng nghe /topic/waiter/alerts & /topic/pos/tables
  React.useEffect(() => {
    if (!accessToken) return;
    let isActive = true;
    let alertSub: { unsubscribe: () => void } | null = null;
    let posTablesSub: { unsubscribe: () => void } | null = null;
    const tableOrderSubs = tableOrderSubsRef.current;
    const client = createStaffStompClient(accessToken);
    stompClientRef.current = client;

    client.onConnect = () => {
      if (!isActive) {
        client.deactivate();
        return;
      }
      setStompConnected(true);
      // Luật Reconnect REST Sync: kéo dữ liệu mới nhất ngay khi kết nối / kết nối lại
      void syncFromBackend();

      alertSub?.unsubscribe();
      alertSub = client.subscribe('/topic/waiter/alerts', (message) => {
        if (!isActive) return;
        try {
          const payload = JSON.parse(message.body) as WaiterRealtimeAlertPayload;
          const formatted = formatWaiterRealtimeAlert(payload);
          if (formatted) {
            if (typeof navigator !== 'undefined' && 'vibrate' in navigator) {
              try {
                navigator.vibrate(formatted.vibrationPattern);
              } catch {
                // Ignore unsupported devices
              }
            }
            pushRealtimeAlert(payload.type ?? 'WAITER_ALERT', formatted.toastMessage);
            showToast(formatted.toastMessage);
            if (payload.type === 'CUSTOMER_REQUEST_PAYMENT') {
              scheduleSync();
            }
          }
        } catch {
          // Ignore malformed frame
        }
      });

      posTablesSub?.unsubscribe();
      posTablesSub = client.subscribe('/topic/pos/tables', () => {
        if (!isActive) return;
        scheduleSync();
      });
    };

    client.onWebSocketClose = () => {
      if (isActive) {
        setStompConnected(false);
      }
    };

    client.activate();
    return () => {
      isActive = false;
      setStompConnected(false);
      if (syncTimerRef.current) {
        clearTimeout(syncTimerRef.current);
        syncTimerRef.current = null;
      }
      alertSub?.unsubscribe();
      alertSub = null;
      posTablesSub?.unsubscribe();
      posTablesSub = null;
      tableOrderSubs.forEach((sub) => sub.unsubscribe());
      tableOrderSubs.clear();
      stompClientRef.current = null;
      client.deactivate();
    };
  }, [accessToken, pushRealtimeAlert, scheduleSync, showToast, syncFromBackend]);

  // Đăng ký /topic/table/{tableId}/orders cho các bàn thật để nhận sự kiện KDS hoàn tất món (WAITING -> READY) không cần F5
  React.useEffect(() => {
    const client = stompClientRef.current;
    if (!stompConnected || !client || !client.connected) return;

    const currentIds = new Set(tableUuidKey ? tableUuidKey.split(',') : []);
    const subs = tableOrderSubsRef.current;

    subs.forEach((sub, id) => {
      if (!currentIds.has(id)) {
        sub.unsubscribe();
        subs.delete(id);
      }
    });

    currentIds.forEach((id) => {
      if (!subs.has(id)) {
        const sub = client.subscribe(`/topic/table/${id}/orders`, () => {
          scheduleSync();
        });
        subs.set(id, sub);
      }
    });
  }, [stompConnected, tableUuidKey, scheduleSync]);

  // Sync initial URL query params if any
  React.useEffect(() => {
    const tabParam = searchParams.get('tab');
    if (tabParam === 'floor' || tabParam === 'order' || tabParam === 'tracking') {
      setActiveTab(tabParam as WaiterTab);
    }
    const tableParam = searchParams.get('table');
    if (tableParam) {
      setSelectedTable(tableParam);
    }
  }, [searchParams, setActiveTab, setSelectedTable]);

  return (
    <div className="flex min-h-screen flex-col bg-ops-bg text-ink antialiased">
      {/* Main Work Area */}
      <main className="w-full flex-1 max-w-[1720px] mx-auto px-3.5 sm:px-6 py-4 sm:py-6 pb-28 lg:pb-12">
        {/* Hộp thư thông báo Realtime từ khách hàng (giữ lại sau F5) */}
        <div className="mb-3 flex flex-col items-end">
          <button
            type="button"
            onClick={() => {
              const nextOpen = !isAlertsOpen;
              setIsAlertsOpen(nextOpen);
              if (nextOpen && unreadAlertsCount > 0) {
                markAllRealtimeAlertsRead();
              }
            }}
            className={`inline-flex items-center gap-2 rounded-full border px-3.5 py-2 text-xs font-bold shadow-xs transition-colors ${
              unreadAlertsCount > 0
                ? 'border-amber-300 bg-amber-50 text-amber-900 hover:bg-amber-100'
                : 'border-sand-300 bg-[#FFFDF9] text-ink hover:bg-sand-100'
            }`}
          >
            <BellRing className={`h-4 w-4 ${unreadAlertsCount > 0 ? 'text-amber-700 animate-bounce' : 'text-muted'}`} />
            <span>Thông báo từ khách</span>
            {realtimeAlerts.length > 0 ? (
              <span
                className={`inline-flex min-w-[20px] items-center justify-center rounded-full px-1.5 py-0.5 text-[11px] font-extrabold ${
                  unreadAlertsCount > 0
                    ? 'bg-red-600 text-white'
                    : 'bg-sand-200 text-ink'
                }`}
              >
                {unreadAlertsCount > 0 ? unreadAlertsCount : realtimeAlerts.length}
              </span>
            ) : null}
          </button>

          {isAlertsOpen ? (
            <div className="mt-2 w-full max-w-md rounded-2xl border border-sand-300 bg-[#FFFDF9] p-3.5 shadow-[0_14px_34px_rgba(44,24,16,0.14)]">
              <div className="mb-2.5 flex items-center justify-between border-b border-sand-200 pb-2">
                <span className="text-xs font-extrabold uppercase tracking-wider text-ink">
                  Lịch sử yêu cầu khách ({realtimeAlerts.length})
                </span>
                <div className="flex items-center gap-2">
                  {realtimeAlerts.length > 0 ? (
                    <>
                      <button
                        type="button"
                        onClick={markAllRealtimeAlertsRead}
                        className="inline-flex items-center gap-1 rounded-md px-2 py-1 text-[11px] font-semibold text-sage-700 hover:bg-sage-50"
                      >
                        <CheckCheck className="h-3.5 w-3.5" />
                        <span>Đã đọc</span>
                      </button>
                      <button
                        type="button"
                        onClick={clearAllRealtimeAlerts}
                        className="inline-flex items-center gap-1 rounded-md px-2 py-1 text-[11px] font-semibold text-red-700 hover:bg-red-50"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                        <span>Xóa hết</span>
                      </button>
                    </>
                  ) : null}
                </div>
              </div>

              {realtimeAlerts.length === 0 ? (
                <p className="py-4 text-center text-xs text-muted">
                  Chưa có thông báo mới từ khách hàng trong phiên làm việc này.
                </p>
              ) : (
                <ul className="max-h-64 space-y-2 overflow-y-auto pr-1">
                  {realtimeAlerts.map((alert) => {
                    const isRed = alert.eventType === 'NEGATIVE_REVIEW_ALERT' || alert.message.includes('🚨');
                    return (
                      <li
                        key={alert.id}
                        className={`flex items-start justify-between gap-2 rounded-xl border p-2.5 text-xs ${
                          isRed
                            ? 'border-red-200 bg-red-50/70 text-red-950'
                            : 'border-sand-200 bg-white text-ink'
                        }`}
                      >
                        <div className="min-w-0 flex-1">
                          <p className="font-semibold leading-snug">{alert.message}</p>
                          <p className="mt-1 text-[11px] text-muted">{alert.receivedAt}</p>
                        </div>
                        <button
                          type="button"
                          onClick={() => dismissRealtimeAlert(alert.id)}
                          className="shrink-0 rounded p-1 text-muted hover:bg-sand-100 hover:text-ink"
                          aria-label="Xóa thông báo"
                        >
                          <X className="h-3.5 w-3.5" />
                        </button>
                      </li>
                    );
                  })}
                </ul>
              )}
            </div>
          ) : null}
        </div>

        {activeTab === 'floor' ? <WaiterFloorPlan /> : null}
        {activeTab === 'order' ? <WaiterOrderView /> : null}
        {activeTab === 'tracking' ? <WaiterOrderTracking /> : null}
      </main>

      {/* Mobile Bottom Navigation */}
      <WaiterBottomNav />

      {/* Modals & Overlay Services */}
      <WaiterSendKitchenModal />
      <WaiterTransferModal />
      <WaiterToast />
    </div>
  );
}

export default function WaiterPage() {
  return (
    <React.Suspense
      fallback={
        <div className="flex min-h-screen items-center justify-center bg-ops-bg text-xs font-semibold text-ops-muted">
          Đang tải giao diện Waiter Floor Ops...
        </div>
      }
    >
      <WaiterMainContent />
    </React.Suspense>
  );
}
