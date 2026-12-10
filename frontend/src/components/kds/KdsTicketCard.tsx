'use client';

import * as React from 'react';
import { Ticket } from '@/types';
import { SlaTimer } from './SlaTimer';
import { AllergyBanner } from './AllergyBanner';
import { Check, Lock, BellRing, Flame } from 'lucide-react';

interface KdsTicketCardProps {
  ticket: Ticket;
  onComplete: (ticketId: string) => void;
  onCompleteItem?: (ticketId: string, itemId: string, dishName: string) => void;
  onSelect?: (ticket: Ticket) => void;
  onViewAlert?: (ticketId: string) => void;
  isCompleting?: boolean;
  hasPendingAlert?: boolean;
}

export function KdsTicketCard({
  ticket,
  onComplete,
  onCompleteItem,
  onSelect,
  onViewAlert,
  isCompleting,
  hasPendingAlert,
}: KdsTicketCardProps) {
  // Tìm cảnh báo dị ứng chung của ticket nếu có
  const allergy = ticket.items.find((i) => i.allergy)?.allergy;

  const actionableItems = ticket.items.filter((i) => i.status !== 'REJECTED');
  const allRejected = actionableItems.length === 0;
  const allReady = !allRejected && actionableItems.every((i) => i.status === 'READY');

  // AC-09: Kiểm tra món đang WAITING có bị khách nhắc bếp không (nudgeCount > 0)
  const maxNudgeCount = ticket.items.reduce((max, item) => {
    if (item.status === 'WAITING' && (item.nudgeCount ?? 0) > max) {
      return item.nudgeCount ?? 0;
    }
    return max;
  }, 0);
  const hasCustomerNudge = maxNudgeCount > 0;
  const hasStaffExpedite = ticket.items.some(
    (i) => i.status === 'WAITING' && Boolean(i.isExpedited)
  );

  const cardBorderClass = hasPendingAlert
    ? 'border-danger-400 ring-1 ring-danger-400'
    : hasStaffExpedite
    ? 'border-rose-500 ring-2 ring-rose-500/70'
    : hasCustomerNudge
    ? 'border-amber-500 ring-2 ring-amber-400/80'
    : 'border-ops-border';

  return (
    <div
      onClick={() => onSelect && onSelect(ticket)}
      className={`bg-white rounded-lg border shadow-warm p-4 flex flex-col justify-between transition-all cursor-pointer hover:border-ops-brand/40 ${cardBorderClass}`}
    >
      <div>
        <AllergyBanner allergy={allergy} />

        {hasCustomerNudge && !hasPendingAlert && (
          <div className="flex items-center justify-between bg-amber-50 text-amber-800 px-3 py-1.5 rounded mb-3 border border-amber-300">
            <span className="text-xs font-black tracking-wider uppercase flex items-center gap-1.5">
              <BellRing className="h-3.5 w-3.5 text-amber-600" />
              KHÁCH NHẮC LẦN {maxNudgeCount}
            </span>
            <span className="text-[11px] font-bold text-amber-700">Đang đợi món</span>
          </div>
        )}

        {hasPendingAlert && (
          <div className="flex items-center justify-between bg-danger-50 text-danger-700 px-3 py-1.5 rounded mb-3 border border-danger-200">
            <span className="text-xs font-black tracking-wider uppercase flex items-center gap-1.5">
              <Lock className="h-3.5 w-3.5" /> CHỜ XÁC NHẬN
            </span>
            {onViewAlert && (
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  onViewAlert(ticket.id);
                }}
                className="text-xs font-bold underline hover:text-danger-900"
              >
                Xem cảnh báo
              </button>
            )}
          </div>
        )}

        <div className="flex items-center justify-between gap-2 pb-3 border-b border-ops-border mb-3 min-w-0">
          <div className="min-w-0 flex-1">
            <h3 title={ticket.tableNo} className="font-extrabold text-xl text-ops-ink truncate">
              {ticket.tableNo}
            </h3>
            <span title={`#${ticket.id}`} className="text-xs text-ops-muted truncate block">
              #{ticket.id}
            </span>
          </div>
          <div className="shrink-0">
            <SlaTimer createdAt={ticket.createdAt} slaDeadline={ticket.slaDeadline} />
          </div>
        </div>

        {ticket.customerNotes && (
          <p className="text-xs text-amber-800 bg-amber-50 p-2 rounded mb-3 border border-amber-200">
            <strong>Ghi chú:</strong> {ticket.customerNotes}
          </p>
        )}

        <div className="space-y-2 mb-4">
          {ticket.items.map((item) => {
            const isDone = item.status === 'READY' || item.status === 'SERVED';
            const isRejected = item.status === 'REJECTED';
            const isWaiting = item.status === 'WAITING';

            return (
              <div
                key={item.id}
                className={`flex items-center justify-between gap-2 text-sm py-1.5 border-b border-dashed border-ops-border/60 last:border-none ${
                  isDone ? 'opacity-50' : isRejected ? 'opacity-30 line-through text-danger-500' : ''
                }`}
              >
                <div className={isDone ? 'line-through' : ''}>
                  <div className="font-bold text-ops-ink flex items-center flex-wrap gap-1.5">
                    <span className="text-ops-brand font-black text-base">{item.quantity}×</span>
                    <span>{item.dishName}</span>
                    {!isDone && !isRejected && item.isExpedited && (
                      <span className="inline-flex items-center gap-0.5 rounded bg-rose-600 px-1.5 py-0.5 text-[10px] font-black uppercase text-white">
                        <Flame className="h-3 w-3" /> ƯU TIÊN
                      </span>
                    )}
                    {!isDone && !isRejected && (item.nudgeCount ?? 0) > 0 && (
                      <span className="inline-flex items-center gap-0.5 rounded bg-amber-100 px-1.5 py-0.5 text-[10px] font-extrabold text-amber-800 border border-amber-300">
                        <BellRing className="h-3 w-3 text-amber-600" />
                        Khách nhắc lần {item.nudgeCount}
                      </span>
                    )}
                  </div>
                  {item.notes && (
                    <p className="text-xs text-ops-muted mt-0.5">&bull; {item.notes}</p>
                  )}
                  {item.status === 'REJECTED' && (
                    <span className="inline-block text-[11px] font-bold text-danger-600 bg-danger-50 px-1.5 py-0.5 rounded border border-danger-200">
                      ĐÃ HỦY
                    </span>
                  )}
                </div>
                {isWaiting && onCompleteItem && (
                  <button
                    type="button"
                    disabled={Boolean(hasPendingAlert || isCompleting)}
                    aria-label={`Xong món ${item.dishName}`}
                    onClick={(e) => {
                      e.stopPropagation();
                      if (hasPendingAlert || isCompleting) return;
                      onCompleteItem(ticket.id, item.id, item.dishName);
                    }}
                    className="min-h-[48px] px-3 py-1.5 rounded-md border border-ops-border bg-ops-bg hover:bg-neutral-200/70 active:scale-98 text-ops-ink text-xs font-bold flex items-center gap-1 shrink-0 transition-colors disabled:opacity-40 disabled:cursor-not-allowed"
                  >
                    <Check className="h-3.5 w-3.5" />
                    <span>Xong món</span>
                  </button>
                )}
                {isDone && (
                  <span className="text-xs text-emerald-700 font-semibold flex items-center gap-0.5 shrink-0">
                    <Check className="h-3.5 w-3.5" /> Đã xong
                  </span>
                )}
              </div>
            );
          })}
        </div>
      </div>

      <button
        type="button"
        disabled={isCompleting || allReady || allRejected || hasPendingAlert}
        onClick={(e) => {
          e.stopPropagation();
          if (hasPendingAlert || allRejected || allReady) return;
          onComplete(ticket.id);
        }}
        className={`w-full h-12 rounded-lg font-bold text-base flex items-center justify-center gap-2 shadow-xs transition-all ${
          hasPendingAlert || allRejected || allReady
            ? 'bg-neutral-200 text-neutral-400 cursor-not-allowed border border-neutral-300'
            : 'bg-ops-brand hover:bg-ops-brand-dark active:scale-98 text-white disabled:opacity-50 disabled:cursor-not-allowed'
        }`}
      >
        {hasPendingAlert ? (
          <>
            <Lock className="h-5 w-5" />
            <span>Đang khóa (có thay đổi)</span>
          </>
        ) : allRejected ? (
          <>
            <Lock className="h-5 w-5" />
            <span>Đã báo sự cố</span>
          </>
        ) : (
          <>
            <Check className="h-5 w-5" />
            <span>{allReady ? 'Đã hoàn tất' : 'Hoàn tất ticket'}</span>
          </>
        )}
      </button>
    </div>
  );
}
