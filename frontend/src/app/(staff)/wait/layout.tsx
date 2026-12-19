'use client';

import * as React from 'react';
import type { Client } from '@stomp/stompjs';
import StaffLayout from '@/components/staff/StaffLayout';
import { WAITER_QUICK_ACTIONS } from '@/components/staff/QuickActions';
import { WaiterAlertsInbox } from '@/components/waiter/WaiterAlertsInbox';
import { useWaiterStore } from '@/stores/useWaiterStore';
import { useAuthStore } from '@/stores/useAuthStore';
import { createStaffStompClient } from '@/lib/stomp';
import {
  formatWaiterRealtimeAlert,
  type WaiterRealtimeAlertPayload,
} from '@/lib/waiterRealtimeAlerts';

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export default function WaitLayout({ children }: { children: React.ReactNode }) {
  const syncFromBackend = useWaiterStore((s) => s.syncFromBackend);
  const tables = useWaiterStore((s) => s.tables);
  const showToast = useWaiterStore((s) => s.showToast);
  const pushRealtimeAlert = useWaiterStore((s) => s.pushRealtimeAlert);
  const accessToken = useAuthStore((s) => s.staffToken);

  const [stompConnected, setStompConnected] = React.useState(false);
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

  const tableUuidList = React.useMemo(
    () =>
      Object.keys(tables)
        .filter((id) => UUID_REGEX.test(id))
        .sort(),
    [tables],
  );
  const tableUuidKey = tableUuidList.join(',');

  // Duy trì STOMP Realtime + Reconnect REST Sync xuyên suốt cho toàn bộ /wait/*
  React.useEffect(() => {
    if (!accessToken) return;
    let isActive = true;
    let alertSub: { unsubscribe: () => void } | null = null;
    let posTablesSub: { unsubscribe: () => void } | null = null;
    let kdsOrdersSub: { unsubscribe: () => void } | null = null;
    const tableOrderSubs = tableOrderSubsRef.current;

    // Kéo dữ liệu mới nhất ngay khi vào /wait/*
    void syncFromBackend();

    const client = createStaffStompClient(accessToken);
    stompClientRef.current = client;

    client.onConnect = () => {
      if (!isActive) {
        client.deactivate();
        return;
      }
      setStompConnected(true);
      // Luật Reconnect REST Sync: đồng bộ lại toàn bộ khi kết nối / kết nối lại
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
            pushRealtimeAlert(
              payload.action || payload.type || 'WAITER_ALERT',
              formatted.toastMessage
            );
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

      kdsOrdersSub?.unsubscribe();
      kdsOrdersSub = client.subscribe('/topic/kds/orders', () => {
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
      kdsOrdersSub?.unsubscribe();
      kdsOrdersSub = null;
      tableOrderSubs.forEach((sub) => sub.unsubscribe());
      tableOrderSubs.clear();
      stompClientRef.current = null;
      client.deactivate();
    };
  }, [accessToken, pushRealtimeAlert, scheduleSync, showToast, syncFromBackend]);

  // Đăng ký /topic/table/{tableId}/orders để nhận cập nhật món từ KDS realtime (WAITING -> READY)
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
        const sub = client.subscribe(`/topic/table/${id}/orders`, (message) => {
          try {
            const evt = JSON.parse(message.body) as { status?: string; type?: string };
            if (evt.status?.toUpperCase() === 'READY') {
              const tableName = useWaiterStore.getState().tables[id]?.name || 'Bàn';
              showToast(`Bếp vừa xong món cho ${tableName} — Sẵn sàng lên món!`);
            }
          } catch {
            // Ignore malformed frame
          }
          scheduleSync();
        });
        subs.set(id, sub);
      }
    });
  }, [stompConnected, tableUuidKey, scheduleSync]);

  return (
    <StaffLayout homeHref="/wait" quickActions={WAITER_QUICK_ACTIONS}>
      <WaiterAlertsInbox />
      {children}
    </StaffLayout>
  );
}
