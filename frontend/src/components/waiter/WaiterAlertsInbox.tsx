'use client';

import * as React from 'react';
import {
  Bell,
  Check,
  CheckCheck,
  CheckCircle2,
  ChefHat,
  CreditCard,
  AlertTriangle,
  ShieldAlert,
  Trash2,
  X,
} from 'lucide-react';
import {
  useWaiterStore,
  type WaiterRealtimeAlertItem,
} from '@/stores/useWaiterStore';
import { cn } from '@/lib/utils';

interface AlertStyleMeta {
  label: string;
  badgeClass: string;
  iconBgClass: string;
  Icon: React.ComponentType<{ className?: string }>;
}

function resolveAlertMeta(item: WaiterRealtimeAlertItem): AlertStyleMeta {
  const type = item.eventType.toUpperCase();
  const msg = item.message;

  if (type === 'NEGATIVE_REVIEW_ALERT' || msg.includes('🚨')) {
    return {
      label: 'Đánh giá xấu',
      badgeClass: 'bg-red-100 text-red-700 border-red-200',
      iconBgClass: 'bg-red-50 text-red-600',
      Icon: ShieldAlert,
    };
  }
  if (type === 'CUSTOMER_REQUEST_PAYMENT' || msg.includes('💳')) {
    return {
      label: 'Thanh toán',
      badgeClass: 'bg-emerald-100 text-emerald-800 border-emerald-200',
      iconBgClass: 'bg-emerald-50 text-emerald-700',
      Icon: CreditCard,
    };
  }
  if (type === 'WAITER_NUDGE_ALERT' || msg.includes('⚠️')) {
    return {
      label: 'Giục bếp',
      badgeClass: 'bg-amber-100 text-amber-800 border-amber-200',
      iconBgClass: 'bg-amber-50 text-amber-700',
      Icon: AlertTriangle,
    };
  }
  return {
    label: 'Gọi hỗ trợ',
    badgeClass: 'bg-[#8C1D2C]/10 text-[#8C1D2C] border-[#8C1D2C]/20',
    iconBgClass: 'bg-[#8C1D2C]/10 text-[#8C1D2C]',
    Icon: Bell,
  };
}

function formatAlertTime(iso: string): string {
  try {
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) return '';
    return date.toLocaleTimeString('vi-VN', {
      hour: '2-digit',
      minute: '2-digit',
    });
  } catch {
    return '';
  }
}

function stripLeadingEmoji(text: string): string {
  return text.replace(/^[\s✅❌🚨⚠️⚡💳🔔•-]+/, '').trim() || text;
}

/**
 * Hòm thư thông báo realtime cho Nhân viên Phục vụ (/wait/*).
 * Đọc trực tiếp từ useWaiterStore.realtimeAlerts (đã lưu bền vững trong sessionStorage).
 */
