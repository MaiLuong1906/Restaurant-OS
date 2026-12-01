'use client';

import { useState, useEffect, useRef } from 'react';
import { Lock, Users, ShieldCheck, AlertCircle, Loader2, KeyRound } from 'lucide-react';
import { customerMenuService } from '@/services/customerMenuService';
import { generateIdempotencyKey } from '@/lib/utils';

export interface TablePinModalProps {
  isOpen: boolean;
  tableId: string;
  tableNumber: string;
  deviceId: string;
  tableToken?: string;
  /** Số giây khóa còn lại trả về từ GET /session-status (giữ đồng bộ ngay cả sau F5) */
  initialLockoutSeconds?: number;
  onSuccess: (params: { sessionToken: string; customerName: string }) => void;
  onCancel?: () => void;
}

function getLockoutStorageKey(tableId: string, deviceId: string): string {
  return `pho-co-pin-lockout:${tableId}:${deviceId}`;
}

function readStoredLockoutSeconds(tableId: string, deviceId: string): number {
  if (typeof window === 'undefined') return 0;
  try {
    const raw = window.sessionStorage.getItem(getLockoutStorageKey(tableId, deviceId));
    if (!raw) return 0;
    const untilMs = Number(raw);
    if (!Number.isFinite(untilMs)) return 0;
    const left = Math.ceil((untilMs - Date.now()) / 1000);
    if (left <= 0) {
      window.sessionStorage.removeItem(getLockoutStorageKey(tableId, deviceId));
      return 0;
    }
    return left;
  } catch {
    return 0;
  }
}

function writeStoredLockoutSeconds(tableId: string, deviceId: string, seconds: number) {
  if (typeof window === 'undefined') return;
  try {
    const key = getLockoutStorageKey(tableId, deviceId);
    if (seconds > 0) {
      window.sessionStorage.setItem(key, String(Date.now() + seconds * 1000));
    } else {
      window.sessionStorage.removeItem(key);
    }
  } catch {
    // Ignore storage error
  }
}

function extractSecondsFromMessage(message?: string | null): number | null {
  if (!message) return null;
  const match = message.match(/(\d+)\s*giây/i);
  if (!match) return null;
  const parsed = Number(match[1]);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
}

/**
 * Modal nhập mã PIN 4 số dành cho thành viên thứ 2 trở đi quét QR cùng bàn (AC-02).
 * - Đồng bộ chính xác thời gian khóa (lockoutSeconds) từ Backend + sessionStorage sau khi F5.
 * - Chỉ hiển thị 1 bộ đếm giây duy nhất, không lệch thời gian giữa thông báo và nút bấm.
 * - Nếu để trống tên, Backend tự cấp tên ngắn gọn "Khách 2", "Khách 3"...
 */
