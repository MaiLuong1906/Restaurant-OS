'use client';

import * as React from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { authService } from '@/lib/auth-service';
import { ApiError } from '@/lib/api-client';
import { useAuthStore } from '@/stores/useAuthStore';
import { resolveKdsRedirect } from '@/app/login/login-helpers';
import { Wifi, Delete, CheckCircle2, AlertTriangle, Loader2 } from 'lucide-react';

const MIN_PIN_LENGTH = 4;
const MAX_PIN_LENGTH = 6;

function KdsPinLoginContent() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const fromParam = searchParams.get('from');

  const hasHydrated = useAuthStore((s) => s.hasHydrated);
  const isKdsSessionValid = useAuthStore((s) => s.isKdsSessionValid);

  const [pin, setPin] = React.useState<string>('');
  const [error, setError] = React.useState<string | null>(null);
  const [lockedSecondsLeft, setLockedSecondsLeft] = React.useState<number>(0);
  const [isSubmitting, setIsSubmitting] = React.useState<boolean>(false);
  const [isSuccess, setIsSuccess] = React.useState<boolean>(false);
  const [isShaking, setIsShaking] = React.useState<boolean>(false);
  const [currentTime, setCurrentTime] = React.useState<string>('--:--:--');

  const submittingRef = React.useRef<boolean>(false);

  // Đồng hồ hiển thị thời gian thực theo chuẩn vi-VN
  React.useEffect(() => {
    const updateTime = () => {
      setCurrentTime(new Date().toLocaleTimeString('vi-VN'));
    };
    updateTime();
    const timer = setInterval(updateTime, 1000);
    return () => clearInterval(timer);
  }, []);

  // Countdown khi bị khóa do nhập sai nhiều lần (429 từ Backend)
  React.useEffect(() => {
    if (lockedSecondsLeft <= 0) return;
    const interval = setInterval(() => {
      setLockedSecondsLeft((prev) => {
        if (prev <= 1) {
          setError(null);
          return 0;
        }
        return prev - 1;
      });
    }, 1000);
    return () => clearInterval(interval);
  }, [lockedSecondsLeft]);

  // Điều hướng nếu đã có phiên KDS còn hạn
  React.useEffect(() => {
    if (!hasHydrated || isSuccess) return;
    if (isKdsSessionValid()) {
      router.replace(resolveKdsRedirect(fromParam));
    }
  }, [hasHydrated, isKdsSessionValid, router, fromParam, isSuccess]);

  const verifyPin = React.useCallback(
    async (inputPin: string) => {
      if (submittingRef.current) return;
      if (inputPin.length < MIN_PIN_LENGTH || inputPin.length > MAX_PIN_LENGTH) {
        setError('Mã PIN phải gồm từ 4 đến 6 chữ số.');
        return;
      }

      submittingRef.current = true;
      setIsSubmitting(true);
      setError(null);

      try {
        await authService.authKdsPin({ pin: inputPin });
        setIsSuccess(true);
        setTimeout(() => {
          router.replace(resolveKdsRedirect(fromParam));
        }, 500);
      } catch (err: unknown) {
        const apiErr = err instanceof ApiError ? err : null;
        setIsShaking(true);
        setPin('');
        setTimeout(() => {
          setIsShaking(false);
        }, 450);

        if (apiErr?.status === 429) {
          const match = apiErr.message.match(/(\d+)\s*giây/);
          const seconds = match ? Number(match[1]) : 60;
          setLockedSecondsLeft(Math.max(1, seconds));
          setError(apiErr.message || 'Nhập sai mã PIN quá nhiều lần. Vui lòng thử lại sau.');
        } else if (
          !apiErr ||
          apiErr.status === 0 ||
          apiErr.code === 'NETWORK_ERROR' ||
          apiErr.status >= 500
        ) {
          setError('Không thể kết nối máy chủ KDS. Vui lòng kiểm tra mạng và thử lại.');
        } else {
          setError(apiErr.message || 'Mã PIN không đúng. Vui lòng thử lại.');
        }
      } finally {
        setIsSubmitting(false);
        submittingRef.current = false;
      }
    },
    [fromParam, router],
  );

  const handleAppendDigit = React.useCallback(
    (digit: string) => {
      if (isSubmitting || lockedSecondsLeft > 0 || isSuccess) return;
      if (pin.length >= MAX_PIN_LENGTH) return;

      setError(null);
      setPin((prev) => (prev.length < MAX_PIN_LENGTH ? prev + digit : prev));
    },
    [pin.length, isSubmitting, lockedSecondsLeft, isSuccess],
  );

  const handleClear = React.useCallback(() => {
    if (isSubmitting || lockedSecondsLeft > 0 || isSuccess) return;
    setPin('');
    setError(null);
  }, [isSubmitting, lockedSecondsLeft, isSuccess]);

  const handleBackspace = React.useCallback(() => {
    if (isSubmitting || lockedSecondsLeft > 0 || isSuccess) return;
    setPin((prev) => prev.slice(0, -1));
    setError(null);
  }, [isSubmitting, lockedSecondsLeft, isSuccess]);

  // Hỗ trợ bàn phím vật lý (0-9, Backspace, Enter, Escape/C)
  React.useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (isSubmitting || lockedSecondsLeft > 0 || isSuccess) return;

      if (/^[0-9]$/.test(e.key)) {
        e.preventDefault();
        handleAppendDigit(e.key);
      } else if (e.key === 'Backspace') {
        e.preventDefault();
        handleBackspace();
      } else if (e.key === 'Escape' || e.key.toLowerCase() === 'c') {
        e.preventDefault();
        handleClear();
      } else if (e.key === 'Enter' && pin.length >= MIN_PIN_LENGTH) {
        e.preventDefault();
        verifyPin(pin);
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [
    handleAppendDigit,
    handleBackspace,
    handleClear,
    verifyPin,
    pin,
    isSubmitting,
    lockedSecondsLeft,
    isSuccess,
  ]);

  const canSubmit = pin.length >= MIN_PIN_LENGTH && !isSubmitting && lockedSecondsLeft === 0;

  return (
    <div className="min-h-screen bg-[var(--color-ops-bg,#F6F4F0)] text-ops-ink flex flex-col font-sans">
      {/* Header vận hành theo ngôn ngữ A3 */}
      <header className="h-14 bg-white border-b border-ops-border px-6 flex items-center justify-between shadow-xs">
        <h1 className="font-extrabold text-lg text-[#2B2118] tracking-tight">KDS Bếp — Đăng nhập</h1>
        <div className="flex items-center gap-5 text-sm font-semibold text-[#2B2118]">
          <span className="flex items-center gap-1.5 text-[#5F7F5E]">
            <Wifi className="h-4 w-4" />
            <span>Đã kết nối</span>
          </span>
          <span className="font-mono text-ops-muted">🕐 {currentTime}</span>
        </div>
      </header>

      {/* Main card khu vực nhập PIN */}
      <main className="flex-1 flex items-center justify-center p-6">
        <div className="w-full max-w-[480px] bg-white border border-ops-border rounded-lg shadow-warm p-8 text-center">
          <h2 className="text-2xl font-black text-ops-ink mb-1">Nhập PIN để vào bếp</h2>
          <p className="text-sm text-ops-muted mb-6">
            Nhập mã PIN từ 4 đến 6 chữ số rồi bấm &ldquo;Vào bếp&rdquo;
          </p>

          {isSuccess ? (
            <div className="bg-[#EAF2EB] border border-[#CFDFCC] text-[#2B2118] p-6 rounded-lg text-center animate-in fade-in">
              <CheckCircle2 className="h-10 w-10 text-[#5F7F5E] mx-auto mb-2" />
              <h3 className="font-bold text-lg text-[#5F7F5E]">Xác minh thành công</h3>
              <p className="text-xs text-ops-muted mt-1">Đang chuyển hướng vào hàng đợi KDS...</p>
            </div>
          ) : (
            <div>
              {/* 6 Chấm PIN tròn (hỗ trợ 4-6 chữ số) */}
              <div
                className={`flex justify-center gap-3 mb-4 ${
                  isShaking ? 'animate-[shake_0.4s_ease-in-out]' : ''
                }`}
                aria-label={`PIN đã nhập ${pin.length} trên 4 đến 6 số`}
              >
                {[0, 1, 2, 3, 4, 5].map((idx) => {
                  const isFilled = idx < pin.length;
                  const isOptionalSlot = idx >= MIN_PIN_LENGTH;
                  return (
                    <span
                      key={idx}
                      className={`w-5 h-5 rounded-full border-2 transition-all ${
                        isFilled
                          ? 'bg-[#141210] border-[#141210] scale-110'
                          : isOptionalSlot
                            ? 'bg-neutral-50 border-dashed border-ops-border'
                            : 'bg-white border-ops-border'
                      }`}
                    />
                  );
                })}
              </div>

              {/* Thông báo lỗi hoặc đếm ngược khóa */}
              <div
                className="min-h-[28px] mb-4 flex items-center justify-center text-sm font-bold text-danger-600"
                role="alert"
              >
                {lockedSecondsLeft > 0 ? (
                  <span className="flex items-center gap-1.5 text-danger-700 bg-danger-50 px-3 py-1 rounded border border-danger-200">
                    <AlertTriangle className="h-4 w-4" />
                    Tạm khóa: Thử lại sau {lockedSecondsLeft}s
                  </span>
                ) : error ? (
                  <span className="text-danger-600">{error}</span>
                ) : null}
              </div>

              {/* Bàn phím số 64px Touch Target (Ngoại lệ tablet bếp tay ướt) */}
              <div className="grid grid-cols-3 gap-3 mb-4">
                {['1', '2', '3', '4', '5', '6', '7', '8', '9'].map((digit) => (
                  <button
                    key={digit}
                    type="button"
                    disabled={isSubmitting || lockedSecondsLeft > 0}
                    onClick={() => handleAppendDigit(digit)}
                    className="h-16 text-2xl font-black rounded-lg border border-ops-border bg-white hover:bg-[#F6F4F0] active:scale-98 text-ops-ink flex items-center justify-center shadow-xs transition-transform disabled:opacity-40 disabled:cursor-not-allowed"
                    aria-label={`Số ${digit}`}
                  >
                    {digit}
                  </button>
                ))}

                {/* Phím Xóa C */}
                <button
                  type="button"
                  disabled={isSubmitting || lockedSecondsLeft > 0 || pin.length === 0}
                  onClick={handleClear}
                  className="h-16 text-base font-bold rounded-lg border border-ops-border bg-[#F6F4F0] hover:bg-neutral-200 active:scale-98 text-ops-muted flex items-center justify-center shadow-xs transition-transform disabled:opacity-40 disabled:cursor-not-allowed"
                  aria-label="Xóa toàn bộ mã PIN"
                >
                  Xóa
                </button>

                {/* Phím 0 */}
                <button
                  type="button"
                  disabled={isSubmitting || lockedSecondsLeft > 0}
                  onClick={() => handleAppendDigit('0')}
                  className="h-16 text-2xl font-black rounded-lg border border-ops-border bg-white hover:bg-[#F6F4F0] active:scale-98 text-ops-ink flex items-center justify-center shadow-xs transition-transform disabled:opacity-40 disabled:cursor-not-allowed"
                  aria-label="Số 0"
                >
                  0
                </button>

                {/* Phím Lùi Backspace */}
                <button
                  type="button"
                  disabled={isSubmitting || lockedSecondsLeft > 0 || pin.length === 0}
                  onClick={handleBackspace}
                  className="h-16 text-base font-bold rounded-lg border border-ops-border bg-[#F6F4F0] hover:bg-neutral-200 active:scale-98 text-ops-muted flex items-center justify-center shadow-xs transition-transform disabled:opacity-40 disabled:cursor-not-allowed"
                  aria-label="Lùi một ký tự"
                >
                  <Delete className="h-6 w-6" />
                </button>
              </div>

              {/* Nút xác nhận lớn >= 56px cho tay ướt trên tablet bếp */}
              <button
                type="button"
                disabled={!canSubmit}
                onClick={() => verifyPin(pin)}
                className="w-full h-14 mb-4 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] disabled:opacity-40 disabled:cursor-not-allowed text-white font-extrabold text-base flex items-center justify-center gap-2 transition-colors shadow-xs"
              >
                {isSubmitting ? (
                  <>
                    <Loader2 className="h-5 w-5 animate-spin" />
                    <span>Đang xác thực…</span>
                  </>
                ) : (
                  <span>Vào bếp ({pin.length}/{MAX_PIN_LENGTH})</span>
                )}
              </button>

              <p className="text-xs text-ops-muted">
                PIN do quản lý cấp (4–6 chữ số). Quên PIN? Liên hệ Bếp trưởng hoặc Quản lý.
              </p>
            </div>
          )}
        </div>
      </main>
    </div>
  );
}

export default function KdsPinLoginPage() {
  return (
    <React.Suspense
      fallback={
        <div className="min-h-screen flex items-center justify-center bg-[#F6F4F0] text-[#2B2118] text-sm">
          Đang tải trạm KDS…
        </div>
      }
    >
      <KdsPinLoginContent />
    </React.Suspense>
  );
}
