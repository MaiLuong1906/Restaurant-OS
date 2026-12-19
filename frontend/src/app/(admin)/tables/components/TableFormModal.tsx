'use client';

import * as React from 'react';
import { Utensils, X, Loader2 } from 'lucide-react';
import type {
  AdminTableDto,
  AdminZoneDto,
  TableMutationPayload,
} from '@/services/adminFloorPlanService';

interface TableFormModalProps {
  open: boolean;
  mode: 'create' | 'edit';
  initialTable?: AdminTableDto | null;
  zones: AdminZoneDto[];
  defaultZoneId?: string;
  isSubmitting: boolean;
  onClose: () => void;
  onSubmit: (payload: TableMutationPayload, tableId?: string) => Promise<void>;
}

export function TableFormModal({
  open,
  mode,
  initialTable,
  zones,
  defaultZoneId,
  isSubmitting,
  onClose,
  onSubmit,
}: TableFormModalProps) {
  const [tableNumber, setTableNumber] = React.useState('');
  const [zoneId, setZoneId] = React.useState('');
  const [capacity, setCapacity] = React.useState('4');

  React.useEffect(() => {
    if (!open) return;
    if (mode === 'edit' && initialTable) {
      setTableNumber(initialTable.tableNumber);
      setZoneId(initialTable.zoneId || zones[0]?.id || '');
      setCapacity(String(initialTable.capacity));
    } else {
      setTableNumber('');
      setZoneId(
        defaultZoneId && defaultZoneId !== 'ALL' ? defaultZoneId : zones[0]?.id || ''
      );
      setCapacity('4');
    }
  }, [open, mode, initialTable, zones, defaultZoneId]);

  if (!open) return null;

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = tableNumber.trim();
    const parsedCap = Number(capacity);
    if (!trimmed || !zoneId || !Number.isFinite(parsedCap) || parsedCap < 1) return;

    await onSubmit(
      {
        tableNumber: trimmed,
        zoneId,
        capacity: Math.round(parsedCap),
        layoutCoordinates: initialTable?.layoutCoordinates ?? undefined,
      },
      mode === 'edit' ? initialTable?.id : undefined
    );
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={mode === 'create' ? 'Thêm Bàn Ăn Mới' : 'Chỉnh Sửa Thông Tin Bàn'}
      className="fixed inset-0 bg-stone-900/50 z-50 flex items-center justify-center p-4 backdrop-blur-xs"
    >
      <div className="bg-white rounded-xl max-w-md w-full p-6 shadow-xl border border-ops-border space-y-4">
        <div className="flex items-center justify-between pb-3 border-b border-ops-border">
          <div className="flex items-center gap-2">
            <Utensils className="w-5 h-5 text-ops-brand" />
            <h3 className="font-ops text-base font-bold text-ops-ink">
              {mode === 'create' ? 'Thêm Bàn Ăn Mới' : `Sửa Bàn ${initialTable?.tableNumber ?? ''}`}
            </h3>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng form bàn"
            className="w-8 h-8 rounded-lg hover:bg-ops-bg text-ops-muted flex items-center justify-center cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <form onSubmit={handleSubmit} className="space-y-4 text-xs">
          <div>
            <label className="font-semibold text-stone-800 block mb-1">
              Mã / Tên bàn <span className="text-rose-600">*</span>
            </label>
            <input
              type="text"
              required
              maxLength={50}
              value={tableNumber}
              onChange={(e) => setTableNumber(e.target.value)}
              placeholder="VD: Bàn 09, VIP-02, T03..."
              className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink focus:outline-none focus:border-ops-brand font-semibold"
            />
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label className="font-semibold text-stone-800 block mb-1">
                Khu vực <span className="text-rose-600">*</span>
              </label>
              <select
                required
                value={zoneId}
                onChange={(e) => setZoneId(e.target.value)}
                className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink focus:outline-none focus:border-ops-brand cursor-pointer"
              >
                {zones.map((z) => (
                  <option key={z.id} value={z.id}>
                    {z.name}
                  </option>
                ))}
              </select>
            </div>

            <div>
              <label className="font-semibold text-stone-800 block mb-1">
                Số ghế tối đa <span className="text-rose-600">*</span>
              </label>
              <input
                type="number"
                required
                min={1}
                max={50}
                value={capacity}
                onChange={(e) => setCapacity(e.target.value)}
                className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-ops-ink font-mono font-bold focus:outline-none focus:border-ops-brand"
              />
            </div>
          </div>

          <div className="flex justify-end gap-2 pt-3 border-t border-ops-border">
            <button
              type="button"
              onClick={onClose}
              className="px-3.5 py-2 bg-stone-100 hover:bg-stone-200 text-stone-700 font-bold rounded-lg cursor-pointer"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={isSubmitting || !tableNumber.trim() || !zoneId}
              className="inline-flex items-center gap-1.5 px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark disabled:opacity-50 text-white font-bold rounded-lg cursor-pointer"
            >
              {isSubmitting && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
              <span>{mode === 'create' ? 'Tạo Bàn' : 'Lưu Thay Đổi'}</span>
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
