'use client';

import { useState, useEffect, useRef } from 'react';
import { useRouter } from 'next/navigation';
import { useCartStore, getCartLineId, getCartItemUnitPrice } from '@/stores/useCartStore';
import { useTableSessionGuard } from '@/lib/useTableSessionGuard';
import { formatVND } from '@/lib/utils';
import { customerMenuService } from '@/services/customerMenuService';
import {
  FALLBACK_DISH_IMAGE,
  triggerHaptic,
} from '@/lib/customer-menu-data';
import { CustomerHeader } from '@/components/customer/CustomerHeader';
import { CustomerBottomNav } from '@/components/customer/CustomerBottomNav';
import { CallStaffSheet } from '@/components/customer/CallStaffSheet';
import {
  Utensils,
  Trash2,
  Plus,
  Minus,
  FileEdit,
  ArrowRight,
  CreditCard,
  ChevronRight,
  CheckCircle2,
  RefreshCw,
  Coffee,
  Leaf,
  AlertCircle,
  Users,
  Lock,
  Wifi,
  X,
} from 'lucide-react';

export default function CustomerCartPage() {
  const router = useRouter();
  const [isMounted, setIsMounted] = useState(false);
  const [editingNoteLineId, setEditingNoteLineId] = useState<string | null>(
    null
  );
  const [tempDishNote, setTempDishNote] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [isSubmittedSuccess, setIsSubmittedSuccess] = useState(false);
  const [isCallStaffOpen, setIsCallStaffOpen] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [errorType, setErrorType] = useState<
    'sold_out' | 'table_locked' | 'general' | null
  >(null);
  const [unavailableDishes, setUnavailableDishes] = useState<
    Record<string, { dishName: string; reason: string }>
  >({});
  // Risk Matrix #4: Popup xác nhận đếm ngược 3 giây khi gửi bếp cho cả bàn
  const [confirmSubmitOpen, setConfirmSubmitOpen] = useState(false);
  const [confirmCountdown, setConfirmCountdown] = useState(3);

  const submitTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const navTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    setIsMounted(true);
    return () => {
      if (submitTimerRef.current) clearTimeout(submitTimerRef.current);
      if (navTimerRef.current) clearTimeout(navTimerRef.current);
    };
  }, []);

  const {
    tableId,
    tableNumber,
    tableToken,
    isTableHost,
    pinVerified,
    sessionPin,
    actorName,
    isSharedCartConnected,
    isSubmitLocked,
    submitLockedBy,
    sharedCartError,
    clearSharedCartError,
    items,
    customerNotes,
    tableAllergyNote,
    connectSharedCart,
    lockSubmitForTable,
    unlockSubmitForTable,
    updateQuantity,
    removeItem,
    updateItemNote,
    setNotes,
    setTableAllergyNote,
    getOrGenerateIdempotencyKey,
    registerDishImages,
    submitOrderToKitchen,
    getTotalAmount,
    getTotalItemCount,
    getPlacedItemCount,
  } = useCartStore();

  // AC-03 & AC-05 & AC-06: Chỉ kết nối giỏ nhóm khi là Host hoặc đã xác thực PIN 4 số
  useEffect(() => {
    if (!isMounted || !tableId || !tableToken) return;
    if (!isTableHost && !pinVerified) return;
    connectSharedCart(tableId, tableToken, () => {
      setConfirmSubmitOpen(false);
      setIsSubmittedSuccess(true);
      if (navTimerRef.current) clearTimeout(navTimerRef.current);
      navTimerRef.current = setTimeout(() => {
        router.push('/orders');
      }, 650);
    });
  }, [isMounted, tableId, tableToken, isTableHost, pinVerified, connectSharedCart, router]);

  // Đếm ngược 3 giây trong popup xác nhận gửi đơn nhóm + S5: đóng bằng phím Escape
  useEffect(() => {
    if (!confirmSubmitOpen) return;
    const handleEscape = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && !isSubmitting) {
        setConfirmSubmitOpen(false);
      }
    };
    window.addEventListener('keydown', handleEscape);
    return () => window.removeEventListener('keydown', handleEscape);
  }, [confirmSubmitOpen, isSubmitting]);

  useEffect(() => {
    if (!confirmSubmitOpen || confirmCountdown <= 0) return;
    const t = setInterval(() => {
      setConfirmCountdown((prev) => (prev > 0 ? prev - 1 : 0));
    }, 1000);
    return () => clearInterval(t);
  }, [confirmSubmitOpen, confirmCountdown]);

  useTableSessionGuard(isMounted);

  // S2: Làm mới trạng thái còn/hết món từ thực đơn server để chặn gửi món hết ngay từ client
  useEffect(() => {
    if (!isMounted) return;
    customerMenuService
      .getPublicDishes()
      .then((dishes) => registerDishImages(dishes))
      .catch(() => {});
  }, [isMounted, registerDishImages]);

  const displayTable = tableNumber || 'Bàn chưa chọn';
  const cartCount = getTotalItemCount();
  const cartTotal = getTotalAmount();
  const placedCount = getPlacedItemCount();
  const isLockedByOther = Boolean(
    isSubmitLocked && submitLockedBy && submitLockedBy !== actorName
  );

  useEffect(() => {
    if (isLockedByOther && confirmSubmitOpen) {
      setConfirmSubmitOpen(false);
    }
  }, [isLockedByOther, confirmSubmitOpen]);

  const openConfirmSubmitModal = () => {
    if (items.length === 0 || isSubmitting || isLockedByOther) return;

    // S2: Chặn gửi bếp ngay khi trong giỏ còn món đã hết (không đợi server từ chối)
    const soldOutItems = items.filter((it) => it.dish.isAvailable === false);
    if (soldOutItems.length > 0) {
      triggerHaptic(20);
      const nextUnavailable: Record<string, { dishName: string; reason: string }> = {};
      for (const it of soldOutItems) {
        nextUnavailable[it.dish.id] = { dishName: it.dish.name, reason: 'Tạm hết hàng' };
      }
      setUnavailableDishes(nextUnavailable);
      setErrorType('sold_out');
      setErrorMessage(
        `Các món sau hiện bếp không thể tiếp nhận: ${soldOutItems.map((it) => it.dish.name).join(', ')}. Vui lòng xóa món hết hàng để tiếp tục gửi bếp.`
      );
      return;
    }

    if (!tableId || !tableToken || (!isTableHost && !pinVerified)) {      triggerHaptic(20);
      setErrorType('table_locked');
      setErrorMessage(
        !tableId
          ? 'Quý khách chưa quét mã QR bàn ăn. Vui lòng quét mã QR tại bàn để gửi đơn xuống bếp.'
          : 'Quý khách cần nhập mã PIN 4 số từ chủ bàn để tham gia gọi món cho bàn này.'
      );
      return;
    }
    setNotes(customerNotes, true);
    setTableAllergyNote(tableAllergyNote, true);
    setConfirmCountdown(3);
    setConfirmSubmitOpen(true);
  };

  const handleSubmitKitchen = async () => {
    if (items.length === 0 || isSubmitting || isLockedByOther) return;
    setConfirmSubmitOpen(false);
    if (!tableId) {
      triggerHaptic(20);
      setErrorType('table_locked');
      setErrorMessage(
        'Quý khách chưa quét mã QR bàn ăn. Vui lòng quét mã QR tại bàn để gửi đơn xuống bếp.'
      );
      return;
    }
    triggerHaptic(25);
    setIsSubmitting(true);
    setErrorMessage(null);
    setErrorType(null);
    setUnavailableDishes({});
    const idempotencyKey = getOrGenerateIdempotencyKey();

    // AC-05: Khóa giỏ hàng nhóm LOCK_SUBMIT trong 10s để chống Race Condition
    const lockAcquired = await lockSubmitForTable();
    if (!lockAcquired) {
      setIsSubmitting(false);
      setErrorType('table_locked');
      setErrorMessage(
        'Một thành viên khác trong bàn đang gửi đơn xuống bếp. Vui lòng chờ trong giây lát.'
      );
      return;
    }

    try {
      await submitOrderToKitchen(idempotencyKey);
      setIsSubmitting(false);
      setIsSubmittedSuccess(true);
      if (navTimerRef.current) clearTimeout(navTimerRef.current);
      navTimerRef.current = setTimeout(() => {
        router.push('/orders');
      }, 850);
    } catch (err: unknown) {
      await unlockSubmitForTable();
      setIsSubmitting(false);
      const apiErr = err as {
        status?: number;
        message?: string;
        code?: string;
        details?: {
          unavailableItems?: {
            dishId?: string;
            dishName?: string;
            code?: string;
            reason?: string;
          }[];
        };
      };
      const rawMessage = apiErr.message || '';
      const errorCode = (apiErr.code || '').toUpperCase();

      if (
        errorCode === 'DISH_SOLD_OUT' ||
        errorCode === 'DISH_NO_PORTION' ||
        errorCode === 'INVALID_PORTION' ||
        errorCode === 'INSUFFICIENT_PORTIONS' ||
        errorCode === 'INSUFFICIENT_STOCK'
      ) {
        const nextUnavailable: Record<string, { dishName: string; reason: string }> = {};
        const detailItems = apiErr.details?.unavailableItems;
        if (Array.isArray(detailItems) && detailItems.length > 0) {
          for (const entry of detailItems) {
            if (entry.dishId) {
              nextUnavailable[entry.dishId] = {
                dishName: entry.dishName || 'Món ăn',
                reason: entry.reason || 'Tạm hết hàng',
              };
            }
          }
        }

        setUnavailableDishes(nextUnavailable);
        const affectedNames = Object.values(nextUnavailable)
          .map((d) => d.dishName)
          .filter(Boolean);

        setErrorType('sold_out');
        setErrorMessage(
          errorCode === 'INSUFFICIENT_PORTIONS' || errorCode === 'INSUFFICIENT_STOCK'
            ? rawMessage || `Không đủ số lượng/nguyên liệu cho: ${affectedNames.join(', ')}. Vui lòng giảm số lượng.`
            : affectedNames.length > 0
              ? `Các món sau hiện bếp không thể tiếp nhận: ${affectedNames.join(', ')}.`
              : rawMessage || 'Có món ăn trong giỏ tạm hết hàng.'
        );
      } else if (
        errorCode === 'TABLE_LOCKED' ||
        apiErr.status === 403 ||
        apiErr.status === 409
      ) {
        setErrorType('table_locked');
        setErrorMessage(
          errorCode === 'TABLE_LOCKED'
            ? 'Bàn này đang được nhân viên chuẩn bị hoặc dọn dẹp. Quý khách vui lòng liên hệ nhân viên để được sắp xếp bàn.'
            : rawMessage || 'Bàn hiện không thể nhận thêm đơn.'
        );
      } else {
        setErrorType('general');
        setErrorMessage(
          rawMessage || 'Không thể gửi đơn xuống bếp. Vui lòng thử lại.'
        );
      }
    }
  };

  const handleRemoveCartLine = (lineId: string, dishId: string) => {
    removeItem(lineId);
    const remainingItems = items.filter(
      (it) => getCartLineId(it.dish.id, it.selectedModifiers) !== lineId
    );
    const stillHasSameDish = remainingItems.some((it) => it.dish.id === dishId);
    if (!stillHasSameDish && unavailableDishes[dishId]) {
      const nextUnavailable = { ...unavailableDishes };
      delete nextUnavailable[dishId];
      setUnavailableDishes(nextUnavailable);
      const hasAnyUnavailableLeft = remainingItems.some(
        (it) => Boolean(nextUnavailable[it.dish.id])
      );
      if (!hasAnyUnavailableLeft && errorType === 'sold_out') {
        setErrorMessage(null);
        setErrorType(null);
      }
    }
  };

  const handleRemoveAllUnavailable = () => {
    const unavailableIds = new Set(Object.keys(unavailableDishes));
    for (const cartItem of items) {
      if (unavailableIds.has(cartItem.dish.id)) {
        removeItem(getCartLineId(cartItem.dish.id, cartItem.selectedModifiers));
      }
    }
    setUnavailableDishes({});
    if (errorType === 'sold_out') {
      setErrorMessage(null);
      setErrorType(null);
    }
  };

  if (!isMounted) {
    return (
      <div className="min-h-screen bg-[#fff8f6] text-[#1e1b1a] pb-28">
        <CustomerHeader
          title="Giỏ Hàng"
          subtitle="Đơn tạm tính tại bàn"
          tableNumber="Bàn ăn"
          showBack
        />
        <main className="mx-auto w-full max-w-md px-4 pt-4 space-y-4">
          <div className="rounded-2xl bg-white p-8 text-center shadow-2xs border border-[#dcc1b8]/40 animate-pulse space-y-3">
            <div className="mx-auto h-12 w-12 rounded-full bg-[#f5ecea]" />
            <div className="h-4 w-40 mx-auto rounded bg-[#f5ecea]" />
          </div>
        </main>
        <CustomerBottomNav activeTab="cart" cartCount={0} ordersCount={0} />
      </div>
    );
  }

  return (
    <div className="min-h-screen bg-[#fff8f6] text-[#1e1b1a] pb-28">
      <CustomerHeader
        title="Giỏ Hàng"
        subtitle={isSharedCartConnected ? 'Giỏ hàng nhóm thời gian thực' : 'Đơn tạm tính tại bàn'}
        tableNumber={displayTable}
        sessionPin={sessionPin}
        isHost={isTableHost}
        showBack
        onOpenCallStaff={() => setIsCallStaffOpen(true)}
      />

      <main className="mx-auto w-full max-w-md px-4 pt-4 space-y-4">
        {/* Session Status Banner */}
        <div className="flex items-center justify-between rounded-xl bg-[#f5ecea] p-3.5 shadow-2xs border border-[#dcc1b8]/40">
          <div className="flex min-w-0 items-center gap-3">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-[#ffdbcf] text-[#380d00]">
              {isSharedCartConnected ? (
                <Users className="h-5 w-5 text-[#9a401c]" />
              ) : (
                <Utensils className="h-5 w-5 text-[#9a401c]" />
              )}
            </div>
            <div className="min-w-0">
              <p className="truncate font-display text-sm font-bold text-[#1e1b1a]">
                {displayTable} • {isSharedCartConnected ? 'Giỏ hàng nhóm' : 'Đơn tạm tính'}
              </p>
              <p className="mt-0.5 flex items-center gap-1.5 text-xs text-[#56423c]">
                <span className={`h-1.5 w-1.5 rounded-full ${isSharedCartConnected ? 'bg-[#00873a] animate-pulse' : 'bg-[#00873a]'}`} />
                <span className="inline-flex items-center gap-1">
                  {isSharedCartConnected ? (
                    <>
                      <Wifi className="h-3 w-3 text-[#00873a]" />
                      Đồng bộ trực tiếp cả bàn
                    </>
                  ) : (
                    'Kết nối POS bếp trực tiếp'
                  )}
                </span>
              </p>
            </div>
          </div>
          <span className="ops-nums shrink-0 rounded-full bg-[#efe6e4] px-3 py-1 text-xs font-bold text-[#9a401c]">
            {cartCount} món
          </span>
        </div>

        {/* AC-05: Distributed Submit Lock Banner khi thành viên khác đang bấm gửi bếp */}
        {isLockedByOther && (
          <div
            role="status"
            className="flex items-center gap-2.5 rounded-xl bg-amber-50 border border-amber-300 p-3.5 text-xs text-amber-900 shadow-2xs"
          >
            <Lock className="h-4 w-4 shrink-0 text-amber-600 animate-pulse" />
            <div className="min-w-0 flex-1">
              <p className="font-bold">Đang gửi đơn xuống bếp...</p>
              <p className="text-[11px] text-amber-800">
                <strong>{submitLockedBy}</strong> đang xác nhận gửi giỏ nhóm xuống bếp. Giỏ hàng tạm khóa trong giây lát để tránh trùng đơn.
              </p>
            </div>
          </div>
        )}

        {/* SF-8: Thông báo lỗi đồng bộ thao tác giỏ hàng nhóm từ STOMP/REST */}
        {sharedCartError && (
          <div
            role="alert"
            className="flex items-start justify-between gap-2.5 rounded-xl bg-[#fff0eb] border border-[#ffb4a2] p-3.5 text-xs text-[#3e1308] shadow-2xs"
          >
            <div className="flex items-start gap-2.5 min-w-0">
              <AlertCircle className="h-4 w-4 shrink-0 mt-0.5 text-[#ba5831]" />
              <p className="leading-relaxed">{sharedCartError}</p>
            </div>
            <button
              type="button"
              aria-label="Đóng thông báo"
              onClick={clearSharedCartError}
              className="shrink-0 rounded-full p-1 text-[#89726a] hover:bg-[#ffdbcf]/60"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        )}

        {/* Error Alert UX: AC-07 */}
        {errorMessage && (
          <div
            className={`rounded-xl p-3.5 shadow-2xs border space-y-1.5 transition-all ${
              errorType === 'sold_out'
                ? 'bg-[#fff0eb] border-[#ffb4a2] text-[#3e1308]'
                : errorType === 'table_locked'
                ? 'bg-[#fff5e6] border-[#ffd599] text-[#4d2c00]'
                : 'bg-[#ffebee] border-[#ffcdd2] text-[#4c0505]'
            }`}
          >
            <div className="flex items-start gap-2.5">
              <AlertCircle
                className={`h-5 w-5 shrink-0 mt-0.5 ${
                  errorType === 'sold_out'
                    ? 'text-[#ba5831]'
                    : errorType === 'table_locked'
                    ? 'text-[#d97706]'
                    : 'text-[#d32f2f]'
                }`}
              />
              <div className="min-w-0 flex-1">
                <p className="text-xs font-bold">
                  {errorType === 'sold_out'
                    ? 'Món Ăn Tạm Hết Hàng'
                    : errorType === 'table_locked'
                    ? 'Bàn Không Thể Nhận Đơn'
                    : 'Gửi Bếp Chưa Thành Công'}
                </p>
                <p className="text-xs leading-relaxed mt-0.5">
                  {errorMessage}
                </p>
                {errorType === 'sold_out' && (
                  <div className="mt-1.5 space-y-2">
                    <p className="text-[11px] text-[#89442a]">
                      Các món còn lại trong giỏ hàng vẫn được giữ nguyên. Món bị hết đã được đánh dấu đỏ ở bên dưới.
                    </p>
                    {Object.keys(unavailableDishes).length > 0 && (
                      <button
                        type="button"
                        onClick={handleRemoveAllUnavailable}
                        className="inline-flex items-center gap-1.5 rounded-full bg-[#ba1a1a] hover:bg-[#991b1b] px-3 py-1 text-[11px] font-bold text-white shadow-xs active:scale-95 transition-transform"
                      >
                        <Trash2 className="h-3 w-3" />
                        <span>Xóa nhanh món không khả dụng</span>
                      </button>
                    )}
                  </div>
                )}
                {errorType === 'table_locked' && (
                  <button
                    type="button"
                    onClick={() => setIsCallStaffOpen(true)}
                    className="mt-2 inline-flex items-center gap-1.5 rounded-full bg-[#d97706] px-3 py-1 text-[11px] font-bold text-white shadow-xs active:scale-95 transition-transform"
                  >
                    Gọi Nhân Viên Hỗ Trợ
                  </button>
                )}
              </div>
            </div>
          </div>
        )}

        {/* Cart Items List */}
        {items.length === 0 ? (
          <div className="rounded-2xl bg-white p-8 text-center shadow-2xs border border-[#dcc1b8]/40 space-y-3">
            <p className="font-display text-base font-bold text-[#1e1b1a]">
              Giỏ hàng tạm tính đang trống
            </p>
            <p className="text-xs text-[#56423c]">
              Quý khách có thể chọn thêm các món đặc sản Phố Cổ hoặc xem lại các
              món đã gửi bếp.
            </p>
            <div className="flex flex-col gap-2 pt-2">
              <button
                type="button"
                onClick={() => router.push('/order')}
                className="min-h-[44px] w-full rounded-full bg-[#9a401c] py-2.5 text-xs font-bold text-white shadow-xs active:scale-95 transition-transform"
              >
                Khám phá Thực đơn
              </button>
              {placedCount > 0 && (
                <button
                  type="button"
                  onClick={() => router.push('/orders')}
                  className="min-h-[44px] w-full rounded-full bg-[#e7e1dd] py-2.5 text-xs font-bold text-[#1d1b19] active:scale-95 transition-transform"
                >
                  Xem món đã đặt ({placedCount} phần)
                </button>
              )}
            </div>
          </div>
        ) : (
          <div className="space-y-3">
            {items.map((item) => {
              const lineId = getCartLineId(
                item.dish.id,
                item.selectedModifiers
              );
              const unitPrice = getCartItemUnitPrice(item);
              const lineTotal = unitPrice * item.quantity;
              const isEditingThisNote = editingNoteLineId === lineId;
              const unavailableInfo = unavailableDishes[item.dish.id];

              return (
                <div
                  key={lineId}
                  className={`rounded-xl p-3.5 shadow-2xs border space-y-2.5 transition-colors ${
                    unavailableInfo
                      ? 'bg-rose-50/70 border-rose-400 ring-1 ring-rose-300'
                      : 'bg-white border-[#dcc1b8]/40'
                  }`}
                >
                  {unavailableInfo && (
                    <div className="flex items-center justify-between gap-2 rounded-lg bg-rose-100/90 px-2.5 py-1.5 text-[11px] font-bold text-rose-800 border border-rose-200">
                      <span className="flex items-center gap-1.5 truncate">
                        <AlertCircle className="h-3.5 w-3.5 shrink-0 text-rose-600" />
                        <span className="truncate">{unavailableInfo.reason}</span>
                      </span>
                      <button
                        type="button"
                        onClick={() => handleRemoveCartLine(lineId, item.dish.id)}
                        className="shrink-0 min-h-[44px] rounded-full bg-rose-600 hover:bg-rose-700 px-3.5 py-2 text-xs font-bold text-white active:scale-95 transition-transform"
                      >
                        Xóa món này
                      </button>
                    </div>
                  )}

                  <div className="flex items-start gap-3">
                    {/* eslint-disable-next-line @next/next/no-img-element */}
                    <img
                      src={item.dish.imageUrl || FALLBACK_DISH_IMAGE}
                      alt={item.dish.name}
                      loading="lazy"
                      onError={(e) => {
                        e.currentTarget.src = FALLBACK_DISH_IMAGE;
                      }}
                      className="h-20 w-20 shrink-0 rounded-lg object-cover bg-[#efe6e4]"
                    />

                    <div className="min-w-0 flex-1">
                      <div className="flex items-start justify-between gap-2">
                        <h3 className="truncate font-display text-sm font-bold text-[#1e1b1a]">
                          {item.dish.name}
                        </h3>
                        <button
                          type="button"
                          aria-label="Xóa dòng món"
                          onClick={() => handleRemoveCartLine(lineId, item.dish.id)}
                          className="p-1 text-[#615e5b] hover:text-[#ba1a1a] transition-colors"
                        >
                          <Trash2 className="h-4 w-4" />
                        </button>
                      </div>

                      <div className="ops-nums mt-0.5 font-display text-sm font-extrabold text-[#9a401c]">
                        {formatVND(lineTotal)}
                      </div>

                      {/* AC-04: Hiển thị nhãn người thêm món trong giỏ nhóm */}
                      {item.addedByName && (
                        <div className="mt-1 inline-flex items-center gap-1.5 rounded-full bg-[#f5ecea] px-2 py-0.5 text-[10px] font-semibold text-[#56423c]">
                          <span className="flex h-4 w-4 items-center justify-center rounded-full bg-[#9a401c] text-[9px] font-bold text-white uppercase">
                            {item.addedByName.charAt(0)}
                          </span>
                          <span>{item.addedByName} đã thêm</span>
                        </div>
                      )}

                      {item.quantity > 1 && (
                        <div className="ops-nums text-[11px] text-[#615e5b]">
                          {formatVND(unitPrice)} × {item.quantity} phần
                        </div>
                      )}

                      {item.selectedModifiers.length > 0 && (
                        <p className="mt-1 text-[11px] text-[#56423c]">
                          {item.selectedModifiers.map((m) => m.selected).join(' • ')}
                        </p>
                      )}

                      {item.note && !isEditingThisNote ? (
                        <div className="mt-1.5 flex items-center gap-1.5 rounded bg-[#f5ecea] px-2 py-1 text-[11px] text-[#56423c]">
                          <FileEdit className="h-3.5 w-3.5 text-[#9a401c] shrink-0" />
                          <span className="truncate">{item.note}</span>
                        </div>
                      ) : null}
                    </div>
                  </div>

                  {isEditingThisNote ? (
                    <div className="flex items-center gap-2 pt-1">
                      <input
                        type="text"
                        value={tempDishNote}
                        onChange={(e) => setTempDishNote(e.target.value)}
                        placeholder="Nhập ghi chú riêng cho món này..."
                        className="min-h-[44px] flex-1 rounded-lg bg-[#f5ecea] px-3 py-2 text-xs text-[#1e1b1a] focus:outline-none focus:ring-1 focus:ring-[#9a401c]"
                      />
                      <button
                        type="button"
                        onClick={() => {
                          updateItemNote(lineId, tempDishNote.trim());
                          setEditingNoteLineId(null);
                        }}
                        className="min-h-[44px] rounded-lg bg-[#9a401c] px-4 py-2 text-xs font-bold text-white"
                      >
                        Lưu
                      </button>
                    </div>
                  ) : null}

                  <div className="flex items-center justify-between pt-1">
                    <button
                      type="button"
                      onClick={() => {
                        setEditingNoteLineId(lineId);
                        setTempDishNote(item.note || '');
                      }}
                      className="flex items-center gap-1 text-xs font-medium text-[#615e5b] hover:text-[#9a401c] transition-colors"
                    >
                      <FileEdit className="h-3.5 w-3.5" />
                      <span>{item.note ? 'Đổi ghi chú' : 'Thêm ghi chú'}</span>
                    </button>

                    <div className="flex items-center rounded-full bg-[#f5ecea] p-0.5 shadow-inner">
                      <button
                        type="button"
                        aria-label="Giảm số lượng"
                        onClick={() => updateQuantity(lineId, -1)}
                        className="flex h-11 w-11 items-center justify-center rounded-full bg-white text-[#1e1b1a] shadow-2xs active:scale-90 transition-transform"
                      >
                        <Minus className="h-4 w-4" />
                      </button>
                      <span className="ops-nums w-8 text-center text-xs font-bold text-[#1e1b1a]">
                        {item.quantity}
                      </span>
                      <button
                        type="button"
                        aria-label="Tăng số lượng"
                        onClick={() => updateQuantity(lineId, 1)}
                        className="flex h-11 w-11 items-center justify-center rounded-full bg-white text-[#1e1b1a] shadow-2xs active:scale-90 transition-transform"
                      >
                        <Plus className="h-4 w-4" />
                      </button>
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        )}

        {/* Food Allergy Alert Section (B2 KDS) */}
        <div className="rounded-xl bg-white p-3.5 shadow-2xs border border-[#dcc1b8]/40 space-y-2">
          <div className="flex items-center justify-between">
            <label
              htmlFor="table-allergy-note"
              className="flex items-center gap-1.5 text-xs font-bold text-[#ba1a1a]"
            >
              <AlertCircle className="h-4 w-4 text-[#ba1a1a]" />
              <span>Cảnh báo dị ứng thực phẩm (Bếp &amp; KDS chú ý)</span>
            </label>
            <span className="text-[11px] text-[#615e5b]">Tùy chọn</span>
          </div>
          <input
            id="table-allergy-note"
            type="text"
            value={tableAllergyNote}
            onChange={(e) => setTableAllergyNote(e.target.value)}
            onBlur={(e) => setTableAllergyNote(e.target.value, true)}
            placeholder="VD: Dị ứng đậu phộng/lạc, hải sản, không ăn cay, kiêng mì chính..."
            className="w-full rounded-lg bg-[#f5ecea] p-2.5 text-xs text-[#1e1b1a] placeholder:text-[#615e5b] focus:bg-white focus:outline-none focus:ring-1 focus:ring-[#ba1a1a]"
          />
        </div>

        {/* General Table Note Section */}
        <div className="rounded-xl bg-white p-3.5 shadow-2xs border border-[#dcc1b8]/40 space-y-2">
          <div className="flex items-center justify-between">
            <label
              htmlFor="table-general-note"
              className="flex items-center gap-1.5 text-xs font-bold text-[#1e1b1a]"
            >
              <Utensils className="h-4 w-4 text-[#9a401c]" />
              <span>Ghi chú chung cho đầu bếp &amp; quầy bar</span>
            </label>
            <span className="text-[11px] text-[#615e5b]">Tùy chọn</span>
          </div>

          <textarea
            id="table-general-note"
            rows={2}
            value={customerNotes}
            onChange={(e) => setNotes(e.target.value)}
            onBlur={(e) => setNotes(e.target.value, true)}
            placeholder="VD: Mang đồ uống lên trước giúp em, làm ít cay cho trẻ nhỏ..."
            className="w-full resize-none rounded-lg bg-[#f5ecea] p-2.5 text-xs text-[#1e1b1a] placeholder:text-[#615e5b] focus:bg-white focus:outline-none focus:ring-1 focus:ring-[#9a401c]"
          />

          <div className="flex items-center gap-2 overflow-x-auto [scrollbar-width:none] [&::-webkit-scrollbar]:hidden pb-1">
            {[
              {
                label: 'Lên nước trước',
                value: 'Mang đồ uống lên trước giúp em',
                icon: Coffee,
              },
              {
                label: 'Không hành',
                value: 'Không bỏ hành lá',
                icon: Leaf,
              },
              {
                label: 'Thêm bát thìa',
                value: 'Cho thêm bát thìa trẻ em',
                icon: Utensils,
              },
            ].map((chip) => {
              const ChipIcon = chip.icon;
              return (
                <button
                  key={chip.label}
                  type="button"
                  onClick={() => setNotes(chip.value, true)}
                  className="shrink-0 flex items-center gap-1.5 rounded-full bg-[#f5ecea] hover:bg-[#efe6e4] px-3 py-1 text-[11px] font-medium text-[#56423c] transition-colors"
                >
                  <ChipIcon className="h-3 w-3 text-[#9a401c]" />
                  <span>{chip.label}</span>
                </button>
              );
            })}
          </div>
        </div>

        {/* Action & Summary Card */}
        <div className="rounded-xl bg-white p-3.5 shadow-2xs border border-[#dcc1b8]/40 space-y-2.5">
          {items.length > 0 && (
            <div className="flex items-center justify-between pb-1">
              <span className="text-xs font-medium text-[#56423c]">
                Tạm tính giỏ hiện tại ({cartCount} món):
              </span>
              <span className="ops-nums font-display text-base font-extrabold text-[#9a401c]">
                {formatVND(cartTotal)}
              </span>
            </div>
          )}

          {/* Primary Confirm & Send to Kitchen Button */}
          <button
            type="button"
            disabled={items.length === 0 || isSubmitting || isLockedByOther}
            onClick={openConfirmSubmitModal}
            className={`flex min-h-[58px] w-full items-center justify-between rounded-full px-5 py-2.5 text-white shadow-md transition-all active:scale-[0.98] disabled:opacity-50 ${
              isSubmittedSuccess
                ? 'bg-[#00873a]'
                : 'bg-[#9a401c] hover:bg-[#ba5831]'
            }`}
          >
            {isLockedByOther ? (
              <div className="flex w-full items-center justify-center gap-2 text-xs font-bold">
                <Lock className="h-4 w-4" />
                <span>Đang gửi đơn xuống bếp...</span>
              </div>
            ) : isSubmitting ? (
              <div className="flex w-full items-center justify-center gap-2 text-xs font-bold">
                <RefreshCw className="h-4 w-4 animate-spin" />
                <span>Đang gửi tới Bếp &amp; Quầy bar...</span>
              </div>
            ) : isSubmittedSuccess ? (
              <div className="flex w-full items-center justify-center gap-2 text-xs font-bold">
                <CheckCircle2 className="h-5 w-5" />
                <span>Đã gửi bếp thành công!</span>
              </div>
            ) : (
              <>
                <div className="flex flex-col items-start text-left">
                  <div className="flex items-center gap-1.5">
                    <Utensils className="h-4 w-4" />
                    <span className="text-sm font-bold">
                      Gửi Bếp Thực Hiện
                    </span>
                  </div>
                </div>
                <ArrowRight className="h-5 w-5" />
              </>
            )}
          </button>

          {/* Request Bill / View Receipt Link */}
          {placedCount > 0 && (
            <button
              type="button"
              onClick={() => router.push('/checkout')}
              className="flex w-full items-center justify-between gap-2.5 rounded-xl bg-[#fbf2f0] hover:bg-[#f5ecea] p-3 text-left transition-colors active:scale-[0.98]"
            >
              <div className="flex min-w-0 items-center gap-2.5">
                <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-[#7ffc97] text-[#002109]">
                  <CreditCard className="h-5 w-5" />
                </div>
                <div className="min-w-0">
                  <p className="truncate text-xs font-bold text-[#1e1b1a]">
                    Yêu cầu thanh toán / Xem hóa đơn
                  </p>
                  <p className="truncate text-[11px] text-[#615e5b]">
                    Đối chiếu {placedCount} phần đã đặt và chọn phương thức thanh toán
                  </p>
                </div>
              </div>
              <ChevronRight className="h-4 w-4 text-[#615e5b] shrink-0" />
            </button>
          )}

          {/* Add More Dishes Button */}
          <button
            type="button"
            onClick={() => router.push('/order')}
            className="flex h-11 w-full items-center justify-center gap-1.5 rounded-full bg-[#e7e1dd] hover:bg-[#e9e1df] text-xs font-bold text-[#1d1b19] active:scale-[0.98] transition-all"
          >
            <Plus className="h-4 w-4 text-[#9a401c]" />
            <span>Thêm món khác</span>
          </button>
        </div>

        {/* Operational Info Note */}
        <div className="flex items-center gap-2.5 rounded-xl bg-[#f5ecea] p-3">
          <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-[#7ffc97] text-[#002109]">
            <CheckCircle2 className="h-4 w-4" />
          </div>
          <p className="text-[11px] leading-relaxed text-[#56423c]">
            Quý khách có thể thoải mái gọi món nhiều lần. Tiền chỉ được tính
            tổng hợp khi quý khách bấm Yêu cầu thanh toán.
          </p>
        </div>
      </main>

      {/* Risk Matrix #4: Popup xác nhận đếm ngược 3 giây khi gửi bếp cho cả bàn */}
      {confirmSubmitOpen && (
        <div
          role="dialog"
          aria-modal="true"
          onClick={() => {
            if (!isSubmitting) setConfirmSubmitOpen(false);
          }}
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-xs p-4"
        >
          <div
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-sm rounded-3xl bg-white p-6 shadow-2xl border border-[#dcc1b8]/60 space-y-4 text-center"
          >
            <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-full bg-[#ffdbcf] text-[#9a401c]">
              <Utensils className="h-6 w-6" />
            </div>
            <h3 className="font-display text-base font-bold text-[#1e1b1a]">
              Xác nhận gửi đơn xuống bếp?
            </h3>
            <p className="text-xs leading-relaxed text-[#56423c]">
              Bạn đang gửi <strong>{cartCount} món</strong> ({formatVND(cartTotal)}) cho cả{' '}
              <strong>{displayTable}</strong>. Bấm xác nhận để chuyển thẳng tới Bếp &amp; Quầy bar.
            </p>
            <div className="flex flex-col gap-2 pt-1">
              <button
                type="button"
                disabled={confirmCountdown > 0 || isSubmitting}
                onClick={handleSubmitKitchen}
                className="flex min-h-[48px] w-full items-center justify-center gap-2 rounded-full bg-[#9a401c] hover:bg-[#ba5831] px-5 py-3 text-sm font-bold text-white shadow-md active:scale-[0.98] disabled:opacity-50 disabled:cursor-not-allowed transition-all"
              >
                {confirmCountdown > 0 ? (
                  <span className="ops-nums">Xác nhận gửi bếp ({confirmCountdown}s)</span>
                ) : (
                  <span>Xác nhận gửi bếp ngay</span>
                )}
              </button>
              <button
                type="button"
                onClick={() => setConfirmSubmitOpen(false)}
                className="min-h-[44px] w-full rounded-full text-xs font-semibold text-[#56423c] hover:bg-[#f5ecea]"
              >
                Chờ bạn chọn thêm
              </button>
            </div>
          </div>
        </div>
      )}

      <CallStaffSheet
        isOpen={isCallStaffOpen}
        tableNumber={displayTable}
        onClose={() => setIsCallStaffOpen(false)}
      />

      <CustomerBottomNav
        activeTab="cart"
        cartCount={cartCount}
        ordersCount={placedCount}
      />
    </div>
  );
}
