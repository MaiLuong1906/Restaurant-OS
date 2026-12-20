'use client';

import { useState, useEffect, useRef, useCallback } from 'react';
import { useRouter } from 'next/navigation';
import { toast } from '@/stores/useToastStore';
import {
  useCartStore,
  type CustomerPaymentMethod,
} from '@/stores/useCartStore';
import { useTableSessionGuard } from '@/lib/useTableSessionGuard';
import { createTableStompClient } from '@/lib/stomp';
import {
  customerMenuService,
  isUuid,
  type BackendPaymentMethod,
  type RequestPaymentResponse,
  type TableOrderRealtimeEvent,
} from '@/services/customerMenuService';
import { formatVND, generateIdempotencyKey } from '@/lib/utils';
import {
  FALLBACK_DISH_IMAGE,
  triggerHaptic,
} from '@/lib/customer-menu-data';
import { CustomerHeader } from '@/components/customer/CustomerHeader';
import { CallStaffSheet } from '@/components/customer/CallStaffSheet';
import {
  Clock,
  ShieldCheck,
  Headphones,
  UtensilsCrossed,
  History,
  ReceiptText,
  QrCode,
  Banknote,
  CreditCard,
  ArrowRight,
  FileEdit,
  BellRing,
  Copy,
  Loader2,
  AlertCircle,
} from 'lucide-react';

function toBackendPaymentMethod(
  method: CustomerPaymentMethod
): BackendPaymentMethod {
  switch (method) {
    case 'cash':
      return 'CASH';
    case 'pos':
      return 'POS_CARD';
    case 'vietqr':
    default:
      return 'VIETQR';
  }
}

