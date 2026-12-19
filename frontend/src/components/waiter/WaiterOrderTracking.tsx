'use client';

import * as React from 'react';
import { useRouter } from 'next/navigation';
import {
  Volume2,
  VolumeX,
  Clock,
  CheckCircle2,
  AlertTriangle,
  Flame,
  ArrowLeft,
  ShieldAlert,
} from 'lucide-react';
import { useWaiterStore } from '@/stores/useWaiterStore';
import { WaiterOrderItem } from '@/types/waiter';
import { cn } from '@/lib/utils';

export function WaiterOrderTracking() {
  const router = useRouter();
  const tables = useWaiterStore((s) => s.tables);
  const setSelectedTable = useWaiterStore((s) => s.setSelectedTable);
  const trackingTableFilter = useWaiterStore((s) => s.trackingTableFilter);
  const setTrackingTableFilter = useWaiterStore((s) => s.setTrackingTableFilter);
  const allergyAlerts = useWaiterStore((s) => s.allergyAlerts);
  const isSoundAlertEnabled = useWaiterStore((s) => s.isSoundAlertEnabled);
  const toggleSoundAlert = useWaiterStore((s) => s.toggleSoundAlert);
  const confirmItemServed = useWaiterStore((s) => s.confirmItemServed);
  const servingItemIds = useWaiterStore((s) => s.servingItemIds);
  const syncFromBackend = useWaiterStore((s) => s.syncFromBackend);
  const pingKitchenItem = useWaiterStore((s) => s.pingKitchenItem);
  const setActiveTab = useWaiterStore((s) => s.setActiveTab);
  const showToast = useWaiterStore((s) => s.showToast);

  React.useEffect(() => {
    void syncFromBackend();
    const timer = setInterval(() => {
      void syncFromBackend();
    }, 8000);
    return () => clearInterval(timer);
  }, [syncFromBackend]);

  const tableList = React.useMemo(() => Object.values(tables), [tables]);

  // Aggregate all items across tables or for a specific filtered table
  const filteredDishes = React.useMemo(() => {
    const list: WaiterOrderItem[] = [];
    tableList.forEach((table) => {
      // If a specific table is filtered, only include that table
      if (trackingTableFilter !== 'all' && table.id !== trackingTableFilter) {
        return;
      }
      table.confirmedItems.forEach((item) => {
        list.push(item);
      });
    });
    return list;
  }, [tableList, trackingTableFilter]);

  // 4 Kanban Columns chuẩn mô hình KDS V3 (WAITING, READY, SERVED, DELAYED/REJECTED)
  const pendingItems = filteredDishes.filter((d) => d.status === 'sent' || d.status === 'pending' || d.status === 'cooking');
  const readyItems = filteredDishes.filter((d) => d.status === 'ready');
  const servedItems = filteredDishes.filter((d) => d.status === 'served');
  const delayedOrRejectedItems = filteredDishes.filter((d) => d.status === 'delayed' || d.status === 'rejected');

  // Filter allergy alerts by tracking table filter
  const filteredAllergies = React.useMemo(() => {
    if (trackingTableFilter === 'all') return allergyAlerts;
    return allergyAlerts.filter((a) => a.tableId === trackingTableFilter);
  }, [allergyAlerts, trackingTableFilter]);

  const handleSelectTableFilter = (tableIdOrAll: string) => {
    setTrackingTableFilter(tableIdOrAll);
    if (tableIdOrAll !== 'all') {
      setSelectedTable(tableIdOrAll);
      showToast(`Đồng bộ tiến độ món cho Bàn ${tableIdOrAll}`);
    } else {
      showToast('Hiển thị tiến độ món của tất cả các bàn');
    }
  };

  return (
    <div className="flex flex-col gap-5 w-full">
      {/* Top Header: Title, Sound & Refresh */}
      <div className="flex flex-wrap items-center justify-between gap-3 bg-white p-4 rounded-xl border border-ops-border shadow-xs">
        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={() => {
              setActiveTab('floor');
              router.push('/wait/tables');
            }}
            className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-ops-border bg-ops-bg hover:bg-white text-xs font-semibold text-ink transition-colors"
          >
            <ArrowLeft className="h-4 w-4 text-ops-brand" />
            <span>Sơ đồ bàn</span>
          </button>

          <div className="flex flex-col">
            <div className="flex items-center gap-2">
              <span className="text-base sm:text-lg font-black text-ink">
                Tiến Độ Chế Biến & Điều Phối Lên Món
              </span>
              <span className="text-[11px] font-bold px-2 py-0.5 rounded-full bg-emerald-50 text-emerald-700 border border-emerald-200">
                Trực tiếp
              </span>
            </div>
            <span className="text-[11px] text-ops-muted">
              Giám sát trực tiếp các trạm Bếp 1, Bếp 2 & Quầy Bar
            </span>
          </div>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => {
              const enabled = toggleSoundAlert();
              showToast(enabled ? 'Đã bật âm thanh cảnh báo KDS' : 'Đã tắt âm báo');
            }}
            className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-ops-border bg-white hover:bg-ops-bg text-xs font-semibold text-ink transition-colors shadow-xs"
          >
            {isSoundAlertEnabled ? (
              <>
                <Volume2 className="h-4 w-4 text-ops-brand" />
                <span>Âm báo: Bật</span>
              </>
            ) : (
              <>
                <VolumeX className="h-4 w-4 text-ops-muted" />
                <span>Âm báo: Tắt</span>
              </>
            )}
          </button>
        </div>
      </div>

      {/* TABLE FILTER PILLS (Crucial for Table Switching!) */}
      <div className="flex items-center gap-2 overflow-x-auto pb-1 bg-white p-3 rounded-xl border border-ops-border shadow-xs no-scrollbar">
        <span className="text-xs font-bold text-ops-muted uppercase tracking-wider whitespace-nowrap pl-1">
          Lọc theo bàn:
        </span>

        <button
          type="button"
          onClick={() => handleSelectTableFilter('all')}
          className={cn(
            'px-3.5 py-1.5 rounded-lg text-xs font-semibold transition-all whitespace-nowrap shadow-xs',
            trackingTableFilter === 'all'
              ? 'bg-ops-brand text-white'
              : 'bg-ops-bg text-ops-muted hover:bg-sand-200 hover:text-ink'
          )}
        >
          Tất cả các bàn
        </button>

        {tableList.map((t) => {
          const isFilterActive = trackingTableFilter === t.id;
          const dishCount = t.confirmedItems.length;
          return (
            <button
              key={t.id}
              type="button"
              onClick={() => handleSelectTableFilter(t.id)}
              className={cn(
                'px-3.5 py-1.5 rounded-lg text-xs font-semibold transition-all whitespace-nowrap flex items-center gap-1.5 shadow-xs',
                isFilterActive
                  ? 'bg-ops-brand text-white'
                  : 'bg-ops-bg text-ops-muted hover:bg-sand-200 hover:text-ink'
              )}
            >
              <span>{t.name}</span>
              <span
                className={cn(
                  'text-[10px] px-1.5 py-0.2 rounded-full font-bold',
                  isFilterActive ? 'bg-white/20 text-white' : 'bg-sand-200 text-ops-muted'
                )}
              >
                {dishCount}
              </span>
            </button>
          );
        })}
      </div>

      {/* GHI CHÚ CHUNG CỦA BÀN (VD: "mang cà phê lên trước", "phở ít hành") */}
      {(() => {
        const tablesWithGeneralNotes = Object.values(tables).filter((t) => {
          if (!t.generalNote || !t.generalNote.trim()) return false;
          if (trackingTableFilter !== 'all' && t.id !== trackingTableFilter) return false;
          return t.status === 'serving' || t.status === 'billing';
        });
        if (tablesWithGeneralNotes.length === 0) return null;
        return (
          <div className="rounded-xl border border-amber-200 bg-amber-50/90 p-3.5 shadow-2xs space-y-2">
            <div className="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-amber-900">
              <AlertTriangle className="h-4 w-4 text-amber-700 shrink-0" />
              <span>Ghi chú chung từ bàn ({tablesWithGeneralNotes.length})</span>
            </div>
            <div className="flex flex-wrap gap-2">
              {tablesWithGeneralNotes.map((t) => (
                <div
                  key={t.id}
                  className="inline-flex items-baseline gap-1.5 rounded-lg bg-white border border-amber-200 px-3 py-1.5 text-xs text-amber-950 shadow-2xs"
                >
                  <span className="font-extrabold text-ops-brand shrink-0">{t.name}:</span>
                  <span className="font-medium">{t.generalNote}</span>
                </div>
              ))}
            </div>
          </div>
        );
      })()}

      {/* 4 KANBAN COLUMNS */}
      <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-4 gap-4 w-full">
        {/* COLUMN 1: CHỜ TIẾP NHẬN */}
        <div className="flex flex-col gap-3 rounded-xl bg-ops-bg p-3.5 border border-ops-border">
          <div className="flex items-center justify-between border-b border-ops-border/70 pb-2">
            <div className="flex items-center gap-2">
              <span className="h-2.5 w-2.5 rounded-full bg-sand-400" />
              <h4 className="text-xs font-bold uppercase tracking-wider text-ink">Chờ tiếp nhận</h4>
            </div>
            <span className="text-[11px] font-bold px-2 py-0.5 rounded-full bg-white text-ops-muted border border-ops-border">
              {pendingItems.length} món
            </span>
          </div>

          <div className="flex flex-col gap-2.5 min-h-[140px]">
            {pendingItems.length === 0 ? (
              <div className="p-4 text-center text-xs text-ops-muted bg-white/60 rounded-lg border border-dashed border-ops-border">
                Không có món nào chờ tiếp nhận.
              </div>
            ) : (
              pendingItems.map((item) => (
                <div
                  key={item.id}
                  className="p-3 bg-white rounded-xl border border-ops-border shadow-xs flex flex-col gap-2 text-left"
                >
                  <div className="flex items-start justify-between">
                    <span className="px-2 py-0.5 rounded bg-ops-brand-light text-ops-brand text-[11px] font-bold">
                      {tables[item.tableId]?.name || `Bàn ${item.tableId}`}
                    </span>
                    <span className="text-[11px] text-ops-muted flex items-center gap-1">
                      <Clock className="h-3 w-3" />
                      {item.waitMinutes || 1}p
                    </span>
                  </div>
                  <div className="flex flex-col leading-tight">
                    <span className="text-xs font-bold text-ink">
                      {item.qty}x {item.name}
                    </span>
                    <span className="text-[11px] text-ops-muted mt-0.5">{item.station}</span>
                    {item.allergyNote ? (
                      <span className="text-[10px] font-bold text-rose-800 bg-rose-50 border border-rose-200 px-1.5 py-1 rounded mt-1">
                        Dị ứng: {item.allergyNote}
                      </span>
                    ) : null}
                    {item.note ? (
                      <span className="text-[10px] text-amber-800 bg-amber-50 border border-amber-200 px-1.5 py-1 rounded mt-1">
                        Ghi chú: {item.note}
                      </span>
                    ) : null}
                    {tables[item.tableId]?.generalNote ? (
                      <span className="text-[10px] font-semibold text-amber-900 bg-amber-50/80 border border-amber-200/80 px-1.5 py-1 rounded mt-1">
                        Lưu ý bàn: {tables[item.tableId]?.generalNote}
                      </span>
                    ) : null}
                  </div>
                </div>
              ))
            )}
          </div>
        </div>

        {/* COLUMN 2: ĐÃ PHỤC VỤ (SERVED) */}
        <div className="flex flex-col gap-3 rounded-xl bg-ops-bg p-3.5 border border-ops-border">
          <div className="flex items-center justify-between border-b border-ops-border/70 pb-2">
            <div className="flex items-center gap-2">
              <span className="h-2.5 w-2.5 rounded-full bg-sky-500" />
              <h4 className="text-xs font-bold uppercase tracking-wider text-ink">Đã phục vụ</h4>
            </div>
            <span className="text-[11px] font-bold px-2 py-0.5 rounded-full bg-sky-100 text-sky-800 border border-sky-200">
              {servedItems.length} món
            </span>
          </div>

          <div className="flex flex-col gap-2.5 min-h-[140px]">
            {servedItems.length === 0 ? (
              <div className="p-4 text-center text-xs text-ops-muted bg-white/60 rounded-lg border border-dashed border-ops-border">
                Chưa có món nào đã phục vụ.
              </div>
            ) : (
              servedItems.map((item) => (
                <div
                  key={item.id}
                  className="p-3 bg-white rounded-xl border border-sky-200/80 shadow-xs flex flex-col gap-2 text-left"
                >
                  <div className="flex items-start justify-between">
                    <span className="px-2 py-0.5 rounded bg-sky-50 text-sky-800 text-[11px] font-bold">
                      {tables[item.tableId]?.name || `Bàn ${item.tableId}`}
                    </span>
                    <span className="text-[11px] text-sky-700 font-semibold flex items-center gap-1">
                      <CheckCircle2 className="h-3.5 w-3.5" />
                      Đã giao
                    </span>
                  </div>
                  <div className="flex flex-col leading-tight">
                    <span className="text-xs font-bold text-ink">
                      {item.qty}x {item.name}
                    </span>
                    <span className="text-[11px] text-ops-muted mt-0.5">
                      {item.orderCode ? `${item.orderCode} • ` : ''}{item.station}
                    </span>
                    {item.allergyNote ? (
                      <span className="text-[10px] font-bold text-rose-800 bg-rose-50 border border-rose-200 px-1.5 py-1 rounded mt-1">
                        Dị ứng: {item.allergyNote}
                      </span>
                    ) : null}
                    {item.note ? (
                      <span className="text-[10px] text-amber-800 bg-amber-50 border border-amber-200 px-1.5 py-1 rounded mt-1">
                        Ghi chú: {item.note}
                      </span>
                    ) : null}
                  </div>
                </div>
              ))
            )}
          </div>
        </div>

        {/* COLUMN 3: SẴN SÀNG LÊN MÓN */}
        <div className="flex flex-col gap-3 rounded-xl bg-ops-bg p-3.5 border border-ops-border">
          <div className="flex items-center justify-between border-b border-ops-border/70 pb-2">
            <div className="flex items-center gap-2">
              <span className="h-2.5 w-2.5 rounded-full bg-emerald-500" />
              <h4 className="text-xs font-bold uppercase tracking-wider text-ink">Sẵn sàng lên món</h4>
            </div>
            <span className="text-[11px] font-bold px-2 py-0.5 rounded-full bg-emerald-100 text-emerald-800 border border-emerald-200">
              {readyItems.length} món
            </span>
          </div>

          <div className="flex flex-col gap-2.5 min-h-[140px]">
            {readyItems.length === 0 ? (
              <div className="p-4 text-center text-xs text-ops-muted bg-white/60 rounded-lg border border-dashed border-ops-border">
                Chưa có món nào sẵn sàng để lên bàn.
              </div>
            ) : (
              readyItems.map((item) => (
                <div
                  key={item.id}
                  className="p-3 bg-white rounded-xl border border-emerald-300 shadow-xs flex flex-col gap-2 text-left"
                >
                  <div className="flex items-start justify-between">
                    <span className="px-2 py-0.5 rounded bg-emerald-50 text-emerald-800 text-[11px] font-bold">
                      {tables[item.tableId]?.name || `Bàn ${item.tableId}`}
                    </span>
                    <span className="text-[11px] text-emerald-700 font-bold flex items-center gap-1">
                      <CheckCircle2 className="h-3.5 w-3.5" />
                      Xong {item.waitMinutes || 2}p trước
                    </span>
                  </div>
                  <div className="flex flex-col leading-tight">
                    <span className="text-xs font-bold text-ink">
                      {item.qty}x {item.name}
                    </span>
                    <span className="text-[11px] text-ops-muted mt-0.5">{item.station}</span>
                    {item.allergyNote ? (
                      <span className="text-[10px] font-bold text-rose-800 bg-rose-50 border border-rose-200 px-1.5 py-1 rounded mt-1">
                        Dị ứng: {item.allergyNote}
                      </span>
                    ) : null}
                    {item.note ? (
                      <span className="text-[10px] text-amber-800 bg-amber-50 border border-amber-200 px-1.5 py-1 rounded mt-1">
                        Ghi chú: {item.note}
                      </span>
                    ) : null}
                    {tables[item.tableId]?.generalNote ? (
                      <span className="text-[10px] font-semibold text-amber-900 bg-amber-50/80 border border-amber-200/80 px-1.5 py-1 rounded mt-1">
                        Lưu ý bàn: {tables[item.tableId]?.generalNote}
                      </span>
                    ) : null}
                  </div>
                  <div className="pt-2 border-t border-ops-border/50">
                    <button
                      type="button"
                      disabled={Boolean(servingItemIds[item.id])}
                      onClick={() => {
                        void confirmItemServed(item.tableId, item.id);
                      }}
                      className="w-full py-1.5 px-3 rounded-lg bg-emerald-600 hover:bg-emerald-700 disabled:opacity-50 disabled:cursor-not-allowed text-white text-xs font-bold flex items-center justify-center gap-1.5 shadow-xs transition-colors"
                    >
                      <CheckCircle2 className="h-4 w-4" />
                      <span>{servingItemIds[item.id] ? 'Đang cập nhật...' : 'Xác nhận lên món'}</span>
                    </button>
                  </div>
                </div>
              ))
            )}
          </div>
        </div>

        {/* COLUMN 4: QUÁ HẠN SLA / BẾP TỪ CHỐI */}
        <div className="flex flex-col gap-3 rounded-xl bg-ops-bg p-3.5 border border-ops-border">
          <div className="flex items-center justify-between border-b border-ops-border/70 pb-2">
            <div className="flex items-center gap-2">
              <span className="h-2.5 w-2.5 rounded-full bg-ops-alert animate-ping" />
              <h4 className="text-xs font-bold uppercase tracking-wider text-ops-alert">Trễ SLA / Từ chối</h4>
            </div>
            <span className="text-[11px] font-bold px-2 py-0.5 rounded-full bg-rose-100 text-ops-alert border border-rose-200">
              {delayedOrRejectedItems.length} món
            </span>
          </div>

          <div className="flex flex-col gap-2.5 min-h-[140px]">
            {delayedOrRejectedItems.length === 0 ? (
              <div className="p-4 text-center text-xs text-ops-muted bg-white/60 rounded-lg border border-dashed border-ops-border">
                Không có món nào bị trễ SLA hoặc từ chối.
              </div>
            ) : (
              delayedOrRejectedItems.map((item) => {
                const isRejected = item.status === 'rejected';
                const tableName = tables[item.tableId]?.name || `Bàn ${item.tableId}`;
                return (
                  <div
                    key={item.id}
                    className={cn(
                      'p-3 bg-white rounded-xl shadow-xs flex flex-col gap-2 text-left border',
                      isRejected ? 'border-neutral-300' : 'border-rose-300'
                    )}
                  >
                    <div className="flex items-start justify-between">
                      <span className="px-2 py-0.5 rounded bg-rose-50 text-ops-alert text-[11px] font-bold">
                        {tableName}
                      </span>
                      <span
                        className={cn(
                          'text-[11px] font-bold flex items-center gap-1',
                          isRejected ? 'text-neutral-700' : 'text-ops-alert'
                        )}
                      >
                        <AlertTriangle className="h-3.5 w-3.5" />
                        {isRejected ? 'Bếp từ chối' : `Trễ ${item.waitMinutes || 20}p`}
                      </span>
                    </div>
                    <div className="flex flex-col leading-tight">
                      <span className="text-xs font-bold text-ink">
                        {item.qty}x {item.name}
                      </span>
                      <span className="text-[11px] text-ops-muted mt-0.5">{item.station}</span>
                      {item.allergyNote ? (
                        <span className="text-[10px] font-bold text-rose-800 bg-rose-50 border border-rose-200 px-1.5 py-1 rounded mt-1">
                          Dị ứng: {item.allergyNote}
                        </span>
                      ) : null}
                      {item.note ? (
                        <span className="text-[10px] text-amber-800 bg-amber-50 border border-amber-200 px-1.5 py-1 rounded mt-1">
                          Ghi chú: {item.note}
                        </span>
                      ) : null}
                      {isRejected ? (
                        <span className="text-[10px] text-neutral-700 bg-neutral-100 px-1.5 py-0.5 rounded font-semibold mt-1">
                          Món bị bếp từ chối — cần thông báo khách
                        </span>
                      ) : (
                        <span className="text-[10px] text-ops-alert font-semibold mt-1">
                          ⚠️ Quá hạn thời gian cam kết của trạm
                        </span>
                      )}
                    </div>
                    {!isRejected ? (
                      <div className="pt-2 border-t border-ops-border/50">
                        <button
                          type="button"
                          onClick={() => {
                            pingKitchenItem(item.tableId, item.id);
                            showToast(`⚡ ĐÃ BẮN TÍN HIỆU HỐI BẾP KHẨN CẤP: ${item.name} (${tableName})!`);
                          }}
                          className="w-full py-1.5 px-3 rounded-lg bg-ops-alert hover:bg-rose-700 text-white text-xs font-bold flex items-center justify-center gap-1.5 shadow-xs transition-colors"
                        >
                          <Flame className="h-4 w-4" />
                          <span>Hối bếp khẩn cấp</span>
                        </button>
                      </div>
                    ) : null}
                  </div>
                );
              })
            )}
          </div>
        </div>
      </div>

      {/* ALLERGY & SPECIAL REQUESTS SECTION */}
      <div className="flex flex-col gap-3 bg-white p-4 sm:p-5 rounded-xl border border-ops-border shadow-xs">
        <div className="flex items-center justify-between border-b border-ops-border pb-3">
          <div className="flex items-center gap-2">
            <ShieldAlert className="h-5 w-5 text-ops-alert" />
            <h3 className="text-sm sm:text-base font-bold text-ink">
              Cảnh Báo Dị Ứng & Yêu Cầu Đặc Biệt ({filteredAllergies.length})
            </h3>
          </div>
        </div>

        {filteredAllergies.length === 0 ? (
          <div className="p-4 text-center text-xs text-ops-muted bg-ops-bg rounded-lg">
            Không có lưu ý dị ứng nào cho bàn đang chọn.
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
            {filteredAllergies.map((alert) => (
              <div
                key={alert.id}
                className="p-3.5 rounded-xl border border-ops-border bg-ops-bg/40 flex flex-col justify-between gap-2.5"
              >
                <div className="flex items-start justify-between">
                  <span className="px-2 py-0.5 rounded bg-ops-brand-light text-ops-brand text-xs font-bold">
                    {tables[alert.tableId]?.name || alert.tableId}
                  </span>
                  <span className="text-[11px] text-ops-muted">{alert.time}</span>
                </div>

                <div className="flex flex-col gap-0.5 text-left">
                  <span className="text-xs font-bold text-ink">{alert.title}</span>
                  <p className="text-[11px] text-ops-muted leading-relaxed">{alert.details}</p>
                </div>

                <div className="flex items-center justify-between pt-2 border-t border-ops-border text-[11px]">
                  <span className="text-emerald-700 font-semibold flex items-center gap-1 truncate">
                    <CheckCircle2 className="h-3.5 w-3.5 flex-shrink-0" />
                    <span>{alert.stationRecipient}</span>
                  </span>
                  <button
                    type="button"
                    onClick={() => showToast(`Chi tiết yêu cầu: ${alert.title}`)}
                    className="text-ops-brand font-bold hover:underline ml-2"
                  >
                    Chi tiết
                  </button>
                </div>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}