export function WaiterAlertsInbox() {
  const realtimeAlerts = useWaiterStore((s) => s.realtimeAlerts);
  const tables = useWaiterStore((s) => s.tables);
  const confirmItemServed = useWaiterStore((s) => s.confirmItemServed);
  const servingItemIds = useWaiterStore((s) => s.servingItemIds);
  const markAllRealtimeAlertsRead = useWaiterStore(
    (s) => s.markAllRealtimeAlertsRead
  );
  const dismissRealtimeAlert = useWaiterStore((s) => s.dismissRealtimeAlert);
  const clearAllRealtimeAlerts = useWaiterStore(
    (s) => s.clearAllRealtimeAlerts
  );

  const [open, setOpen] = React.useState(false);
  const [mounted, setMounted] = React.useState(false);

  React.useEffect(() => {
    setMounted(true);
  }, []);

  React.useEffect(() => {
    if (!open) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [open]);

  const alerts = mounted ? realtimeAlerts : [];
  // Tự động đồng bộ danh sách món READY từ bếp — biến mất ngay khi Waiter xác nhận lên món (SERVED)
  const readyDishes = React.useMemo(() => {
    if (!mounted) return [];
    return Object.values(tables).flatMap((table) =>
      table.confirmedItems
        .filter((item) => item.status === 'ready')
        .map((item) => ({
          ...item,
          tableName: table.name,
          tableGeneralNote: table.generalNote,
        }))
    );
  }, [mounted, tables]);

  const unreadCount = alerts.filter((a) => !a.read).length;
  const totalBadgeCount = unreadCount + readyDishes.length;

  const handleToggle = () => {
    setOpen((prev) => !prev);
  };

  return (
    <>
      {/* Nút chuông mở hòm thư thông báo */}
      <button
        type="button"
        onClick={handleToggle}
        aria-label={
          totalBadgeCount > 0
            ? `Mở hòm thư thông báo (${totalBadgeCount} chờ xử lý)`
            : 'Mở hòm thư thông báo'
        }
        aria-expanded={open}
        aria-haspopup="dialog"
        className={cn(
          'fixed top-3 right-3 md:top-4 md:right-5 z-50 flex h-11 w-11 items-center justify-center rounded-full border bg-white shadow-md transition-all cursor-pointer active:scale-95',
          totalBadgeCount > 0
            ? 'border-[#8C1D2C]/40 text-[#8C1D2C] hover:bg-[#8C1D2C]/5'
            : 'border-[#E9E4DC] text-[#2B2118] hover:bg-neutral-50'
        )}
        title="Hòm thư thông báo & Món sẵn sàng lên bàn"
      >
        <Bell className="h-5 w-5" />
        {totalBadgeCount > 0 ? (
          <>
            <span
              className="absolute -top-1 -right-1 flex h-5 min-w-5 items-center justify-center rounded-full bg-[#8C1D2C] px-1 text-[11px] font-bold text-white shadow-xs"
              aria-hidden="true"
            >
              {totalBadgeCount > 9 ? '9+' : totalBadgeCount}
            </span>
            <span
              className="absolute -top-1 -right-1 h-5 w-5 rounded-full bg-[#8C1D2C]/50 animate-ping pointer-events-none"
              aria-hidden="true"
            />
          </>
        ) : null}
      </button>

      {/* Ngăn kéo / Popover danh sách thông báo */}
      {open ? (
        <div className="fixed inset-0 z-50 flex justify-end">
          {/* Backdrop */}
          <div
            className="fixed inset-0 bg-black/30 backdrop-blur-[2px]"
            onClick={() => setOpen(false)}
            aria-hidden="true"
          />

          {/* Panel */}
          <section
            role="dialog"
            aria-modal="true"
            aria-label="Hòm thư thông báo phục vụ"
            className="relative z-10 flex h-full w-full max-w-md flex-col bg-white shadow-2xl border-l border-[#E9E4DC]"
          >
            {/* Header */}
            <div className="flex items-center justify-between gap-2 border-b border-[#E9E4DC] px-4 py-3.5 bg-[#FAF8F5]">
              <div className="flex items-center gap-2">
                <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-[#8C1D2C]/10 text-[#8C1D2C]">
                  <Bell className="h-4 w-4" />
                </div>
                <div>
                  <h2 className="text-sm font-bold text-[#141210] leading-tight">
                    Hòm thư thông báo
                  </h2>
                  <p className="text-[11px] text-[#7A6A58]">
                    {readyDishes.length > 0 || alerts.length > 0
                      ? `${readyDishes.length} món chờ lên bàn • ${alerts.length} thông báo`
                      : 'Tự động lưu 20 yêu cầu gần nhất'}
                  </p>
                </div>
              </div>

              <button
                type="button"
                onClick={() => setOpen(false)}
                aria-label="Đóng hòm thư thông báo"
                className="flex h-9 w-9 items-center justify-center rounded-lg text-[#7A6A58] hover:bg-neutral-100 hover:text-[#141210] transition-colors cursor-pointer"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            {/* Action bar */}
            {alerts.length > 0 ? (
              <div className="flex items-center justify-between gap-2 border-b border-[#E9E4DC] px-4 py-2 bg-white">
                <button
                  type="button"
                  onClick={markAllRealtimeAlertsRead}
                  disabled={unreadCount === 0}
                  className="inline-flex items-center gap-1.5 rounded-md px-2.5 py-1.5 text-xs font-semibold text-[#8C1D2C] hover:bg-[#8C1D2C]/5 disabled:opacity-40 disabled:pointer-events-none transition-colors cursor-pointer"
                >
                  <CheckCheck className="h-3.5 w-3.5" />
                  <span>Đánh dấu đã đọc hết</span>
                </button>
                <button
                  type="button"
                  onClick={clearAllRealtimeAlerts}
                  className="inline-flex items-center gap-1.5 rounded-md px-2.5 py-1.5 text-xs font-semibold text-[#7A6A58] hover:bg-red-50 hover:text-red-600 transition-colors cursor-pointer"
                >
                  <Trash2 className="h-3.5 w-3.5" />
                  <span>Xóa tất cả</span>
                </button>
              </div>
            ) : null}

            {/* List */}
            <div className="flex-1 overflow-y-auto p-3 space-y-3 bg-[#F6F4F0]/50">
              {/* Khu vực 1: Món bếp vừa làm xong (READY) — tự biến mất khi xác nhận lên món */}
              {readyDishes.length > 0 && (
                <div className="space-y-2">
                  <div className="flex items-center justify-between px-1">
                    <span className="inline-flex items-center gap-1.5 text-[11px] font-extrabold uppercase tracking-wider text-emerald-800">
                      <ChefHat className="h-3.5 w-3.5 text-emerald-700" />
                      <span>Món sẵn sàng lên bàn ({readyDishes.length})</span>
                    </span>
                  </div>
                  {readyDishes.map((dish) => (
                    <div
                      key={dish.id}
                      className="rounded-xl border border-emerald-200 bg-white p-3 shadow-xs space-y-2"
                    >
                      <div className="flex items-start justify-between gap-2">
                        <div className="min-w-0">
                          <span className="inline-block rounded bg-emerald-50 px-2 py-0.5 text-[11px] font-bold text-emerald-800">
                            {dish.tableName}
                          </span>
                          <p className="mt-1 text-xs font-bold text-[#141210]">
                            {dish.qty}× {dish.name}
                          </p>
                          {dish.allergyNote ? (
                            <p className="mt-1 text-[10px] font-bold text-rose-700 bg-rose-50 border border-rose-200 rounded px-1.5 py-0.5">
                              Dị ứng: {dish.allergyNote}
                            </p>
                          ) : null}
                          {dish.note ? (
                            <p className="mt-1 text-[10px] text-amber-800 bg-amber-50 border border-amber-200 rounded px-1.5 py-0.5">
                              Ghi chú: {dish.note}
                            </p>
                          ) : null}
                          {dish.tableGeneralNote ? (
                            <p className="mt-1 text-[10px] font-semibold text-amber-900 bg-amber-50/70 border border-amber-200/80 rounded px-1.5 py-0.5">
                              Lưu ý bàn: {dish.tableGeneralNote}
                            </p>
                          ) : null}
                        </div>
                      </div>
                      <button
                        type="button"
                        disabled={Boolean(servingItemIds[dish.id])}
                        onClick={() => void confirmItemServed(dish.tableId, dish.id)}
                        className="w-full min-h-9 rounded-lg bg-emerald-600 hover:bg-emerald-700 disabled:opacity-50 text-white text-xs font-bold inline-flex items-center justify-center gap-1.5 cursor-pointer transition-colors"
                      >
                        <CheckCircle2 className="h-3.5 w-3.5" />
                        <span>
                          {servingItemIds[dish.id] ? 'Đang cập nhật...' : 'Xác nhận lên món'}
                        </span>
                      </button>
                    </div>
                  ))}
                </div>
              )}

              {/* Khu vực 2: Yêu cầu hỗ trợ / Thông báo khác */}
              {alerts.length === 0 && readyDishes.length === 0 ? (
                <div className="flex flex-col items-center justify-center py-16 px-4 text-center">
                  <div className="mb-3 flex h-12 w-12 items-center justify-center rounded-full bg-[#E9E4DC]/60 text-[#7A6A58]">
                    <Bell className="h-5 w-5" />
                  </div>
                  <p className="text-sm font-semibold text-[#2B2118]">
                    Chưa có yêu cầu hỗ trợ nào
                  </p>
                  <p className="mt-1 text-xs text-[#7A6A58] max-w-[260px]">
                    Khi khách gọi nhân viên, giục bếp hoặc yêu cầu thanh toán,
                    thông báo sẽ được lưu tại đây.
                  </p>
                </div>
              ) : (
                alerts.map((item) => {
                  const meta = resolveAlertMeta(item);
                  const Icon = meta.Icon;
                  const timeLabel = formatAlertTime(item.receivedAt);

                  return (
                    <article
                      key={item.id}
                      className={cn(
                        'relative flex items-start gap-3 rounded-xl border p-3 transition-colors',
                        item.read
                          ? 'border-[#E9E4DC] bg-white/80'
                          : 'border-[#8C1D2C]/30 bg-white shadow-xs'
                      )}
                    >
                      <div
                        className={cn(
                          'mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-lg',
                          meta.iconBgClass
                        )}
                      >
                        <Icon className="h-4 w-4" />
                      </div>

                      <div className="min-w-0 flex-1">
                        <div className="flex items-center gap-2 flex-wrap">
                          <span
                            className={cn(
                              'inline-flex items-center rounded-full border px-2 py-0.5 text-[10px] font-bold',
                              meta.badgeClass
                            )}
                          >
                            {meta.label}
                          </span>
                          {timeLabel ? (
                            <span className="text-[11px] font-medium text-[#7A6A58]">
                              {timeLabel}
                            </span>
                          ) : null}
                          {!item.read ? (
                            <span
                              className="h-2 w-2 rounded-full bg-[#8C1D2C]"
                              title="Chưa đọc"
                            />
                          ) : null}
                        </div>

                        <p className="mt-1.5 text-sm font-medium text-[#141210] break-words leading-snug">
                          {stripLeadingEmoji(item.message)}
                        </p>
                      </div>

                      <button
                        type="button"
                        onClick={() => dismissRealtimeAlert(item.id)}
                        aria-label="Đánh dấu đã xử lý và xóa thông báo"
                        title="Đã xử lý"
                        className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-[#E9E4DC] bg-white text-[#7A6A58] hover:border-emerald-300 hover:bg-emerald-50 hover:text-emerald-700 transition-colors cursor-pointer"
                      >
                        <Check className="h-4 w-4" />
                      </button>
                    </article>
                  );
                })
              )}
            </div>
          </section>
        </div>
      ) : null}
    </>
  );
}
