'use client';

import * as React from 'react';
import { Bell, CreditCard, Banknote, ArrowRight, X, CheckCheck } from 'lucide-react';
import { usePosStore, computeTablePayable } from '@/stores/usePosStore';
import { formatVND } from '@/lib/utils';

interface PosPaymentAlertsBellProps {
  onOpenTableBill: (tableId: string) => void;
  align?: 'left' | 'right';
}

function formatPaymentMethodLabel(method?: string): { label: string; isCash: boolean } {
  const upper = (method || '').toUpperCase();
  if (upper === 'CASH') return { label: 'Tiền mặt', isCash: true };
  if (upper === 'POS_CARD' || upper === 'CARD') return { label: 'Thẻ POS', isCash: false };
  return { label: 'VietQR', isCash: false };
}

export function PosPaymentAlertsBell({
  onOpenTableBill,
  align = 'left',
}: PosPaymentAlertsBellProps) {
  const paymentAlerts = usePosStore((s) => s.paymentAlerts);
  const tables = usePosStore((s) => s.tables);
  const dismissPaymentAlert = usePosStore((s) => s.dismissPaymentAlert);
  const markAllPaymentAlertsRead = usePosStore((s) => s.markAllPaymentAlertsRead);

  const [open, setOpen] = React.useState(false);
  const containerRef = React.useRef<HTMLDivElement | null>(null);

  React.useEffect(() => {
    if (!open) return;
    const onOutside = (e: MouseEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setOpen(false);
    };
    document.addEventListener('mousedown', onOutside);
    window.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('mousedown', onOutside);
      window.removeEventListener('keydown', onKey);
    };
  }, [open]);

  // Hợp nhất thông báo realtime STOMP với các bàn đang chờ thanh toán (status = LOCKED / BILLING)
  // Tự động ẩn các thông báo mà bàn tương ứng đã thanh toán xong / chuyển sang IDLE hoặc CLEANING
  const combinedItems = React.useMemo(() => {
    const tableById = new Map(tables.map((t) => [t.id, t]));
    const seenTableIds = new Set<string>();
    const list = paymentAlerts
      .filter((a) => {
        const tbl = tableById.get(a.tableId);
        if (!tbl) return true;
        return tbl.status !== 'IDLE' && tbl.status !== 'CLEANING';
      })
      .map((a) => {
        seenTableIds.add(a.tableId);
        return {
          id: a.id,
          tableId: a.tableId,
          tableNumber: a.tableNumber,
          orderCode: a.orderCode,
          paymentMethod: a.paymentMethod,
          finalAmount: a.finalAmount,
          timestamp: a.timestamp,
          read: a.read,
          isRealtime: true,
        };
      });

    for (const t of tables) {
      if (t.status === 'LOCKED' && !seenTableIds.has(t.id)) {
        list.push({
          id: `billing-${t.id}`,
          tableId: t.id,
          tableNumber: t.label,
          orderCode: null,
          paymentMethod: 'CASH',
          finalAmount: computeTablePayable(t),
          timestamp: new Date().toISOString(),
          read: false,
          isRealtime: false,
        });
      }
    }
    return list;
  }, [paymentAlerts, tables]);

  const unreadCount = combinedItems.filter((item) => !item.read).length;

  return (
    <div className="relative" ref={containerRef}>
      <button
        type="button"
        onClick={() => {
          setOpen((prev) => !prev);
          if (!open && unreadCount > 0) {
            markAllPaymentAlertsRead();
          }
        }}
        className="relative inline-flex min-h-11 items-center gap-2 rounded-xl border border-sand-300 bg-white px-3.5 text-xs font-bold text-ink hover:bg-cream cursor-pointer shadow-2xs transition-colors"
        aria-label="Yêu cầu thanh toán từ bàn"
        aria-expanded={open}
      >
        <Bell className={`h-4 w-4 ${unreadCount > 0 ? 'text-ops-brand animate-bounce' : 'text-muted'}`} />
        <span className="hidden sm:inline">Yêu cầu TT</span>
        {combinedItems.length > 0 && (
          <span
            className={`ops-nums inline-flex h-5 min-w-[20px] items-center justify-center rounded-full px-1.5 text-[11px] font-extrabold text-white ${
              unreadCount > 0 ? 'bg-ops-brand' : 'bg-amber-600'
            }`}
          >
            {combinedItems.length}
          </span>
        )}
      </button>

      {open && (
        <div
          className={`absolute top-full mt-2 w-80 sm:w-96 max-w-[calc(100vw-2rem)] rounded-2xl border border-sand-300 bg-white shadow-2xl z-50 overflow-hidden ${
            align === 'right' ? 'right-0' : 'left-0'
          }`}
        >
          <div className="flex items-center justify-between px-4 py-3 border-b border-sand-200 bg-cream/60">
            <div className="flex items-center gap-2">
              <Bell className="h-4 w-4 text-ops-brand" />
              <h3 className="text-xs font-extrabold uppercase tracking-wider text-ink">
                Yêu cầu thanh toán ({combinedItems.length})
              </h3>
            </div>
            {paymentAlerts.length > 0 && (
              <button
                type="button"
                onClick={markAllPaymentAlertsRead}
                className="inline-flex items-center gap-1 text-[11px] font-semibold text-muted hover:text-ink cursor-pointer"
              >
                <CheckCheck className="h-3.5 w-3.5" />
                <span>Đã đọc</span>
              </button>
            )}
          </div>

          <div className="max-h-80 overflow-y-auto divide-y divide-sand-200/80">
            {combinedItems.length === 0 ? (
              <div className="p-6 text-center text-xs text-muted">
                Chưa có bàn nào gửi yêu cầu thanh toán.
              </div>
            ) : (
              combinedItems.map((item) => {
                const methodMeta = formatPaymentMethodLabel(item.paymentMethod);
                return (
                  <div
                    key={item.id}
                    className={`p-3.5 flex flex-col gap-2 ${!item.read ? 'bg-amber-50/50' : 'bg-white'}`}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div className="space-y-0.5 min-w-0">
                        <div className="flex items-center gap-1.5 flex-wrap">
                          <span className="font-extrabold text-sm text-ink">
                            {item.tableNumber}
                          </span>
                          <span
                            className={`inline-flex items-center gap-1 rounded-md px-2 py-0.5 text-[10px] font-bold ${
                              methodMeta.isCash
                                ? 'bg-amber-100 text-amber-900 border border-amber-200'
                                : 'bg-emerald-100 text-emerald-900 border border-emerald-200'
                            }`}
                          >
                            {methodMeta.isCash ? (
                              <Banknote className="h-3 w-3" />
                            ) : (
                              <CreditCard className="h-3 w-3" />
                            )}
                            {methodMeta.label}
                          </span>
                        </div>
                        <p className="ops-nums text-xs font-bold text-ops-brand">
                          Tạm tính: {formatVND(item.finalAmount)}
                        </p>
                      </div>

                      {item.isRealtime && (
                        <button
                          type="button"
                          onClick={() => dismissPaymentAlert(item.id)}
                          className="p-1 rounded-md text-muted hover:bg-sand-100 hover:text-ink cursor-pointer"
                          aria-label="Ẩn thông báo"
                        >
                          <X className="h-3.5 w-3.5" />
                        </button>
                      )}
                    </div>

                    <button
                      type="button"
                      onClick={() => {
                        setOpen(false);
                        onOpenTableBill(item.tableId);
                      }}
                      className="w-full min-h-9 rounded-lg bg-ops-brand hover:bg-ops-brand-dark text-white text-xs font-bold inline-flex items-center justify-center gap-1.5 cursor-pointer transition-colors"
                    >
                      <span>Mở hóa đơn thanh toán</span>
                      <ArrowRight className="h-3.5 w-3.5" />
                    </button>
                  </div>
                );
              })
            )}
          </div>
        </div>
      )}
    </div>
  );
}
