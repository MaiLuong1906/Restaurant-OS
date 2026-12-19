'use client';

import { useState, useEffect, useRef } from 'react';
import { useCartStore } from '@/stores/useCartStore';
import {
  customerMenuService,
  extractCooldownSecondsFromError,
  isUuid,
} from '@/services/customerMenuService';
import { generateIdempotencyKey } from '@/lib/utils';
import {
  STAFF_QUICK_REQUESTS,
  triggerHaptic,
} from '@/lib/customer-menu-data';
import {
  Utensils,
  Coffee,
  Sparkles,
  Clock,
  Flame,
  MessageCircle,
  BellRing,
  PhoneCall,
  CheckCircle2,
  Zap,
  X,
  FileEdit,
  Loader2,
  AlertCircle,
} from 'lucide-react';

export interface CallStaffSheetProps {
  isOpen: boolean;
  tableNumber: string;
  tableId?: string | null;
  onClose: () => void;
}

export function CallStaffSheet({
  isOpen,
  tableNumber,
  tableId,
  onClose,
}: CallStaffSheetProps) {
  const storeTableId = useCartStore((s) => s.tableId);
  const effectiveTableId = tableId ?? storeTableId;

  const [selectedRequests, setSelectedRequests] = useState<string[]>([]);
  const [customNote, setCustomNote] = useState('');
  const [isSubmitted, setIsSubmitted] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [cooldownLeft, setCooldownLeft] = useState(0);
  const [submittedSummary, setSubmittedSummary] = useState<string | null>(null);
  const pendingIdempotencyKeyRef = useRef<string | null>(null);

  useEffect(() => {
    if (!isOpen) return;
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onClose();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isOpen, onClose]);

  useEffect(() => {
    if (cooldownLeft <= 0) return;
    const timer = setInterval(() => {
      setCooldownLeft((prev) => {
        if (prev <= 1) {
          setErrorMessage(null);
          return 0;
        }
        return prev - 1;
      });
    }, 1000);
    return () => clearInterval(timer);
  }, [cooldownLeft]);

  if (!isOpen) return null;

  const toggleRequest = (requestText: string) => {
    triggerHaptic(15);
    pendingIdempotencyKeyRef.current = null;
    setErrorMessage(null);
    setSelectedRequests((prev) =>
      prev.includes(requestText)
        ? prev.filter((r) => r !== requestText)
        : [...prev, requestText]
    );
  };

  const handleSendRequest = async () => {
    if (isSubmitting || cooldownLeft > 0) return;
    triggerHaptic(25);
    setErrorMessage(null);

    if (!effectiveTableId || !isUuid(effectiveTableId)) {
      setErrorMessage(
        'Vui lòng quét mã QR tại bàn ăn để hệ thống xác định vị trí phục vụ.'
      );
      return;
    }

    const idempotencyKey =
      pendingIdempotencyKeyRef.current || generateIdempotencyKey();
    pendingIdempotencyKeyRef.current = idempotencyKey;

    setIsSubmitting(true);
    try {
      const response = await customerMenuService.callStaff(
        effectiveTableId,
        {
          tags: selectedRequests,
          note: customNote.trim() || null,
        },
        idempotencyKey
      );
      pendingIdempotencyKeyRef.current = null;
      setSubmittedSummary(response.summary || null);
      setIsSubmitted(true);
    } catch (err: unknown) {
      const apiErr = err as { status?: number; message?: string };
      if (apiErr.status === 429) {
        pendingIdempotencyKeyRef.current = null;
        const seconds = extractCooldownSecondsFromError(err, 60);
        setCooldownLeft(seconds);
        setErrorMessage(
          apiErr.message ||
            `Yêu cầu vừa được gửi. Vui lòng đợi ${seconds} giây trước khi gửi lại.`
        );
      } else if (
        typeof apiErr.status === 'number' &&
        apiErr.status >= 400 &&
        apiErr.status < 500
      ) {
        pendingIdempotencyKeyRef.current = null;
        setErrorMessage(
          apiErr.message ||
            'Không thể gửi yêu cầu hỗ trợ lúc này. Vui lòng quét lại mã QR bàn.'
        );
      } else {
        // Lỗi mạng / 5xx: giữ nguyên idempotencyKey để khách bấm thử lại không bị nhân đôi
        setErrorMessage(
          apiErr.message && apiErr.message !== 'Failed to fetch'
            ? apiErr.message
            : 'Kết nối mạng chập chờn. Vui lòng bấm gửi lại.'
        );
      }
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleSendAnotherRequest = () => {
    pendingIdempotencyKeyRef.current = null;
    setSelectedRequests([]);
    setCustomNote('');
    setSubmittedSummary(null);
    setErrorMessage(null);
    setIsSubmitted(false);
  };

  const handleDismissAll = () => {
    setSubmittedSummary(null);
    setErrorMessage(null);
    setIsSubmitted(false);
    onClose();
  };

  const renderIcon = (iconName: string, isSelected: boolean) => {
    const className = `h-4 w-4 ${isSelected ? 'text-white' : 'text-[#9a401c]'}`;
    switch (iconName) {
      case 'utensils':
        return <Utensils className={className} />;
      case 'coffee':
        return <Coffee className={className} />;
      case 'sparkles':
        return <Sparkles className={className} />;
      case 'clock':
        return <Clock className={className} />;
      case 'flame':
        return <Flame className={className} />;
      default:
        return <MessageCircle className={className} />;
    }
  };

  const summaryItems = [
    ...selectedRequests,
    ...(customNote.trim() ? [customNote.trim()] : []),
  ];
  const summaryText =
    summaryItems.length > 0
      ? summaryItems.join(', ')
      : `Hỗ trợ tổng quát tại ${tableNumber}`;

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Gọi nhân viên hỗ trợ"
      onClick={onClose}
      className="fixed inset-0 z-[60] flex flex-col justify-end bg-[#1e1b1a]/60 backdrop-blur-xs"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="mx-auto flex max-h-[90vh] w-full max-w-md flex-col overflow-hidden rounded-t-3xl bg-[#fff8f6] text-[#1e1b1a] shadow-2xl"
      >
        {/* Header Bar */}
        <div className="flex items-center justify-between border-b border-[#dcc1b8]/50 px-4 py-3.5">
          <div className="flex items-center gap-2">
            <h2 className="font-display text-base font-bold text-[#1e1b1a]">
              Gọi Nhân Viên Hỗ Trợ
            </h2>
            <span className="rounded-full bg-[#ffdbcf] px-2.5 py-0.5 text-xs font-bold text-[#380d00]">
              {tableNumber}
            </span>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng"
            className="flex h-9 w-9 items-center justify-center rounded-full bg-[#efe6e4] text-[#1e1b1a] hover:bg-[#e9e1df] active:scale-95 transition-transform"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {/* Content Body */}
        <div className="flex-1 overflow-y-auto px-4 py-4 space-y-4">
          {/* Ambient Banner */}
          <div className="relative overflow-hidden rounded-2xl bg-gradient-to-r from-[#342f2e] via-[#56423c] to-[#9a401c] p-4 text-white shadow-sm">
            <div className="flex items-center gap-1.5 text-xs font-semibold text-[#7ffc97]">
              <span className="h-2 w-2 rounded-full bg-[#7ffc97]" />
              <span>Đội ngũ phục vụ trực sẵn</span>
            </div>
            <p className="mt-1 font-display text-base font-bold">
              {tableNumber} • Tầng 1 (Khu Tràng Tiền)
            </p>
            <p className="mt-0.5 text-xs text-white/80">
              Chọn nhu cầu bên dưới để nhân viên mang đúng vật phẩm ngay
            </p>
          </div>

          {/* 6 Quick Request Tags */}
          <div>
            <div className="mb-2 flex items-center justify-between px-1">
              <span className="text-xs font-bold uppercase tracking-wider text-[#56423c]">
                Chọn yêu cầu phổ biến (1 chạm)
              </span>
              <span className="text-xs font-semibold text-[#9a401c]">
                Đã chọn {selectedRequests.length}
              </span>
            </div>

            <div className="grid grid-cols-2 gap-2.5">
              {STAFF_QUICK_REQUESTS.map((tag) => {
                const isSelected = selectedRequests.includes(tag.requestText);
                return (
                  <button
                    key={tag.id}
                    type="button"
                    onClick={() => toggleRequest(tag.requestText)}
                    className={`flex flex-col items-start rounded-xl p-3 text-left shadow-xs transition-transform active:scale-[0.98] ${
                      isSelected
                        ? 'bg-[#9a401c] text-white ring-2 ring-[#9a401c]/30'
                        : 'bg-white text-[#1e1b1a] border border-[#dcc1b8]/40 hover:bg-[#fbf2f0]'
                    }`}
                  >
                    <div
                      className={`mb-2 flex h-8 w-8 items-center justify-center rounded-full ${
                        isSelected ? 'bg-[#ba5831]' : 'bg-[#f5ecea]'
                      }`}
                    >
                      {renderIcon(tag.iconName, isSelected)}
                    </div>
                    <span className="text-xs font-bold leading-snug">
                      {tag.title}
                    </span>
                    <span
                      className={`mt-0.5 text-[11px] ${
                        isSelected ? 'text-[#ffdbcf]' : 'text-[#56423c]'
                      }`}
                    >
                      {tag.subtitle}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>

          {/* Custom Request Input */}
          <div className="rounded-xl bg-white p-3.5 shadow-xs border border-[#dcc1b8]/40">
            <div className="mb-2 flex items-center justify-between">
              <label
                htmlFor="custom-staff-note"
                className="flex items-center gap-1.5 text-xs font-bold text-[#1e1b1a]"
              >
                <FileEdit className="h-4 w-4 text-[#9a401c]" />
                <span>Yêu cầu riêng biệt khác</span>
              </label>
              <span className="text-[11px] text-[#56423c]">Không bắt buộc</span>
            </div>
            <textarea
              id="custom-staff-note"
              rows={2}
              value={customNote}
              onChange={(e) => {
                pendingIdempotencyKeyRef.current = null;
                setCustomNote(e.target.value);
              }}
              placeholder="Ví dụ: Xin thêm 1 ghế trẻ em, nước canh bớt ngọt..."
              className="w-full resize-none rounded-lg bg-[#fbf2f0] p-2.5 text-xs text-[#1e1b1a] placeholder:text-[#89726a] focus:outline-none focus:ring-1 focus:ring-[#9a401c]"
            />
          </div>

          {errorMessage ? (
            <div
              role="alert"
              className="flex items-start gap-2 rounded-xl border border-amber-300 bg-amber-50 p-3 text-xs font-semibold text-amber-900"
            >
              <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-amber-700" />
              <div className="min-w-0 flex-1 leading-snug">
                <p>{errorMessage}</p>
                {cooldownLeft > 0 ? (
                  <p className="ops-nums mt-0.5 text-[11px] font-bold text-[#9a401c]">
                    Có thể gửi lại sau: {cooldownLeft} giây
                  </p>
                ) : null}
              </div>
            </div>
          ) : null}

          {/* 60-second SLA Assurance */}
          <div className="flex items-center gap-3 rounded-xl bg-[#fbf2f0] p-3 border border-[#dcc1b8]/40">
            <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-[#7ffc97] text-[#002109]">
              <Zap className="h-4 w-4" />
            </div>
            <div className="min-w-0">
              <p className="text-xs font-bold text-[#1e1b1a]">
                Cam kết có mặt trong vòng 60 giây
              </p>
              <p className="truncate text-[11px] text-[#56423c]">
                Thông báo được chuyển trực tiếp tới thiết bị nhân viên tầng 1
              </p>
            </div>
          </div>

          {/* Primary Submit CTA */}
          <button
            type="button"
            disabled={isSubmitting || cooldownLeft > 0}
            onClick={handleSendRequest}
            className="flex min-h-[48px] w-full items-center justify-center gap-2 rounded-full bg-[#9a401c] py-3.5 text-sm font-bold text-white shadow-md hover:bg-[#ba5831] active:scale-[0.98] disabled:opacity-60 disabled:cursor-not-allowed transition-all"
          >
            {isSubmitting ? (
              <>
                <Loader2 className="h-4 w-4 animate-spin" />
                <span>Đang gửi yêu cầu...</span>
              </>
            ) : cooldownLeft > 0 ? (
              <>
                <Clock className="h-4 w-4" />
                <span className="ops-nums">
                  Đợi {cooldownLeft}s để gửi yêu cầu mới
                </span>
              </>
            ) : (
              <>
                <BellRing className="h-4 w-4" />
                <span>Gửi Yêu Cầu Hỗ Trợ</span>
              </>
            )}
          </button>

          {/* Direct Support Strip */}
          <div className="flex items-center justify-between rounded-xl bg-white p-3.5 shadow-xs border border-[#dcc1b8]/40">
            <div className="flex items-center gap-2.5">
              <div className="flex h-9 w-9 items-center justify-center rounded-full bg-[#efe6e4] text-[#1e1b1a]">
                <PhoneCall className="h-4 w-4" />
              </div>
              <div>
                <p className="text-xs font-bold text-[#1e1b1a]">
                  Cần hỗ trợ trực tiếp tại quầy?
                </p>
                <p className="text-[11px] text-[#56423c]">
                  Quầy lễ tân Tầng 1 • Khu Tràng Tiền
                </p>
              </div>
            </div>
            <span className="rounded-full bg-[#e7e1dd] px-3 py-1.5 text-[11px] font-bold text-[#1d1b19]">
              Trực 24/7
            </span>
          </div>
        </div>

        {/* Confirmation Overlay when Submitted */}
        {isSubmitted ? (
          <div className="absolute inset-0 z-50 flex items-center justify-center bg-[#1e1b1a]/65 p-4 backdrop-blur-xs">
            <div className="w-full max-w-sm rounded-2xl bg-white p-6 text-center shadow-xl">
              <div className="mx-auto mb-3 flex h-14 w-14 items-center justify-center rounded-full bg-[#7ffc97] text-[#002109]">
                <CheckCircle2 className="h-8 w-8" />
              </div>
              <h3 className="font-display text-lg font-bold text-[#1e1b1a]">
                Đã Tiếp Nhận Yêu Cầu!
              </h3>
              <p className="mt-1 text-xs text-[#56423c]">
                Nhân viên khu vực Tầng 1 đang di chuyển đến{' '}
                <strong className="font-bold text-[#9a401c]">
                  {tableNumber}
                </strong>
                .
              </p>

              <div className="my-4 rounded-xl bg-[#fbf2f0] p-3 text-left">
                <div className="flex items-center gap-1.5 text-xs font-bold text-[#006b2c]">
                  <Clock className="h-4 w-4" />
                  <span>Thời gian ước tính: ~45 giây</span>
                </div>
                <p className="mt-1 text-xs text-[#56423c] line-clamp-2">
                  Nội dung: {submittedSummary || summaryText}
                </p>
              </div>

              <div className="space-y-2">
                <button
                  type="button"
                  onClick={handleDismissAll}
                  className="min-h-[46px] w-full rounded-full bg-[#9a401c] py-2.5 text-xs font-bold text-white active:scale-95 transition-transform"
                >
                  Quay lại bàn ăn
                </button>
                <button
                  type="button"
                  onClick={handleSendAnotherRequest}
                  className="min-h-[40px] w-full rounded-full py-2 text-xs font-semibold text-[#56423c] hover:text-[#9a401c] active:scale-95 transition-transform"
                >
                  Gửi thêm yêu cầu khác
                </button>
              </div>
            </div>
          </div>
        ) : null}
      </div>
    </div>
  );
}
