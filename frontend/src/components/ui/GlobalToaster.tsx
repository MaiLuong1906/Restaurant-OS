'use client';

import * as React from 'react';
import { AlertCircle, AlertTriangle, CheckCircle2, Info, X } from 'lucide-react';
import { ToastVariant, useToastStore } from '@/stores/useToastStore';

const VARIANT_STYLES: Record<
  ToastVariant,
  { borderLeft: string; iconBg: string; iconColor: string; Icon: React.ElementType }
> = {
  success: {
    borderLeft: 'border-l-[#5F7F5E]',
    iconBg: 'bg-[#EAF2EB]',
    iconColor: 'text-[#5F7F5E]',
    Icon: CheckCircle2,
  },
  error: {
    borderLeft: 'border-l-[#D14B3A]',
    iconBg: 'bg-[#FDEAE6]',
    iconColor: 'text-[#D14B3A]',
    Icon: AlertCircle,
  },
  warning: {
    borderLeft: 'border-l-[#D9A441]',
    iconBg: 'bg-[#FDF3D7]',
    iconColor: 'text-[#9A6E1B]',
    Icon: AlertTriangle,
  },
  info: {
    borderLeft: 'border-l-[#8C1D2C]',
    iconBg: 'bg-[#F7E8EA]',
    iconColor: 'text-[#8C1D2C]',
    Icon: Info,
  },
};

export function GlobalToaster() {
  const toasts = useToastStore((s) => s.toasts);
  const dismiss = useToastStore((s) => s.dismiss);

  if (toasts.length === 0) return null;

  return (
    <div
      aria-live="polite"
      className="pointer-events-none fixed top-5 right-4 sm:right-6 z-[9999] flex w-[calc(100vw-2rem)] sm:w-auto sm:min-w-[300px] sm:max-w-[420px] flex-col gap-2.5"
    >
      {toasts.map((item) => {
        const style = VARIANT_STYLES[item.variant];
        const Icon = style.Icon;
        const isAlert = item.variant === 'error' || item.variant === 'warning';

        return (
          <div
            key={item.id}
            role={isAlert ? 'alert' : 'status'}
            className={`pointer-events-auto flex items-center gap-3 rounded-xl border border-[#E9E4DC] border-l-4 ${style.borderLeft} bg-[#FFFDF9]/95 px-4 py-3 text-[#2B2118] shadow-[0_12px_30px_-8px_rgba(20,18,16,0.16)] backdrop-blur-md transition-all`}
          >
            <span
              className={`flex h-7 w-7 shrink-0 items-center justify-center rounded-lg ${style.iconBg} ${style.iconColor}`}
            >
              <Icon className="h-4 w-4" aria-hidden="true" />
            </span>

            <div className="min-w-0 flex-1">
              {item.title ? (
                <p className="text-[11px] font-bold uppercase tracking-wider text-[#7A6A58]">
                  {item.title}
                </p>
              ) : null}
              <p className="text-sm font-semibold leading-snug text-[#2B2118] break-words">
                {item.message}
              </p>
            </div>

            {item.action ? (
              <button
                type="button"
                onClick={() => {
                  item.action?.onClick();
                  dismiss(item.id);
                }}
                className="shrink-0 cursor-pointer rounded-lg bg-[#F7E8EA] px-3 py-1.5 text-xs font-bold text-[#8C1D2C] transition-colors hover:bg-[#8C1D2C] hover:text-white"
              >
                {item.action.label}
              </button>
            ) : null}

            <button
              type="button"
              onClick={() => dismiss(item.id)}
              aria-label="Đóng thông báo"
              className="shrink-0 cursor-pointer rounded-md p-1 text-[#7A6A58] transition-colors hover:bg-[#EFECE6] hover:text-[#2B2118]"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        );
      })}
    </div>
  );
}