export default function CustomerCheckoutPage() {
  const router = useRouter();
  const [isClientMounted, setIsClientMounted] = useState(false);
  const [paymentMethod, setPaymentMethod] =
    useState<CustomerPaymentMethod>('vietqr');
  const [toastMessage, setToastMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [isRequesting, setIsRequesting] = useState(false);
  const [paymentInfo, setPaymentInfo] = useState<RequestPaymentResponse | null>(
    null
  );
  const [isCallStaffOpen, setIsCallStaffOpen] = useState(false);

  const toastTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const pendingIdempotencyKeyRef = useRef<string | null>(null);
  const hasNavigatedRef = useRef(false);
  const vietQrCardRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!paymentInfo) return;
    const rafId = window.requestAnimationFrame(() => {
      vietQrCardRef.current?.scrollIntoView({
        behavior: 'smooth',
        block: 'center',
      });
      vietQrCardRef.current?.focus({ preventScroll: true });
    });
    return () => window.cancelAnimationFrame(rafId);
  }, [paymentInfo]);

  useEffect(() => {
    if (!toastMessage) return;
    const isError = /lỗi|thất bại|không thể/i.test(toastMessage);
    toast.show(toastMessage, {
      id: 'checkout-toast',
      variant: isError ? 'error' : 'success',
    });
    setToastMessage(null);
  }, [toastMessage]);

  useEffect(() => {
    setIsClientMounted(true);
    return () => {
      if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
    };
  }, []);

  const {
    tableId,
    tableNumber,
    tableToken,
    isTableHost,
    sessionPin,
    activeOrderId,
    activeOrderCode,
    activeOrderTotal,
    placedBatches,
    setActiveOrderId,
    syncOrder,
    completeOrderPayment,
    getPlacedSubtotal,
    getPlacedItemCount,
  } = useCartStore();

  useTableSessionGuard(isClientMounted);

  // Guard toàn bộ dữ liệu đọc từ Zustand localStorage theo isClientMounted để tránh React Hydration Error
  const displayTable = isClientMounted ? tableNumber || 'Bàn chưa chọn' : 'Bàn chưa chọn';
  const safeOrderCode = isClientMounted ? activeOrderCode : null;
  const subtotalVnd = isClientMounted
    ? Math.round(activeOrderTotal ?? getPlacedSubtotal())
    : 0;
  const finalPayable = paymentInfo ? Math.round(paymentInfo.finalAmount) : subtotalVnd;
  const totalPortions = isClientMounted ? getPlacedItemCount() : 0;

  const allPlacedItems = isClientMounted ? placedBatches.flatMap((b) => b.items) : [];
  const allServed =
    allPlacedItems.length > 0 &&
    allPlacedItems.every(
      (i) => i.status === 'SERVED' || i.status === 'REJECTED'
    );

  const showToast = useCallback((msg: string) => {
    triggerHaptic(15);
    setToastMessage(msg);
    if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
    toastTimerRef.current = setTimeout(() => {
      setToastMessage(null);
    }, 2800);
  }, []);

  const handleOrderSettledRedirect = useCallback(
    (payload: {
      orderId: string;
      orderCode?: string | null;
      billCode?: string | null;
      finalAmount: number;
      paymentMethod?: string | null;
      paidAt?: string | null;
    }) => {
      if (hasNavigatedRef.current) return;
      hasNavigatedRef.current = true;
      triggerHaptic(35);
      completeOrderPayment(payload);
      router.replace('/payment-success');
    },
    [completeOrderPayment, router]
  );

  // Reconnect REST Sync: đồng bộ currentOrderId từ bàn (hỗ trợ bàn gộp) và tự chuyển /payment-success nếu đã thanh toán
  const reconcileOrderStatus = useCallback(async () => {
    let resolvedOrderId = activeOrderId;
    if (tableId) {
      try {
        const tableInfo = await customerMenuService.getTableInfo(tableId);
        const upperTableStatus = (tableInfo?.status || '').toUpperCase();
        // Nếu bàn đã đóng sang CLEANING/VACANT trong lúc khách đang có đơn chờ thanh toán -> chuyển thẳng /payment-success
        if (
          (upperTableStatus === 'CLEANING' || upperTableStatus === 'VACANT') &&
          (resolvedOrderId || paymentInfo)
        ) {
          handleOrderSettledRedirect({
            orderId: paymentInfo?.orderId || resolvedOrderId || 'paid',
            orderCode: paymentInfo?.orderCode || activeOrderCode,
            billCode: null,
            finalAmount: finalPayable,
            paymentMethod: paymentInfo?.paymentMethod || toBackendPaymentMethod(paymentMethod),
          });
          return;
        }
        if (tableInfo?.currentOrderId && tableInfo.currentOrderId !== activeOrderId) {
          resolvedOrderId = tableInfo.currentOrderId;
          setActiveOrderId(tableInfo.currentOrderId);
        }
      } catch {
        // Giữ nguyên activeOrderId hiện tại nếu tạm mất kết nối
      }
    }
    if (!resolvedOrderId || !isUuid(resolvedOrderId)) return;
    try {
      const order = await customerMenuService.getOrderDetails(resolvedOrderId);
      if (!order) return;
      const upperStatus = (order.status || '').toUpperCase();
      if (upperStatus === 'COMPLETED' || upperStatus === 'PAID') {
        handleOrderSettledRedirect({
          orderId: order.id,
          orderCode: order.orderCode,
          billCode: null,
          finalAmount: order.totalAmount,
          paymentMethod: paymentInfo?.paymentMethod || toBackendPaymentMethod(paymentMethod),
        });
        return;
      }
      syncOrder(order);
    } catch {
      // Bỏ qua lỗi mạng tạm thời khi đồng bộ ngầm
    }
  }, [
    activeOrderCode,
    activeOrderId,
    finalPayable,
    handleOrderSettledRedirect,
    paymentInfo,
    paymentMethod,
    setActiveOrderId,
    syncOrder,
    tableId,
  ]);

  // Giữ tham chiếu mới nhất để STOMP useEffect không bị ngắt/kết nối lại khi paymentInfo hoặc paymentMethod thay đổi
  const latestCheckoutRef = useRef({
    activeOrderId,
    activeOrderCode,
    finalPayable,
    paymentMethod,
    reconcileOrderStatus,
    handleOrderSettledRedirect,
  });
  useEffect(() => {
    latestCheckoutRef.current = {
      activeOrderId,
      activeOrderCode,
      finalPayable,
      paymentMethod,
      reconcileOrderStatus,
      handleOrderSettledRedirect,
    };
  }, [
    activeOrderId,
    activeOrderCode,
    finalPayable,
    paymentMethod,
    reconcileOrderStatus,
    handleOrderSettledRedirect,
  ]);

  // Fallback kiểm tra định kỳ 4s khi đang ở màn hình chờ thanh toán (tránh treo nếu STOMP mất frame)
  useEffect(() => {
    if (!isClientMounted || !tableId || (!paymentInfo && !activeOrderId)) return;
    const pollId = window.setInterval(() => {
      if (document.visibilityState === 'visible') {
        latestCheckoutRef.current.reconcileOrderStatus();
      }
    }, 4000);
    return () => window.clearInterval(pollId);
  }, [isClientMounted, tableId, paymentInfo, activeOrderId]);

  // Lắng nghe STOMP /topic/table/{tableId}/orders để nhận ORDER_PAID (<50ms) + Reconnect REST Sync
  useEffect(() => {
    if (!isClientMounted || !tableId || !tableToken) return;

    let isSubscribed = true;
    let orderSub: { unsubscribe: () => void } | null = null;
    const client = createTableStompClient(tableToken);

    client.onConnect = () => {
      if (!isSubscribed) {
        client.deactivate();
        return;
      }

      // Subscribe NGAY LẬP TỨC trước khi gọi REST sync để không tạo khoảng mù lỡ frame ORDER_PAID
      orderSub?.unsubscribe();
      orderSub = client.subscribe(
        `/topic/table/${tableId}/orders`,
        (message) => {
          if (!isSubscribed) return;
          try {
            const payload = JSON.parse(message.body) as TableOrderRealtimeEvent;
            const latest = latestCheckoutRef.current;
            if (
              payload?.type === 'ORDER_PAID' &&
              (!payload.orderId ||
                !latest.activeOrderId ||
                payload.orderId === latest.activeOrderId)
            ) {
              latest.handleOrderSettledRedirect({
                orderId: payload.orderId || latest.activeOrderId || 'paid',
                orderCode: payload.orderCode || latest.activeOrderCode,
                billCode: payload.billCode ?? null,
                finalAmount:
                  typeof payload.finalAmount === 'number'
                    ? payload.finalAmount
                    : latest.finalPayable,
                paymentMethod:
                  payload.paymentMethod ||
                  toBackendPaymentMethod(latest.paymentMethod),
                paidAt: payload.timestamp ?? null,
              });
            }
          } catch {
            // Bỏ qua frame không hợp lệ
          }
        }
      );

      // Luật thép Reconnect REST Sync (Rule 03): kéo trạng thái mới nhất sau khi đã gắn subscription
      latestCheckoutRef.current.reconcileOrderStatus();
    };

    const handleVisibility = () => {
      if (document.visibilityState === 'hidden') {
        if (client.active) client.deactivate();
      } else if (document.visibilityState === 'visible') {
        latestCheckoutRef.current.reconcileOrderStatus();
        if (!client.active) client.activate();
      }
    };

    document.addEventListener('visibilitychange', handleVisibility);
    client.activate();

    return () => {
      isSubscribed = false;
      document.removeEventListener('visibilitychange', handleVisibility);
      orderSub?.unsubscribe();
      orderSub = null;
      if (client.active) client.deactivate();
    };
  }, [isClientMounted, tableId, tableToken]);

  const handleCopyText = async (text: string, label: string) => {
    try {
      if (typeof navigator !== 'undefined' && navigator.clipboard) {
        await navigator.clipboard.writeText(text);
        showToast(`Đã sao chép ${label}`);
        return;
      }
    } catch {
      // Fallback below
    }
    showToast(`${label}: ${text}`);
  };

  const handleRequestPayment = async () => {
    if (isRequesting || totalPortions === 0) return;
    triggerHaptic(25);
    setErrorMessage(null);

    if (!activeOrderId || !isUuid(activeOrderId)) {
      setErrorMessage(
        'Chưa tìm thấy mã đơn hàng hợp lệ. Vui lòng quay lại màn hình Đơn Đã Đặt để đồng bộ.'
      );
      return;
    }

    const idempotencyKey =
      pendingIdempotencyKeyRef.current || generateIdempotencyKey();
    pendingIdempotencyKeyRef.current = idempotencyKey;

    setIsRequesting(true);
    try {
      const response = await customerMenuService.requestPayment(
        activeOrderId,
        { paymentMethod: toBackendPaymentMethod(paymentMethod) },
        idempotencyKey
      );
      pendingIdempotencyKeyRef.current = null;
      setPaymentInfo(response);
      showToast(
        response.message || 'Đã gửi yêu cầu thanh toán tới quầy Thu ngân.'
      );
    } catch (err: unknown) {
      const apiErr = err as { status?: number; code?: string; message?: string };
      if (apiErr.code === 'ORDER_ALREADY_PAID') {
        pendingIdempotencyKeyRef.current = null;
        await reconcileOrderStatus();
        return;
      }
      if (
        typeof apiErr.status === 'number' &&
        apiErr.status >= 400 &&
        apiErr.status < 500
      ) {
        pendingIdempotencyKeyRef.current = null;
      }
      setErrorMessage(
        apiErr.message ||
          'Chưa thể gửi yêu cầu thanh toán lúc này. Vui lòng thử lại hoặc báo nhân viên.'
      );
    } finally {
      setIsRequesting(false);
    }
  };

  return (
    <div className="min-h-screen bg-[#fff8f6] text-[#1e1b1a] pb-36">
      <CustomerHeader
        title="Hóa Đơn"
        subtitle="Xác nhận thanh toán"
        tableNumber={displayTable}
        sessionPin={sessionPin}
        isHost={isTableHost}
        showBack
        onOpenCallStaff={() => setIsCallStaffOpen(true)}
      />

      <main className="mx-auto w-full max-w-md px-4 pt-4 space-y-5">
        {/* Table & Ticket Metadata Card */}
        <div className="rounded-2xl bg-[#fbf2f0] p-4 shadow-2xs border border-[#dcc1b8]/40 space-y-3">
          <div className="flex items-start justify-between gap-2">
            <div>
              <div className="flex items-center gap-1.5 mb-1">
                <span className="h-2 w-2 rounded-full bg-[#006b2c]" />
                <span className="text-[11px] font-bold uppercase tracking-wider text-[#006b2c]">
                  {paymentInfo
                    ? 'Đang chờ Thu ngân xác nhận'
                    : allServed
                      ? 'Đã hoàn tất phục vụ'
                      : 'Đang phục vụ tại bàn'}
                </span>
              </div>
              <h2 className="font-display text-xl font-bold text-[#1e1b1a]">
                {displayTable}
              </h2>
            </div>
            <div className="flex flex-col items-end shrink-0">
              <span className="ops-nums rounded bg-[#e7e1dd] px-2 py-0.5 text-[11px] font-bold text-[#676461]">
                {safeOrderCode ? `#${safeOrderCode}` : '#HD-TẠM-TÍNH'}
              </span>
              <span className="mt-1 flex items-center gap-1 text-xs text-[#56423c]">
                <Clock className="h-3.5 w-3.5" />
                <span>Phiên hiện tại</span>
              </span>
            </div>
          </div>

          <div className="flex items-center justify-between gap-2 rounded-xl bg-white p-2.5 shadow-2xs">
            <div className="flex min-w-0 items-center gap-2">
              <ShieldCheck className="h-4 w-4 shrink-0 text-[#9a401c]" />
              <span className="truncate text-xs font-medium text-[#1e1b1a]">
                {paymentInfo
                  ? 'Quầy Thu ngân đã nhận yêu cầu của bàn'
                  : 'Sẵn sàng lập phiếu thanh toán'}
              </span>
            </div>
            <button
              type="button"
              onClick={() => setIsCallStaffOpen(true)}
              className="flex min-h-[36px] shrink-0 items-center gap-1 whitespace-nowrap rounded-full bg-[#ffdbcf] px-3 py-1 text-[11px] font-bold text-[#380d00] active:scale-95 transition-transform"
            >
              <Headphones className="h-3.5 w-3.5" />
              <span>Báo nhân viên</span>
            </button>
          </div>
        </div>

        {errorMessage ? (
          <div
            role="alert"
            className="flex items-start gap-2 rounded-xl border border-amber-300 bg-amber-50 p-3 text-xs font-semibold text-amber-900"
          >
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-amber-700" />
            <span className="leading-snug">{errorMessage}</span>
          </div>
        ) : null}

        {/* Dynamic VietQR / Waiting for Cashier Card */}
        {paymentInfo ? (
          <div
            ref={vietQrCardRef}
            tabIndex={-1}
            className="scroll-mt-24 rounded-2xl bg-white p-4 shadow-sm border-2 border-[#9a401c]/40 space-y-3.5 focus:outline-none focus:ring-2 focus:ring-[#9a401c]/50"
          >
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <QrCode className="h-4 w-4 text-[#9a401c]" />
                <h3 className="font-display text-sm font-bold text-[#1e1b1a]">
                  {paymentInfo.paymentMethod === 'VIETQR'
                    ? 'Mã VietQR Thanh Toán Động'
                    : 'Đang Chờ Thu Ngân Xác Nhận'}
                </h3>
              </div>
              <span className="inline-flex items-center gap-1 rounded-full bg-amber-100 px-2.5 py-0.5 text-[11px] font-bold text-amber-800">
                <Loader2 className="h-3 w-3 animate-spin" />
                <span>Chờ xác nhận</span>
              </span>
            </div>

            {paymentInfo.paymentMethod === 'VIETQR' && paymentInfo.vietQrUrl ? (
              <div className="space-y-3">
                <div className="mx-auto flex max-w-[260px] flex-col items-center rounded-2xl bg-[#fbf2f0] p-3 border border-[#dcc1b8]/60">
                  {/* eslint-disable-next-line @next/next/no-img-element */}
                  <img
                    src={paymentInfo.vietQrUrl}
                    alt={`Mã VietQR thanh toán ${formatVND(paymentInfo.finalAmount)}`}
                    className="h-56 w-56 rounded-xl bg-white object-contain p-1.5 shadow-2xs"
                  />
                  <p className="mt-2 text-[11px] font-semibold text-[#56423c]">
                    Quét bằng ứng dụng Ngân hàng hoặc Ví điện tử
                  </p>
                </div>

                <div className="space-y-2 rounded-xl bg-[#fbf2f0] p-3 text-xs">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-[#56423c]">Ngân hàng / Chủ TK:</span>
                    <span className="font-bold text-[#1e1b1a] text-right">
                      {paymentInfo.bankId} • {paymentInfo.accountName}
                    </span>
                  </div>
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-[#56423c]">Số tài khoản:</span>
                    <button
                      type="button"
                      onClick={() =>
                        handleCopyText(paymentInfo.accountNo, 'số tài khoản')
                      }
                      className="ops-nums inline-flex items-center gap-1 rounded-md bg-white px-2 py-1 font-mono text-xs font-bold text-[#9a401c] border border-[#dcc1b8]/60 active:scale-95"
                    >
                      <span>{paymentInfo.accountNo}</span>
                      <Copy className="h-3.5 w-3.5" />
                    </button>
                  </div>
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-[#56423c]">Nội dung CK:</span>
                    <button
                      type="button"
                      onClick={() =>
                        handleCopyText(
                          paymentInfo.transferContent,
                          'nội dung chuyển khoản'
                        )
                      }
                      className="ops-nums inline-flex items-center gap-1 rounded-md bg-white px-2 py-1 font-mono text-xs font-bold text-[#1e1b1a] border border-[#dcc1b8]/60 active:scale-95"
                    >
                      <span>{paymentInfo.transferContent}</span>
                      <Copy className="h-3.5 w-3.5 text-[#9a401c]" />
                    </button>
                  </div>
                  <div className="flex items-center justify-between gap-2 pt-1 border-t border-[#dcc1b8]/40">
                    <span className="font-semibold text-[#56423c]">
                      Số tiền chính xác:
                    </span>
                    <span className="ops-nums font-display text-base font-extrabold text-[#9a401c]">
                      {formatVND(paymentInfo.finalAmount)}
                    </span>
                  </div>
                </div>
              </div>
            ) : (
              <div className="rounded-xl bg-[#fbf2f0] p-3.5 text-xs text-[#56423c] space-y-1">
                <p className="font-bold text-[#1e1b1a]">
                  Đã gửi yêu cầu thanh toán ({paymentInfo.paymentMethod})
                </p>
                <p>
                  Nhân viên phục vụ đang mang hóa đơn / máy POS tới{' '}
                  <strong>{displayTable}</strong>. Ngay khi Thu ngân xác nhận
                  hoàn tất, màn hình sẽ tự động chuyển sang biên nhận.
                </p>
              </div>
            )}
          </div>
        ) : null}

        {placedBatches.length === 0 ? (
          <div className="rounded-2xl bg-white p-8 text-center shadow-2xs border border-[#dcc1b8]/40 space-y-3">
            <p className="font-display text-base font-bold text-[#1e1b1a]">
              Chưa có món ăn nào trong hóa đơn
            </p>
            <p className="text-xs text-[#56423c]">
              Quý khách vui lòng chọn món trên Thực đơn và gửi bếp trước khi
              yêu cầu thanh toán.
            </p>
            <button
              type="button"
              onClick={() => router.push('/order')}
              className="min-h-[44px] w-full rounded-full bg-[#9a401c] py-2.5 text-xs font-bold text-white shadow-xs active:scale-95 transition-transform"
            >
              Quay lại Thực đơn
            </button>
          </div>
        ) : (
          <>
            {/* Order Batches Breakdown */}
            <div className="space-y-3">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <UtensilsCrossed className="h-4 w-4 text-[#9a401c]" />
                  <h3 className="font-display text-sm font-bold text-[#1e1b1a]">
                    Chi Tiết Các Món Đã Gọi
                  </h3>
                </div>
                <span className="ops-nums rounded-full bg-[#efe6e4] px-2.5 py-0.5 text-[11px] font-semibold text-[#56423c]">
                  {totalPortions} phần hợp lệ
                </span>
              </div>

              {placedBatches.map((batch, idx) => (
                <div
                  key={batch.id}
                  className="rounded-xl bg-white p-3.5 shadow-2xs border border-[#dcc1b8]/40 space-y-2.5"
                >
                  <div className="flex items-center justify-between pb-1 border-b border-[#dcc1b8]/30">
                    <div className="flex items-center gap-2">
                      <span className="flex h-6 w-6 items-center justify-center rounded-full bg-[#ffdbcf] text-xs font-bold text-[#380d00]">
                        {batch.batchNumber || idx + 1}
                      </span>
                      <span className="text-xs font-bold text-[#1e1b1a]">
                        Đợt {batch.batchNumber} (
                        {batch.batchNumber === 1 ? 'Đầu bữa' : 'Gọi thêm'})
                      </span>
                    </div>
                    <span className="flex items-center gap-1 text-[11px] text-[#56423c]">
                      <History className="h-3.5 w-3.5" />
                      <span>{batch.submittedAt}</span>
                    </span>
                  </div>

                  {batch.items.map((item) => {
                    const isRejected = item.status === 'REJECTED';
                    return (
                      <div
                        key={item.id}
                        className={`flex items-center justify-between py-1.5 ${
                          isRejected ? 'opacity-55' : ''
                        }`}
                      >
                        <div className="flex min-w-0 items-center gap-2.5">
                          {/* eslint-disable-next-line @next/next/no-img-element */}
                          <img
                            src={item.imageUrl || FALLBACK_DISH_IMAGE}
                            alt={item.dishName}
                            loading="lazy"
                            onError={(e) => {
                              e.currentTarget.src = FALLBACK_DISH_IMAGE;
                            }}
                            className="h-12 w-12 shrink-0 rounded-lg object-cover bg-[#f5ecea]"
                          />
                          <div className="min-w-0">
                            <p className="truncate text-xs font-bold text-[#1e1b1a]">
                              {item.dishName}
                              {isRejected ? ' (Tạm hết)' : ''}
                            </p>
                            <p className="truncate text-[11px] text-[#56423c]">
                              {item.unitLabel} • {item.description}
                            </p>
                          </div>
                        </div>
                        <span
                          className={`ops-nums shrink-0 pl-2 font-display text-xs font-bold ${
                            isRejected
                              ? 'line-through text-[#89726a]'
                              : 'text-[#1e1b1a]'
                          }`}
                        >
                          {formatVND(item.unitPrice * item.quantity)}
                        </span>
                      </div>
                    );
                  })}
                </div>
              ))}
            </div>

            {/* Financial Breakdown Card (Đồng bộ 100% công thức số nguyên VND từ Backend) */}
            <div className="rounded-2xl bg-[#fbf2f0] p-4 shadow-2xs border border-[#dcc1b8]/40 space-y-2.5">
              <div className="flex items-center justify-between">
                <h3 className="flex items-center gap-2 font-display text-sm font-bold text-[#1e1b1a]">
                  <ReceiptText className="h-4 w-4 text-[#9a401c]" />
                  <span>Bảng Tính Chi Phí</span>
                </h3>
                <span className="rounded-full bg-[#efe6e4] px-2.5 py-0.5 text-[10px] font-bold text-[#56423c]">
                  Giá đã gồm VAT
                </span>
              </div>

              <div className="space-y-2 pt-1 text-xs">
                <div className="flex items-center justify-between text-[#56423c]">
                  <span>Tổng tiền món ăn &amp; uống</span>
                  <span className="ops-nums font-bold text-[#1e1b1a]">
                    {formatVND(paymentInfo ? paymentInfo.subtotal : subtotalVnd)}
                  </span>
                </div>

                {(paymentInfo?.depositAmount ?? 0) > 0 ? (
                  <>
                    <div className="flex items-center justify-between text-[#56423c]">
                      <span>Tiền cọc đặt bàn đã đóng</span>
                      <span className="ops-nums font-bold text-[#1e1b1a]">
                        {formatVND(paymentInfo?.depositAmount ?? 0)}
                      </span>
                    </div>
                    <div className="flex items-center justify-between text-[#006b2c]">
                      <span>Khấu trừ từ tiền cọc</span>
                      <span className="ops-nums font-bold">
                        -{formatVND(paymentInfo?.depositApplied ?? 0)}
                      </span>
                    </div>
                  </>
                ) : null}

                <div className="mt-2 flex items-center justify-between rounded-xl bg-white p-3.5 shadow-2xs">
                  <div>
                    <p className="text-[11px] font-bold uppercase tracking-wide text-[#56423c]">
                      Số tiền thanh toán
                    </p>
                  </div>
                  <span className="ops-nums font-display text-2xl font-extrabold text-[#9a401c]">
                    {formatVND(finalPayable)}
                  </span>
                </div>

                {(paymentInfo?.depositRefund ?? 0) > 0 ? (
                  <div className="flex items-center justify-between rounded-xl border border-emerald-300 bg-emerald-50 px-3.5 py-2.5 text-xs font-bold text-emerald-900">
                    <span>Tiền cọc thừa nhà hàng hoàn lại</span>
                    <span className="ops-nums text-sm text-emerald-700">
                      {formatVND(paymentInfo?.depositRefund ?? 0)}
                    </span>
                  </div>
                ) : null}
              </div>
            </div>

            {/* Payment Method Selector */}
            <div className="space-y-2.5">
              <div className="flex items-center justify-between">
                <h3 className="flex items-center gap-2 font-display text-sm font-bold text-[#1e1b1a]">
                  <CreditCard className="h-4 w-4 text-[#9a401c]" />
                  <span>Chọn Phương Thức Thanh Toán</span>
                </h3>
              </div>

              <div className="space-y-2">
                {[
                  {
                    id: 'vietqr' as const,
                    title: 'Chuyển khoản VietQR',
                    subtitle: 'Quét mã ngân hàng tức thì, không cần tiền mặt',
                    icon: QrCode,
                  },
                  {
                    id: 'cash' as const,
                    title: 'Tiền mặt tại bàn',
                    subtitle:
                      'Nhân viên mang hóa đơn & trả tiền thừa tận nơi',
                    icon: Banknote,
                  },
                  {
                    id: 'pos' as const,
                    title: 'Quẹt thẻ POS tận bàn',
                    subtitle: 'Hỗ trợ Visa, Mastercard, JCB, Napas',
                    icon: CreditCard,
                  },
                ].map((option) => {
                  const Icon = option.icon;
                  const isSelected = paymentMethod === option.id;
                  return (
                    <button
                      key={option.id}
                      type="button"
                      onClick={() => {
                        triggerHaptic(10);
                        pendingIdempotencyKeyRef.current = null;
                        setPaymentMethod(option.id);
                      }}
                      className={`flex w-full items-center justify-between rounded-xl p-3.5 text-left shadow-2xs transition-all ${
                        isSelected
                          ? 'bg-white ring-2 ring-[#9a401c]'
                          : 'bg-white border border-[#dcc1b8]/40 hover:bg-[#fbf2f0]'
                      }`}
                    >
                      <div className="flex items-center gap-3">
                        <div
                          className={`flex h-10 w-10 shrink-0 items-center justify-center rounded-full ${
                            isSelected
                              ? 'bg-[#ffdbcf] text-[#9a401c]'
                              : 'bg-[#e7e1dd] text-[#676461]'
                          }`}
                        >
                          <Icon className="h-5 w-5" />
                        </div>
                        <div>
                          <p className="text-xs font-bold text-[#1e1b1a]">
                            {option.title}
                          </p>
                          <p className="text-[11px] text-[#56423c]">
                            {option.subtitle}
                          </p>
                        </div>
                      </div>
                      <div
                        className={`flex h-5 w-5 shrink-0 items-center justify-center rounded-full ${
                          isSelected ? 'bg-[#9a401c]' : 'bg-[#e9e1df]'
                        }`}
                      >
                        {isSelected && (
                          <span className="h-2 w-2 rounded-full bg-white" />
                        )}
                      </div>
                    </button>
                  );
                })}
              </div>
            </div>
          </>
        )}
      </main>

      {/* Persistent Sticky Bottom Checkout Action Deck */}
      <div className="fixed bottom-0 inset-x-0 z-40 bg-[#fff8f6]/95 backdrop-blur-md shadow-[0_-8px_24px_rgba(30,27,26,0.08)] border-t border-[#dcc1b8]/40">
        <div className="mx-auto max-w-md px-4 py-3 space-y-2">
          <button
            type="button"
            disabled={isRequesting || totalPortions === 0}
            onClick={handleRequestPayment}
            className="flex min-h-[50px] w-full items-center justify-between rounded-xl bg-[#9a401c] hover:bg-[#ba5831] px-4 py-3 text-sm font-bold text-white shadow-md active:scale-[0.98] transition-all disabled:opacity-50"
          >
            <div className="flex items-center gap-2">
              {isRequesting ? (
                <Loader2 className="h-5 w-5 animate-spin" />
              ) : (
                <CreditCard className="h-5 w-5" />
              )}
              <span>
                {isRequesting
                  ? 'Đang gửi yêu cầu...'
                  : paymentInfo
                    ? 'Cập Nhật Phương Thức Thanh Toán'
                    : 'Yêu Cầu Thanh Toán'}
              </span>
            </div>
            <div className="flex items-center gap-1.5 font-display text-base font-extrabold">
              <span className="ops-nums">{formatVND(finalPayable)}</span>
              <ArrowRight className="h-4 w-4" />
            </div>
          </button>

          <div className="flex items-center justify-between px-1 text-[11px] font-semibold">
            <button
              type="button"
              onClick={() => setIsCallStaffOpen(true)}
              className="flex min-h-[36px] items-center gap-1 text-[#56423c] hover:text-[#9a401c]"
            >
              <FileEdit className="h-3.5 w-3.5" />
              <span>Sai sót món ăn? Báo đổi</span>
            </button>

            <button
              type="button"
              onClick={() => setIsCallStaffOpen(true)}
              className="flex min-h-[36px] items-center gap-1 text-[#9a401c]"
            >
              <BellRing className="h-3.5 w-3.5" />
              <span>Gọi nhân viên hỗ trợ</span>
            </button>
          </div>
        </div>
      </div>

      <CallStaffSheet
        isOpen={isCallStaffOpen}
        tableNumber={displayTable}
        tableId={tableId}
        onClose={() => setIsCallStaffOpen(false)}
      />
    </div>
  );
}
