'use client';

import * as React from 'react';
import { CheckCircle2, AlertCircle, BellRing, X } from 'lucide-react';
import { useWaiterStore } from '@/stores/useWaiterStore';

export function WaiterToast() {
  const toastMessage = useWaiterStore((s) => s.toastMessage);
  const clearToast = useWaiterStore((s) => s.clearToast);

  if (!toastMessage) return null;

  const isCritical = toastMessage.includes('🚨');
  const isWarning =
    !isCritical &&
    (toastMessage.includes('⚠️') ||
      toastMessage.includes('⚡') ||
      toastMessage.includes('💳') ||
      toastMessage.includes('🔔') ||
      toastMessage.includes('lỗi'));

  const containerStyle = isCritical
    ? 'border-red-200 border-l-red-600 bg-[#FFF8F6]'
    : isWarning
      ? 'border-amber-200 border-l-amber-600 bg-[#FFFDF8]'
      : 'border-sand-300 border-l-sage-600 bg-[#FFFDF9]';

  return (
    <div
      role="status"
      aria-live="polite"
      className={`fixed top-20 right-4 sm:right-6 z-[300] flex w-[calc(100%-2rem)] max-w-sm sm:max-w-md items-center gap-3 rounded-2xl border border-l-4 px-4 py-3 text-ink shadow-[0_14px_34px_rgba(44,24,16,0.16)] animate-in fade-in slide-in-from-top-3 duration-200 ${containerStyle}`}
    >
      {isCritical ? (
        <span className="flex h-7 w-7 flex-shrink-0 items-center justify-center rounded-full bg-red-100 text-red-700">
          <AlertCircle className="h-4 w-4" />
        </span>
      ) : isWarning ? (
        <span className="flex h-7 w-7 flex-shrink-0 items-center justify-center rounded-full bg-amber-100 text-amber-800">
          <BellRing className="h-4 w-4" />
        </span>
      ) : (
        <span className="flex h-7 w-7 flex-shrink-0 items-center justify-center rounded-full bg-sage-50 text-sage-700">
          <CheckCircle2 className="h-4 w-4" />
        </span>
      )}
      <span className="text-xs sm:text-sm font-semibold leading-snug flex-1">{toastMessage}</span>
      <button
        type="button"
        onClick={clearToast}
        className="text-muted hover:text-ink hover:bg-sand-100 p-1 rounded-lg transition-colors"
        aria-label="Đóng thông báo"
      >
        <X className="h-4 w-4" />
      </button>
    </div>
  );
}
