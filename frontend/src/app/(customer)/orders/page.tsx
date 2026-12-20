'use client';

import { useState, useEffect, useCallback, useRef } from 'react';
import { useRouter } from 'next/navigation';
import { useCartStore } from '@/stores/useCartStore';
import { useTableSessionGuard } from '@/lib/useTableSessionGuard';
import { createTableStompClient } from '@/lib/stomp';
import {
  customerMenuService,
  type TableOrderRealtimeEvent,
} from '@/services/customerMenuService';
import { formatVND, generateIdempotencyKey } from '@/lib/utils';
import {
  FALLBACK_DISH_IMAGE,
  triggerHaptic,
} from '@/lib/customer-menu-data';
import { getNudgeEligibility } from '@/lib/nudgeHelpers';
import { CustomerHeader } from '@/components/customer/CustomerHeader';
import { CustomerBottomNav } from '@/components/customer/CustomerBottomNav';
import { CallStaffSheet } from '@/components/customer/CallStaffSheet';
import {
  Check,
  ChefHat,
  Utensils,
  Clock,
  Flame,
  CheckCircle2,
  PlusCircle,
  Headphones,
  Receipt,
  ChevronRight,
  AlertCircle,
  BellRing,
  Loader2,
} from 'lucide-react';

export default function CustomerOrdersTrackingPage() {
  const router = useRouter();
  const [isClientMounted, setIsClientMounted] = useState(false);
  const [isCallStaffOpen, setIsCallStaffOpen] = useState(false);
  const [nowMs, setNowMs] = useState<number>(() => Date.now());
  const [nudgingItemId, setNudgingItemId] = useState<string | null>(null);
  const [nudgeFeedback, setNudgeFeedback] = useState<{
    type: 'success' | 'error';
    message: string;
  } | null>(null);

  useEffect(() => {
    setIsClientMounted(true);
    setNowMs(Date.now());
  }, []);

  const {
    tableId,
    tableNumber,
    tableToken,
    isTableHost,
    pinVerified,
    sessionPin,
    activeOrderId,
    activeOrderCode,
    activeOrderTotal,
    placedBatches,
    setActiveOrderId,
    connectSharedCart,
    syncOrder,
    applyRealtimeOrderItemStatus,
    completeOrderPayment,
    recordItemNudge,
    registerDishImages,
    clearPlacedBatches,
    getTotalItemCount,
    getPlacedSubtotal,
    getPlacedItemCount,
  } = useCartStore();

  const displayTable = tableNumber || 'Bàn chưa chọn';
  const cartCount = getTotalItemCount();
  const placedSubtotal = getPlacedSubtotal();
  const totalOrderedItems = getPlacedItemCount();
  const displayTotalAmount = activeOrderTotal ?? placedSubtotal;

  const allItems = placedBatches.flatMap((b) => b.items);
  const servedItemsCount = allItems
    .filter((i) => i.status === 'SERVED')
    .reduce((sum, i) => sum + i.quantity, 0);

  const isAllServed =
    totalOrderedItems > 0 &&
    allItems.length > 0 &&
    allItems.every((i) => i.status === 'SERVED' || i.status === 'REJECTED');

  const hasWaitingItems = allItems.some((i) => i.status === 'WAITING');

  // Đồng hồ tick mỗi 1 giây phục vụ đếm ngược SLA 15 phút & Cooldown 5 phút (AC-07, AC-08)
  useEffect(() => {
    if (!isClientMounted || !hasWaitingItems) return;
    const tick = setInterval(() => {
      setNowMs(Date.now());
    }, 1000);
    return () => clearInterval(tick);
  }, [isClientMounted, hasWaitingItems]);

  const nudgeIdempotencyKeysRef = useRef<Record<string, string>>({});

  const handleNudgeItem = async (itemId: string) => {
    if (nudgingItemId) return;
    triggerHaptic(20);
    setNudgingItemId(itemId);
    setNudgeFeedback(null);
    // S1: Giữ 1 UUID idempotencyKey cố định cho mỗi lần bấm nhắc tới khi call kết thúc
    const idempotencyKey =
      nudgeIdempotencyKeysRef.current[itemId] || generateIdempotencyKey();
    nudgeIdempotencyKeysRef.current[itemId] = idempotencyKey;
    try {
      const res = await customerMenuService.nudgeOrderItem(itemId, idempotencyKey);
      delete nudgeIdempotencyKeysRef.current[itemId];
      recordItemNudge(itemId, res.nudgeCount, res.lastNudgedAt);
      setNowMs(Date.now());
      setNudgeFeedback({
        type: 'success',
        message: res.message || `Đã gửi thông báo nhắc bếp (lần ${res.nudgeCount}).`,
      });
    } catch (err: unknown) {
      delete nudgeIdempotencyKeysRef.current[itemId];
      const apiErr = err as { message?: string };
      setNudgeFeedback({
        type: 'error',
        message:
          apiErr.message ||
          'Chưa thể nhắc bếp cho món này lúc này. Vui lòng thử lại sau.',
      });
    } finally {
      setNudgingItemId(null);
    }
  };

  const fetchOrderDetails = useCallback(async () => {
    let resolvedOrderId = activeOrderId;
    // Đồng bộ lại currentOrderId từ thông tin bàn để nhận diện tự động nếu bàn vừa được gộp sang đơn chung mới
    if (tableId) {
      try {
        const tableInfo = await customerMenuService.getTableInfo(tableId);
        if (tableInfo?.currentOrderId && tableInfo.currentOrderId !== activeOrderId) {
          resolvedOrderId = tableInfo.currentOrderId;
          setActiveOrderId(tableInfo.currentOrderId);
        }
      } catch {
        // Giữ nguyên activeOrderId hiện tại nếu tạm mất kết nối
      }
    }
    if (!resolvedOrderId) return;
    try {
      const res = await customerMenuService.getOrderDetails(resolvedOrderId);
      if (res) {
        syncOrder(res);
      }
    } catch {
      // Bỏ qua lỗi kết nối tạm thời khi đồng bộ ngầm
    }
  }, [activeOrderId, tableId, setActiveOrderId, syncOrder]);

  // Initial fetch on mount & pre-load dish catalog images
  useEffect(() => {
    customerMenuService
      .getPublicDishes()
      .then((dishes) => {
        if (dishes && dishes.length > 0) {
          registerDishImages(dishes);
        }
      })
      .catch(() => {
        // Bỏ qua lỗi nền khi tải danh mục ảnh phụ
      });

    if (activeOrderId || tableId) {
      fetchOrderDetails();
    }
  }, [activeOrderId, tableId, fetchOrderDetails, registerDishImages]);

  // Đồng bộ ngay khi có thành viên khác trong bàn gửi thêm đợt món mới
  useEffect(() => {
    if (!isClientMounted || !tableId || !tableToken) return;
    if (!isTableHost && !pinVerified) return;
    connectSharedCart(tableId, tableToken, () => {
      fetchOrderDetails();
    });
  }, [
    isClientMounted,
    tableId,
    tableToken,
    isTableHost,
    pinVerified,
    connectSharedCart,
    fetchOrderDetails,
  ]);

  // Slice 1 (UC04): Lắng nghe STOMP /topic/table/{tableId}/orders cập nhật trạng thái món <50ms + Reconnect REST Sync
  useEffect(() => {
    if (!isClientMounted || !tableId || !tableToken || !activeOrderId) return;

    let isSubscribed = true;
    let orderSub: { unsubscribe: () => void } | null = null;
    const client = createTableStompClient(tableToken);

    client.onConnect = async () => {
      if (!isSubscribed) {
        client.deactivate();
        return;
      }
      // Luật thép Reconnect REST Sync (Rule 03): kéo snapshot mới nhất trước khi xử lý frame tiếp theo
      await fetchOrderDetails();
      if (!isSubscribed) return;

      orderSub?.unsubscribe();
      orderSub = client.subscribe(
        `/topic/table/${tableId}/orders`,
        (message) => {
          if (!isSubscribed) return;
          try {
            const payload = JSON.parse(message.body) as TableOrderRealtimeEvent;
            if (payload?.type === 'ORDER_ITEM_STATUS_UPDATED') {
              const outcome = applyRealtimeOrderItemStatus(payload);
              if (!outcome.found && payload.itemId) {
                fetchOrderDetails();
                return;
              }
              if (
                outcome.changed &&
                (outcome.status === 'READY' || outcome.status === 'SERVED')
              ) {
                triggerHaptic(35);
              }
            } else if (
              payload?.type === 'ORDER_PAID' &&
              (!payload.orderId || payload.orderId === activeOrderId)
            ) {
              triggerHaptic(35);
              completeOrderPayment({
                orderId: payload.orderId || activeOrderId,
                orderCode: payload.orderCode || activeOrderCode,
                billCode: payload.billCode ?? null,
                finalAmount:
                  typeof payload.finalAmount === 'number'
                    ? payload.finalAmount
                    : displayTotalAmount,
                paymentMethod: payload.paymentMethod ?? 'VIETQR',
                paidAt: payload.timestamp ?? null,
              });
              router.replace('/payment-success');
            }
          } catch {
            // Bỏ qua frame STOMP không hợp lệ
          }
        }
      );
    };

    const handleStompVisibility = () => {
      if (document.visibilityState === 'hidden') {
        if (client.active) {
          client.deactivate();
        }
      } else if (document.visibilityState === 'visible') {
        fetchOrderDetails();
        if (!client.active) {
          client.activate();
        }
      }
    };

    document.addEventListener('visibilitychange', handleStompVisibility);
    client.activate();

    return () => {
      isSubscribed = false;
      document.removeEventListener('visibilitychange', handleStompVisibility);
      orderSub?.unsubscribe();
      orderSub = null;
      if (client.active) {
        client.deactivate();
      }
    };
  }, [
    isClientMounted,
    tableId,
    tableToken,
    activeOrderId,
    activeOrderCode,
    displayTotalAmount,
    fetchOrderDetails,
    applyRealtimeOrderItemStatus,
    completeOrderPayment,
    router,
  ]);

  // Smart Polling fallback (AC-06 & Rule 04: Chu kỳ 15s, tự ngắt khi 100% SERVED, tạm dừng khi ẩn tab)
  useEffect(() => {
    if (!activeOrderId || isAllServed) return;

    const interval = setInterval(() => {
      if (document.visibilityState === 'visible') {
        fetchOrderDetails();
      }
    }, 15_000);

    const handleVisibilityChange = () => {
      if (document.visibilityState === 'visible' && !isAllServed) {
        fetchOrderDetails();
      }
    };

    document.addEventListener('visibilitychange', handleVisibilityChange);

    return () => {
      clearInterval(interval);
      document.removeEventListener('visibilitychange', handleVisibilityChange);
    };
  }, [activeOrderId, isAllServed, fetchOrderDetails]);

  const progressPercent =
    totalOrderedItems > 0
      ? Math.max(
          25,
          Math.min(100, Math.round((servedItemsCount / totalOrderedItems) * 100))
        )
      : 0;

  const firstBatchTime =
    placedBatches.length > 0
      ? placedBatches[placedBatches.length - 1].submittedAt
      : '--:--';
  const latestBatchTime =
    placedBatches.length > 0 ? placedBatches[0].submittedAt : '--:--';

  useTableSessionGuard(isClientMounted);

  if (!isClientMounted) {
    return (
      <div className="min-h-screen bg-[#fff8f6] text-[#1e1b1a] pb-28">
        <CustomerHeader
          title="Đơn Đã Đặt"
          subtitle="Tiến độ bếp thời gian thực"
          tableNumber="Bàn ăn"
          showBack
        />
        <main className="mx-auto w-full max-w-md px-4 pt-4 space-y-5">
          <div className="rounded-2xl bg-white p-8 text-center shadow-2xs border border-[#dcc1b8]/40 animate-pulse space-y-3">
            <div className="mx-auto h-12 w-12 rounded-full bg-[#f5ecea]" />
            <div className="h-4 w-40 mx-auto rounded bg-[#f5ecea]" />
          </div>
        </main>
        <CustomerBottomNav activeTab="orders" cartCount={0} ordersCount={0} />
      </div>
    );
  }

  return (
    <div className="min-h-screen bg-[#fff8f6] text-[#1e1b1a] pb-28">
      <CustomerHeader
        title="Đơn Đã Đặt"
        subtitle="Tiến độ bếp thời gian thực"
        tableNumber={displayTable}
        sessionPin={sessionPin}
        isHost={isTableHost}
        showBack
        onOpenCallStaff={() => setIsCallStaffOpen(true)}
      />

      <main className="mx-auto w-full max-w-md px-4 pt-4 space-y-5">
        {nudgeFeedback && (
          <div
            role="status"
            className={`flex items-center justify-between gap-2 rounded-xl px-3.5 py-2.5 text-xs font-semibold border shadow-2xs ${
              nudgeFeedback.type === 'success'
                ? 'bg-emerald-50 border-emerald-200 text-emerald-800'
                : 'bg-amber-50 border-amber-200 text-amber-900'
            }`}
          >
            <span className="leading-snug">{nudgeFeedback.message}</span>
            <button
              type="button"
              onClick={() => setNudgeFeedback(null)}
              className="shrink-0 text-[11px] font-bold underline"
            >
              Đóng
            </button>
          </div>
        )}
        {/* Banner cảnh báo dữ liệu cũ chưa đồng bộ từ QR */}
        {!activeOrderId && placedBatches.length > 0 && (
          <div className="flex items-center justify-between gap-2.5 rounded-xl bg-[#fff5e6] p-3 text-xs text-[#663c00] border border-[#ffd599]/60 shadow-2xs">
            <span className="leading-relaxed">
              Bạn đang xem dữ liệu lưu tạm cũ của trình duyệt.
            </span>
            <button
              type="button"
              onClick={() => {
                if (
                  typeof window === 'undefined' ||
                  window.confirm('Xóa dữ liệu đơn lưu tạm cũ trên trình duyệt này?')
                ) {
                  clearPlacedBatches();
                }
              }}
              className="shrink-0 min-h-[44px] rounded-full bg-[#d97706] hover:bg-[#b45309] px-3.5 py-2 font-bold text-white active:scale-95 transition-all text-xs"
            >
              Xóa dữ liệu cũ
            </button>
          </div>
        )}

        {placedBatches.length === 0 ? (
          <div className="rounded-2xl bg-white p-8 text-center shadow-2xs border border-[#dcc1b8]/40 space-y-3">
            <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-full bg-[#f5ecea] text-[#9a401c]">
              <ChefHat className="h-6 w-6" />
            </div>
            <p className="font-display text-base font-bold text-[#1e1b1a]">
              Chưa có món nào được gửi xuống bếp
            </p>
            <p className="text-xs leading-relaxed text-[#56423c]">
              Quý khách vui lòng chọn món từ Thực đơn, sau đó mở Giỏ hàng và bấm{' '}
              <strong>&ldquo;Gửi Bếp Thực Hiện&rdquo;</strong> để theo dõi tiến
              độ chế biến tại đây.
            </p>
            <div className="flex flex-col gap-2 pt-2">
              <button
                type="button"
                onClick={() => router.push('/order')}
                className="min-h-[44px] w-full rounded-full bg-[#9a401c] py-2.5 text-xs font-bold text-white shadow-xs active:scale-95 transition-transform"
              >
                Chọn món trên Thực đơn
              </button>
              {cartCount > 0 && (
                <button
                  type="button"
                  onClick={() => router.push('/cart')}
                  className="min-h-[44px] w-full rounded-full bg-[#ffdbcf] py-2.5 text-xs font-bold text-[#380d00] active:scale-95 transition-transform"
                >
                  Mở Giỏ hàng ({cartCount} món chờ gửi bếp)
                </button>
              )}
            </div>
          </div>
        ) : (
          <>
            {/* Status Overview Card & 4-Step Progress Timeline */}
            <div className="relative overflow-hidden rounded-2xl bg-[#fbf2f0] p-4 shadow-2xs border border-[#dcc1b8]/40">
              <div className="flex items-start justify-between gap-2 mb-3">
                <div className="min-w-0">
                  <div className="flex items-center gap-1.5 flex-wrap">
                    <span className="h-2 w-2 shrink-0 rounded-full bg-[#006b2c]" />
                    <span className="truncate font-display text-base font-bold text-[#1e1b1a]">
                      Đang phục vụ {displayTable}
                    </span>
                    {activeOrderCode && (
                      <span className="ops-nums rounded-md bg-[#efe6e4] px-1.5 py-0.5 text-[10px] font-mono font-bold text-[#56423c]">
                        {activeOrderCode}
                      </span>
                    )}
                  </div>
                  <p className="mt-0.5 text-xs text-[#56423c]">
                    Gửi lượt đầu lúc {firstBatchTime} · {totalOrderedItems} phần
                    đã gọi
                  </p>
                </div>
                <div className="flex shrink-0 items-center gap-1 whitespace-nowrap rounded-full bg-[#006b2c]/10 px-2.5 py-1 text-[#006b2c]">
                  <Utensils className="h-3.5 w-3.5" />
                  <span className="ops-nums text-[11px] font-bold">
                    Đã lên {servedItemsCount}/{totalOrderedItems}
                  </span>
                </div>
              </div>

              {/* 4-Step Timeline */}
              <div className="mt-4 pt-1">
                <div className="relative flex items-center justify-between">
                  <div className="absolute left-4 right-4 top-3.5 h-1 rounded-full bg-[#e9e1df]">
                    <div
                      className="h-full rounded-full bg-[#9a401c] transition-all duration-300"
                      style={{ width: `${progressPercent}%` }}
                    />
                  </div>

                  {/* Step 1 */}
                  <div className="relative z-10 flex flex-col items-center">
                    <div className="flex h-7 w-7 items-center justify-center rounded-full bg-[#9a401c] text-white shadow-xs">
                      <Check className="h-3.5 w-3.5" />
                    </div>
                    <span className="mt-1.5 text-[11px] font-semibold text-[#1e1b1a]">
                      Gửi bếp
                    </span>
                    <span className="ops-nums text-[10px] text-[#56423c]">
                      {firstBatchTime}
                    </span>
                  </div>

                  {/* Step 2 */}
                  <div className="relative z-10 flex flex-col items-center">
                    <div className="flex h-7 w-7 items-center justify-center rounded-full bg-[#9a401c] text-white shadow-xs">
                      <ChefHat className="h-3.5 w-3.5" />
                    </div>
                    <span className="mt-1.5 text-[11px] font-semibold text-[#1e1b1a]">
                      Chế biến
                    </span>
                    <span className="ops-nums text-[10px] text-[#56423c]">
                      {latestBatchTime}
                    </span>
                  </div>

                  {/* Step 3 */}
                  <div className="relative z-10 flex flex-col items-center">
                    <div className="flex h-7 w-7 items-center justify-center rounded-full bg-[#ba5831] text-white shadow-md">
                      <Utensils className="h-3.5 w-3.5" />
                    </div>
                    <span className="mt-1.5 text-[11px] font-bold text-[#9a401c]">
                      Lên món
                    </span>
                    <span className="ops-nums text-[10px] font-semibold text-[#9a401c]">
                      {servedItemsCount}/{totalOrderedItems} phần
                    </span>
                  </div>

                  {/* Step 4 */}
                  <div className="relative z-10 flex flex-col items-center">
                    <div
                      className={`flex h-7 w-7 items-center justify-center rounded-full ${
                        servedItemsCount === totalOrderedItems &&
                        totalOrderedItems > 0
                          ? 'bg-[#00873a] text-white'
                          : 'bg-[#efe6e4] text-[#56423c]'
                      }`}
                    >
                      <Utensils className="h-3.5 w-3.5" />
                    </div>
                    <span className="mt-1.5 text-[11px] text-[#56423c]">
                      Dùng bữa
                    </span>
                    <span className="text-[10px] text-[#89726a]">
                      Thưởng thức
                    </span>
                  </div>
                </div>
              </div>
            </div>

            {/* Batches List */}
            {placedBatches.map((batch) => (
              <div key={batch.id} className="space-y-2.5">
                <div className="flex items-center justify-between px-1">
                  <div className="flex items-center gap-2">
                    <span
                      className={`h-2 w-2 rounded-full ${
                        batch.isCompleted ? 'bg-[#615e5b]' : 'bg-[#9a401c]'
                      }`}
                    />
                    <h2 className="font-display text-sm font-bold text-[#1e1b1a]">
                      {batch.title}
                    </h2>
                  </div>
                  <span
                    className={`rounded-full px-2.5 py-0.5 text-[11px] font-bold ${
                      batch.isCompleted
                        ? 'bg-[#e7e1dd] text-[#676461]'
                        : 'bg-[#ffdbcf] text-[#9a401c]'
                    }`}
                  >
                    {batch.items.length} món
                    {batch.isCompleted ? ' · Hoàn tất' : ''}
                  </span>
                </div>

                {batch.items.map((item) => {
                  const isWaitingOrReady =
                    item.status === 'WAITING' || item.status === 'READY';

                  return (
                    <div
                      key={item.id}
                      className="rounded-xl bg-white p-3.5 shadow-2xs border border-[#dcc1b8]/40 space-y-2.5"
                    >
                      <div className="flex items-center gap-3">
                        <div className="relative h-20 w-20 shrink-0 overflow-hidden rounded-lg bg-[#f5ecea]">
                          {/* eslint-disable-next-line @next/next/no-img-element */}
                          <img
                            src={item.imageUrl || FALLBACK_DISH_IMAGE}
                            alt={item.dishName}
                            loading="lazy"
                            onError={(e) => {
                              e.currentTarget.src = FALLBACK_DISH_IMAGE;
                            }}
                            className="h-full w-full object-cover"
                          />
                          <span className="ops-nums absolute top-1 left-1 rounded bg-[#e1d8d6]/90 px-1.5 py-0.5 text-[10px] font-bold text-[#1e1b1a]">
                            {item.unitLabel}
                          </span>
                        </div>

                        <div className="min-w-0 flex-1">
                          <h3 className="truncate font-display text-sm font-bold text-[#1e1b1a]">
                            {item.dishName}
                          </h3>
                          <p className="mt-0.5 line-clamp-1 text-xs text-[#56423c]">
                            {item.description}
                          </p>
                          <div className="mt-2 flex items-center justify-between gap-2">
                            <span
                              className={`ops-nums font-display text-sm font-extrabold ${
                                item.status === 'REJECTED'
                                  ? 'line-through text-[#89726a]'
                                  : 'text-[#9a401c]'
                              }`}
                            >
                              {formatVND(item.unitPrice * item.quantity)}
                            </span>

                            {item.status === 'WAITING' ? (
                              <div className="flex items-center gap-1 rounded-full bg-[#ba5831]/15 px-2.5 py-0.5 text-[11px] font-bold text-[#9a401c]">
                                <Clock className="h-3.5 w-3.5" />
                                <span>
                                  {item.etaText || 'Bếp đang chế biến'}
                                </span>
                              </div>
                            ) : item.status === 'READY' ? (
                              <div className="flex items-center gap-1 rounded-full bg-[#00873a]/15 px-2.5 py-0.5 text-[11px] font-bold text-[#006b2c]">
                                <CheckCircle2 className="h-3.5 w-3.5" />
                                <span>Sẵn sàng lên món</span>
                              </div>
                            ) : item.status === 'REJECTED' ? (
                              <div className="flex items-center gap-1 rounded-full bg-[#fbe3de] px-2.5 py-0.5 text-[11px] font-bold text-[#ba1a1a]">
                                <AlertCircle className="h-3.5 w-3.5" />
                                <span>Tạm hết</span>
                              </div>
                            ) : (
                              <div className="flex items-center gap-1 rounded-full bg-[#00873a]/15 px-2.5 py-0.5 text-[11px] font-bold text-[#006b2c]">
                                <CheckCircle2 className="h-3.5 w-3.5" />
                                <span>Đã phục vụ</span>
                              </div>
                            )}
                          </div>
                        </div>
                      </div>

                      {/* Status / Cooking Note for Item */}
                      {(item.cookingNote || isWaitingOrReady) && (
                        <div className="flex items-center gap-1.5 rounded-lg bg-[#fbf2f0] px-3 py-1.5 text-xs text-[#56423c]">
                          <Flame className="h-3.5 w-3.5 shrink-0 text-[#9a401c]" />
                          <span className="truncate">
                            {item.cookingNote ||
                              'Bếp đang tiếp nhận & chế biến nóng'}
                          </span>
                        </div>
                      )}

                      {/* AC-07 & AC-08: Nút Khách giục bếp (SLA >= 15p & Cooldown 5p) */}
                      {item.status === 'WAITING' && (() => {
                        const eligibility = getNudgeEligibility(item, nowMs);
                        const isNudgingThis = nudgingItemId === item.id;

                        return (
                          <div className="flex items-center justify-between gap-2 pt-0.5">
                            {eligibility.reason === 'BEFORE_SLA' ? (
                              <button
                                type="button"
                                disabled
                                className="flex min-h-[44px] w-full items-center justify-center gap-1.5 rounded-lg bg-[#f5ecea] px-3 py-2 text-xs font-semibold text-[#89726a] cursor-not-allowed"
                              >
                                <Clock className="h-3.5 w-3.5 shrink-0" />
                                <span>{eligibility.label}</span>
                              </button>
                            ) : eligibility.reason === 'COOLDOWN' ? (
                              <button
                                type="button"
                                disabled
                                className="ops-nums flex min-h-[44px] w-full items-center justify-center gap-1.5 rounded-lg bg-amber-50 border border-amber-200 px-3 py-2 text-xs font-bold text-amber-800 cursor-not-allowed"
                              >
                                <BellRing className="h-3.5 w-3.5 shrink-0 text-amber-600" />
                                <span>{eligibility.label}</span>
                              </button>
                            ) : (
                              <button
                                type="button"
                                disabled={isNudgingThis || Boolean(nudgingItemId)}
                                onClick={() => handleNudgeItem(item.id)}
                                className="flex min-h-[44px] w-full items-center justify-center gap-1.5 rounded-lg bg-amber-500 hover:bg-amber-600 px-3 py-2.5 text-xs font-bold text-white shadow-xs active:scale-[0.98] disabled:opacity-60 transition-all"
                              >
                                {isNudgingThis ? (
                                  <>
                                    <Loader2 className="h-3.5 w-3.5 animate-spin" />
                                    <span>Đang gửi nhắc bếp...</span>
                                  </>
                                ) : (
                                  <>
                                    <BellRing className="h-3.5 w-3.5" />
                                    <span>{eligibility.label}</span>
                                  </>
                                )}
                              </button>
                            )}
                          </div>
                        );
                      })()}
                    </div>
                  );
                })}
              </div>
            ))}

            {/* Subtotal & Quick Table Actions */}
            <div className="space-y-2.5 pt-1">
              <div className="flex items-center justify-between rounded-xl bg-[#f5ecea] px-4 py-3">
                <div>
                  <p className="text-[11px] font-medium text-[#56423c]">
                    Tổng tiền đơn hàng ({totalOrderedItems} phần)
                  </p>
                  <p className="ops-nums font-display text-lg font-extrabold text-[#9a401c]">
                    {formatVND(displayTotalAmount)}
                  </p>
                </div>
                <div className="flex items-center gap-1.5 text-xs font-bold text-[#56423c]">
                  <Utensils className="h-4 w-4 text-[#9a401c]" />
                  <span>{displayTable}</span>
                </div>
              </div>

              <div className="grid grid-cols-2 gap-2.5">
                <button
                  type="button"
                  onClick={() => router.push('/order')}
                  className="flex min-h-[48px] items-center justify-center gap-2 rounded-xl bg-[#efe6e4] hover:bg-[#e9e1df] px-4 py-2.5 text-xs font-bold text-[#1e1b1a] active:scale-[0.98] transition-all"
                >
                  <PlusCircle className="h-4 w-4 text-[#9a401c]" />
                  <span>Gọi thêm món</span>
                </button>
                <button
                  type="button"
                  onClick={() => setIsCallStaffOpen(true)}
                  className="flex min-h-[48px] items-center justify-center gap-2 rounded-xl bg-[#efe6e4] hover:bg-[#e9e1df] px-4 py-2.5 text-xs font-bold text-[#1e1b1a] active:scale-[0.98] transition-all"
                >
                  <Headphones className="h-4 w-4 text-[#006b2c]" />
                  <span>Gọi nhân viên</span>
                </button>
              </div>

              <button
                type="button"
                onClick={() => router.push('/checkout')}
                className="flex min-h-[52px] w-full items-center justify-between rounded-xl bg-[#9a401c] hover:bg-[#ba5831] px-4 py-3 text-sm font-bold text-white shadow-md active:scale-[0.98] transition-all"
              >
                <div className="flex items-center gap-2">
                  <Receipt className="h-5 w-5" />
                  <span>Yêu cầu thanh toán &amp; Hóa đơn</span>
                </div>
                <ChevronRight className="h-5 w-5" />
              </button>
            </div>
          </>
        )}
      </main>

      <CallStaffSheet
        isOpen={isCallStaffOpen}
        tableNumber={displayTable}
        onClose={() => setIsCallStaffOpen(false)}
      />

      <CustomerBottomNav
        activeTab="orders"
        cartCount={cartCount}
        ordersCount={totalOrderedItems}
      />
    </div>
  );
}
