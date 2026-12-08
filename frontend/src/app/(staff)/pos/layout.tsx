'use client';

import * as React from 'react';
import StaffLayout from '@/components/staff/StaffLayout';
import { usePosQuickActions } from '@/components/staff/QuickActions';
import { usePosStore } from '@/stores/usePosStore';
import { AlertCircle, CheckCircle2, X } from 'lucide-react';

export default function PosLayout({ children }: { children: React.ReactNode }) {
  const posActions = usePosQuickActions();
  const lastActionToast = usePosStore((s) => s.lastActionToast);
  const clearToast = usePosStore((s) => s.clearToast);

  React.useEffect(() => {
    if (!lastActionToast) return;
    const timer = setTimeout(() => clearToast(), 5500);
    return () => clearTimeout(timer);
  }, [lastActionToast, clearToast]);

  const isErrorToast = Boolean(
    lastActionToast &&
      (lastActionToast.includes('thất bại') ||
        lastActionToast.includes('Không thể') ||
        lastActionToast.includes('Chưa đồng bộ') ||
        lastActionToast.includes('lỗi'))
  );

  return (
    <StaffLayout homeHref="/pos" quickActions={posActions}>
      {children}

      {/* Toast thông báo phản hồi tức thì đồng bộ màu ấm POS */}
      {lastActionToast ? (
        <div
          role="status"
          aria-live="polite"
          className={`fixed top-20 right-4 sm:right-6 z-50 flex w-[calc(100%-2rem)] max-w-md items-center justify-between gap-3 rounded-2xl border bg-[#FFFDF9] px-4 py-3 text-xs font-semibold text-ink shadow-[0_14px_34px_rgba(44,24,16,0.16)] border-l-4 animate-in fade-in slide-in-from-top-3 duration-200 ${
            isErrorToast
              ? 'border-red-200 border-l-red-600'
              : 'border-sand-300 border-l-sage-600'
          }`}
        >
          <div className="flex items-center gap-2.5">
            {isErrorToast ? (
              <span className="flex h-6 w-6 shrink-0 items-center justify-center rounded-full bg-red-50 text-red-600">
                <AlertCircle className="h-4 w-4" />
              </span>
            ) : (
              <span className="flex h-6 w-6 shrink-0 items-center justify-center rounded-full bg-sage-50 text-sage-700">
                <CheckCircle2 className="h-4 w-4" />
              </span>
            )}
            <span className="leading-snug">{lastActionToast}</span>
          </div>
          <button
            type="button"
            onClick={clearToast}
            className="cursor-pointer rounded-lg p-1 text-muted hover:bg-sand-100 hover:text-ink transition-colors"
            aria-label="Đóng thông báo"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      ) : null}
    </StaffLayout>
  );
}