export function TablePinModal({
  isOpen,
  tableId,
  tableNumber,
  deviceId,
  tableToken,
  initialLockoutSeconds = 0,
  onSuccess,
  onCancel,
}: TablePinModalProps) {
  const [digits, setDigits] = useState<string[]>(['', '', '', '']);
  const [customerName, setCustomerName] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [lockoutSeconds, setLockoutSeconds] = useState(0);

  const inputRefs = useRef<(HTMLInputElement | null)[]>([]);

  // Khi mở Modal hoặc nhận initialLockoutSeconds từ /session-status: khóa ngay nếu còn thời gian chờ
  useEffect(() => {
    if (!isOpen) return;

    const storedLeft = readStoredLockoutSeconds(tableId, deviceId);
    const effectiveLockout = Math.max(initialLockoutSeconds || 0, storedLeft);

    setDigits(['', '', '', '']);
    if (effectiveLockout > 0) {
      setLockoutSeconds(effectiveLockout);
      writeStoredLockoutSeconds(tableId, deviceId, effectiveLockout);
      setErrorMessage(null);
    } else {
      setLockoutSeconds(0);
      setErrorMessage(null);
      setTimeout(() => {
        inputRefs.current[0]?.focus();
      }, 100);
    }
  }, [isOpen, tableId, deviceId, initialLockoutSeconds]);

  // Đếm ngược duy nhất từng giây
  useEffect(() => {
    if (lockoutSeconds <= 0) return;
    const timer = setInterval(() => {
      setLockoutSeconds((prev) => {
        if (prev <= 1) {
          writeStoredLockoutSeconds(tableId, deviceId, 0);
          setTimeout(() => inputRefs.current[0]?.focus(), 50);
          return 0;
        }
        return prev - 1;
      });
    }, 1000);
    return () => clearInterval(timer);
  }, [lockoutSeconds, tableId, deviceId]);

  // S5: Cho phép đóng modal bằng phím Escape khi không đang gửi yêu cầu
  useEffect(() => {
    if (!isOpen || !onCancel) return;
    const handleEscape = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && !submitting) {
        onCancel();
      }
    };
    window.addEventListener('keydown', handleEscape);
    return () => window.removeEventListener('keydown', handleEscape);
  }, [isOpen, submitting, onCancel]);

  if (!isOpen) return null;

  const pinValue = digits.join('');
  const isLocked = lockoutSeconds > 0;
  const canSubmit = pinValue.length === 4 && !submitting && !isLocked;

  const handleDigitChange = (index: number, raw: string) => {
    const cleaned = raw.replace(/\D/g, '');
    if (!cleaned) {
      const next = [...digits];
      next[index] = '';
      setDigits(next);
      return;
    }

    if (cleaned.length >= 4) {
      const next = cleaned.slice(0, 4).split('');
      setDigits(next);
      setErrorMessage(null);
      inputRefs.current[3]?.focus();
      return;
    }

    const next = [...digits];
    next[index] = cleaned.slice(-1);
    setDigits(next);
    setErrorMessage(null);

    if (index < 3) {
      inputRefs.current[index + 1]?.focus();
    }
  };

  const handleKeyDown = (index: number, e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Backspace' && !digits[index] && index > 0) {
      inputRefs.current[index - 1]?.focus();
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!canSubmit) return;

    setSubmitting(true);
    setErrorMessage(null);

    const trimmedName = customerName.trim();
    const idempotencyKey = generateIdempotencyKey();

    try {
      const res = await customerMenuService.joinTableSession(
        tableId,
        {
          pin: pinValue,
          deviceId,
          customerName: trimmedName || undefined,
          idempotencyKey,
        },
        tableToken,
        idempotencyKey
      );

      if (res.success) {
        writeStoredLockoutSeconds(tableId, deviceId, 0);
        onSuccess({
          sessionToken: res.sessionToken,
          customerName: res.assignedName || trimmedName || 'Khách',
        });
      }
    } catch (err: unknown) {
      const apiErr = err as { status?: number; message?: string };
      if (apiErr.status === 429) {
        const parsedSec = extractSecondsFromMessage(apiErr.message) ?? 30;
        setLockoutSeconds(parsedSec);
        writeStoredLockoutSeconds(tableId, deviceId, parsedSec);
        setErrorMessage(null);
      } else {
        setErrorMessage(
          apiErr.message || 'Mã PIN không chính xác. Vui lòng hỏi người mở bàn.'
        );
      }
      setDigits(['', '', '', '']);
      if (apiErr.status !== 429) {
        setTimeout(() => inputRefs.current[0]?.focus(), 50);
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="table-pin-modal-title"
      onClick={() => {
        if (!submitting) onCancel?.();
      }}
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-xs p-4 animate-in fade-in duration-150"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="w-full max-w-sm rounded-3xl bg-white p-6 shadow-2xl border border-[#dcc1b8]/60 space-y-5"
      >
        <div className="flex flex-col items-center text-center space-y-2">
          <div className="flex h-14 w-14 items-center justify-center rounded-2xl bg-[#ffdbcf] text-[#9a401c] shadow-xs">
            <KeyRound className="h-7 w-7" />
          </div>
          <div className="inline-flex items-center gap-1.5 rounded-full bg-[#f5ecea] px-3 py-0.5 text-[11px] font-bold text-[#9a401c]">
            <Users className="h-3.5 w-3.5" />
            <span>Giỏ Hàng Nhóm • {tableNumber}</span>
          </div>
          <h2
            id="table-pin-modal-title"
            className="font-display text-lg font-bold text-[#1e1b1a]"
          >
            Nhập Mã Mời Bàn (4 Số)
          </h2>
          <p className="text-xs leading-relaxed text-[#56423c]">
            Bàn này đã có chủ bàn đang mở phiên gọi món. Vui lòng nhập mã PIN 4
            số hiển thị trên máy của chủ bàn để cùng gọi món.
          </p>
        </div>

        <form onSubmit={handleSubmit} className="space-y-4">
          {/* 4-digit PIN inputs */}
          <div className="flex items-center justify-center gap-3">
            {digits.map((digit, idx) => (
              <input
                key={idx}
                ref={(el) => {
                  inputRefs.current[idx] = el;
                }}
                type="text"
                inputMode="numeric"
                pattern="[0-9]*"
                maxLength={4}
                aria-label={`Chữ số PIN thứ ${idx + 1}`}
                disabled={submitting || isLocked}
                value={digit}
                onChange={(e) => handleDigitChange(idx, e.target.value)}
                onKeyDown={(e) => handleKeyDown(idx, e)}
                className="ops-nums h-14 w-13 rounded-2xl border-2 border-[#dcc1b8] bg-[#fff8f6] text-center font-display text-2xl font-extrabold text-[#1e1b1a] focus:border-[#9a401c] focus:bg-white focus:outline-none disabled:opacity-50 transition-colors"
              />
            ))}
          </div>

          {/* Optional Customer Display Name for Attribution (AC-04) */}
          <div className="space-y-1">
            <label
              htmlFor="member-display-name"
              className="block text-left text-[11px] font-semibold text-[#56423c]"
            >
              Tên của bạn trên giỏ nhóm (tùy chọn)
            </label>
            <input
              id="member-display-name"
              type="text"
              maxLength={30}
              disabled={submitting || isLocked}
              value={customerName}
              onChange={(e) => setCustomerName(e.target.value)}
              placeholder="VD: Mai Lượng, Minh, Lan..."
              className="w-full min-h-[44px] rounded-xl border border-[#dcc1b8]/70 bg-[#fbf2f0] px-3.5 text-xs text-[#1e1b1a] placeholder:text-[#89726a] focus:border-[#9a401c] focus:bg-white focus:outline-none"
            />
          </div>

          {/* Unified Lockout Banner (1 bộ đếm duy nhất) hoặc Error Banner */}
          {isLocked ? (
            <div
              role="alert"
              className="flex items-start gap-2 rounded-xl bg-rose-50 border border-rose-200 p-3 text-left text-xs text-rose-800"
            >
              <Lock className="h-4 w-4 shrink-0 text-rose-600 mt-0.5" />
              <p className="ops-nums font-semibold leading-snug">
                Bạn đã nhập sai mã PIN quá 3 lần. Vui lòng thử lại sau{' '}
                <span className="font-extrabold text-rose-700">
                  {lockoutSeconds} giây
                </span>
                .
              </p>
            </div>
          ) : errorMessage ? (
            <div
              role="alert"
              className="flex items-start gap-2 rounded-xl bg-rose-50 border border-rose-200 p-3 text-left text-xs text-rose-800"
            >
              <AlertCircle className="h-4 w-4 shrink-0 text-rose-600 mt-0.5" />
              <p className="font-semibold leading-snug">{errorMessage}</p>
            </div>
          ) : null}

          <div className="flex flex-col gap-2 pt-1">
            <button
              type="submit"
              disabled={!canSubmit}
              className="flex min-h-[48px] w-full items-center justify-center gap-2 rounded-full bg-[#9a401c] hover:bg-[#ba5831] px-5 py-3 text-sm font-bold text-white shadow-md active:scale-[0.98] disabled:opacity-50 disabled:cursor-not-allowed transition-all"
            >
              {submitting ? (
                <>
                  <Loader2 className="h-4 w-4 animate-spin" />
                  <span>Đang xác thực mã PIN...</span>
                </>
              ) : isLocked ? (
                <>
                  <Lock className="h-4 w-4" />
                  <span className="ops-nums">Tạm khóa ({lockoutSeconds}s)</span>
                </>
              ) : (
                <>
                  <ShieldCheck className="h-4 w-4" />
                  <span>Tham Gia Giỏ Nhóm</span>
                </>
              )}
            </button>

            {onCancel && (
              <button
                type="button"
                onClick={onCancel}
                className="min-h-[40px] w-full rounded-full text-xs font-semibold text-[#56423c] hover:bg-[#f5ecea] transition-colors"
              >
                Chỉ xem thực đơn (chưa tham gia bàn)
              </button>
            )}
          </div>
        </form>
      </div>
    </div>
  );
}
