'use client';

import { useState } from 'react';
import { ArrowLeft, BellRing, KeyRound, Check } from 'lucide-react';
import { useRouter } from 'next/navigation';

export interface CustomerHeaderProps {
  title?: string;
  subtitle?: string;
  tableNumber?: string;
  sessionPin?: string | null;
  isHost?: boolean;
  showBack?: boolean;
  onBack?: () => void;
  onOpenCallStaff?: () => void;
}

export function CustomerHeader({
  title = 'Phố Cổ',
  subtitle = 'Thực Đơn',
  tableNumber = 'Bàn 04',
  sessionPin = null,
  isHost = false,
  showBack = false,
  onBack,
  onOpenCallStaff,
}: CustomerHeaderProps) {
  const router = useRouter();
  const [copiedPin, setCopiedPin] = useState(false);

  const handleBack = () => {
    if (onBack) {
      onBack();
    } else {
      router.back();
    }
  };

  const handleCopyPin = () => {
    if (!sessionPin) return;
    if (typeof navigator !== 'undefined' && navigator.clipboard) {
      navigator.clipboard.writeText(sessionPin).catch(() => {});
    }
    setCopiedPin(true);
    setTimeout(() => setCopiedPin(false), 1800);
  };

  return (
    <header className="sticky top-0 z-40 w-full bg-[#fff8f6]/90 backdrop-blur-xl shadow-[0_1px_8px_rgba(0,0,0,0.04)] border-b border-[#dcc1b8]/40">
      <div className="mx-auto flex h-16 max-w-md items-center justify-between gap-2 px-4">
        <div className="flex min-w-0 flex-1 items-center gap-1.5 sm:gap-2">
          {showBack ? (
            <button
              type="button"
              onClick={handleBack}
              aria-label="Quay lại"
              className="flex h-11 w-11 min-h-[44px] min-w-[44px] shrink-0 items-center justify-center rounded-full text-[#1e1b1a] hover:bg-[#efe6e4] active:scale-95 transition-transform"
            >
              <ArrowLeft className="h-5 w-5" />
            </button>
          ) : null}

          <div className="flex min-w-0 flex-col">
            <div className="flex items-center gap-1.5">
              {!showBack && (
                <span className="h-2 w-2 rounded-full bg-[#00873a] shrink-0" />
              )}
              <h1 className="truncate font-display text-sm sm:text-base font-bold tracking-tight text-[#1e1b1a]">
                {title}
              </h1>
            </div>
            {subtitle ? (
              <span className="truncate text-[10px] sm:text-[11px] font-medium text-[#56423c]">
                {subtitle}
              </span>
            ) : null}
          </div>

          <span
            suppressHydrationWarning
            className="inline-flex shrink-0 whitespace-nowrap items-center rounded-full bg-[#ffdbcf] px-2 py-0.5 text-[11px] font-bold text-[#380d00] shadow-xs"
          >
            {tableNumber}
          </span>
        </div>

        <div className="flex shrink-0 items-center gap-1 sm:gap-1.5">
          {isHost && sessionPin ? (
            <button
              type="button"
              onClick={handleCopyPin}
              title="Bấm để sao chép mã mời bàn cho bạn bè"
              className="ops-nums flex min-h-[44px] shrink-0 whitespace-nowrap items-center gap-1 rounded-full bg-amber-100 hover:bg-amber-200/80 border border-amber-300/80 px-2.5 text-[11px] font-extrabold text-amber-900 active:scale-95 transition-all"
            >
              {copiedPin ? (
                <>
                  <Check className="h-3.5 w-3.5 text-[#00873a]" />
                  <span>Đã chép</span>
                </>
              ) : (
                <>
                  <KeyRound className="h-3 w-3 text-amber-700" />
                  <span>Mã: {sessionPin}</span>
                </>
              )}
            </button>
          ) : null}

          <button
            type="button"
            onClick={onOpenCallStaff}
            className="flex h-10 min-h-[44px] shrink-0 whitespace-nowrap items-center gap-1 rounded-full bg-[#efe6e4] hover:bg-[#e9e1df] px-2.5 text-[11px] sm:text-xs font-semibold text-[#9a401c] active:scale-95 transition-all"
          >
            <BellRing className="h-3.5 w-3.5 sm:h-4 sm:w-4 text-[#9a401c]" />
            <span>Gọi NV</span>
          </button>
        </div>
      </div>
    </header>
  );
}
