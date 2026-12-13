'use client';

import * as React from 'react';
import { Minus, Plus, RotateCcw } from 'lucide-react';
import {
  DenominationMap,
  VND_DENOMINATIONS,
  computeDenominationTotal,
} from '@/services/posShiftService';
import { formatVND } from '@/lib/utils';

interface CashDenominationCalculatorProps {
  value: DenominationMap;
  onChange: (next: DenominationMap, totalVnd: number) => void;
  disabled?: boolean;
  title?: string;
  compact?: boolean;
}

export function CashDenominationCalculator({
  value,
  onChange,
  disabled = false,
  title = 'Bảng kê mệnh giá tiền mặt (VND)',
  compact = false,
}: CashDenominationCalculatorProps) {
  const total = computeDenominationTotal(value);

  const updateCount = (denom: number, nextQty: number) => {
    const safeQty = Math.max(0, Math.min(9999, Math.round(nextQty || 0)));
    const next: DenominationMap = { ...value };
    if (safeQty === 0) {
      delete next[String(denom)];
    } else {
      next[String(denom)] = safeQty;
    }
    onChange(next, computeDenominationTotal(next));
  };

  const handleReset = () => {
    onChange({}, 0);
  };

  return (
    <div className="rounded-xl border border-sand-200 bg-sand-50/60 p-4">
      <div className="flex items-center justify-between gap-2 pb-3 border-b border-sand-200">
        <div>
          <p className="text-xs font-bold uppercase tracking-wider text-ink">{title}</p>
          <p className="text-[11px] text-muted">Nhập số tờ từng mệnh giá để tự động cộng tổng VND</p>
        </div>
        {!disabled && total > 0 && (
          <button
            type="button"
            onClick={handleReset}
            className="inline-flex min-h-8 cursor-pointer items-center gap-1 rounded-lg border border-sand-300 bg-white px-2.5 text-[11px] font-semibold text-muted hover:text-ink"
          >
            <RotateCcw className="h-3 w-3" />
            Đặt lại
          </button>
        )}
      </div>

      <div
        className={`mt-3 grid gap-2 ${
          compact ? 'grid-cols-1 sm:grid-cols-2' : 'grid-cols-1 sm:grid-cols-3'
        }`}
      >
        {VND_DENOMINATIONS.map((denom) => {
          const qty = value[String(denom)] ?? 0;
          const lineTotal = denom * qty;
          return (
            <div
              key={denom}
              className={`flex items-center justify-between gap-2 rounded-lg border px-2.5 py-2 transition-colors ${
                qty > 0
                  ? 'border-primary-300 bg-white shadow-2xs'
                  : 'border-sand-200 bg-white/70'
              }`}
            >
              <div className="min-w-0">
                <p className="ops-nums text-xs font-extrabold text-ink">{formatVND(denom)}</p>
                <p className="ops-nums text-[11px] text-muted">
                  {qty > 0 ? `= ${formatVND(lineTotal)}` : '0 tờ'}
                </p>
              </div>
              <div className="flex items-center gap-1">
                <button
                  type="button"
                  disabled={disabled || qty <= 0}
                  onClick={() => updateCount(denom, qty - 1)}
                  aria-label={`Giảm mệnh giá ${denom}`}
                  className="inline-flex h-8 w-8 cursor-pointer items-center justify-center rounded-md border border-sand-300 bg-sand-50 text-ink hover:bg-sand-200 disabled:opacity-40"
                >
                  <Minus className="h-3.5 w-3.5" />
                </button>
                <input
                  type="number"
                  min={0}
                  max={9999}
                  disabled={disabled}
                  value={qty === 0 ? '' : qty}
                  placeholder="0"
                  onChange={(e) => updateCount(denom, Number.parseInt(e.target.value, 10) || 0)}
                  aria-label={`Số tờ mệnh giá ${denom}`}
                  className="ops-nums h-8 w-12 rounded-md border border-sand-300 bg-white text-center text-xs font-bold text-ink outline-none focus:border-primary-500 disabled:bg-sand-100"
                />
                <button
                  type="button"
                  disabled={disabled}
                  onClick={() => updateCount(denom, qty + 1)}
                  aria-label={`Tăng mệnh giá ${denom}`}
                  className="inline-flex h-8 w-8 cursor-pointer items-center justify-center rounded-md border border-sand-300 bg-sand-50 text-ink hover:bg-sand-200 disabled:opacity-40"
                >
                  <Plus className="h-3.5 w-3.5" />
                </button>
              </div>
            </div>
          );
        })}
      </div>

      <div className="mt-3 flex items-center justify-between rounded-lg bg-white border border-sand-200 px-3.5 py-2.5">
        <span className="text-xs font-bold text-muted">Tổng theo mệnh giá:</span>
        <span className="ops-nums text-base font-black text-primary-600">{formatVND(total)}</span>
      </div>
    </div>
  );
}

export function DenominationSummaryBadges({
  denominations,
  emptyText = 'Không có bảng kê mệnh giá',
}: {
  denominations?: DenominationMap | null;
  emptyText?: string;
}) {
  const entries = VND_DENOMINATIONS.map((d) => ({
    denom: d,
    qty: denominations?.[String(d)] ?? 0,
  })).filter((e) => e.qty > 0);

  if (entries.length === 0) {
    return <span className="text-xs text-muted">{emptyText}</span>;
  }

  return (
    <div className="flex flex-wrap gap-1.5">
      {entries.map((e) => (
        <span
          key={e.denom}
          className="ops-nums inline-flex items-center gap-1 rounded-md border border-sand-200 bg-sand-50 px-2 py-0.5 text-[11px] font-semibold text-ink"
        >
          <span>{formatVND(e.denom)}</span>
          <span className="text-primary-600 font-bold">×{e.qty}</span>
        </span>
      ))}
    </div>
  );
}
