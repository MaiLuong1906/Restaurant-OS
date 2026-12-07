'use client';

import * as React from 'react';
import { Layers, Plus, Pencil, Trash2, Check, X, Loader2 } from 'lucide-react';
import type { AdminZoneDto, ZoneMutationPayload } from '@/services/adminFloorPlanService';

interface ZoneManagerModalProps {
  open: boolean;
  zones: AdminZoneDto[];
  isSubmitting: boolean;
  onClose: () => void;
  onCreateZone: (payload: ZoneMutationPayload) => Promise<void>;
  onUpdateZone: (zoneId: string, payload: ZoneMutationPayload) => Promise<void>;
  onDeleteZone: (zoneId: string) => Promise<void>;
}

export function ZoneManagerModal({
  open,
  zones,
  isSubmitting,
  onClose,
  onCreateZone,
  onUpdateZone,
  onDeleteZone,
}: ZoneManagerModalProps) {
  const [newName, setNewName] = React.useState('');
  const [newOrder, setNewOrder] = React.useState('');
  const [editingId, setEditingId] = React.useState<string | null>(null);
  const [editName, setEditName] = React.useState('');
  const [editOrder, setEditOrder] = React.useState('1');

  if (!open) return null;

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = newName.trim();
    if (!trimmed) return;
    await onCreateZone({
      name: trimmed,
      displayOrder: newOrder ? Number(newOrder) : undefined,
    });
    setNewName('');
    setNewOrder('');
  };

  const startEdit = (zone: AdminZoneDto) => {
    setEditingId(zone.id);
    setEditName(zone.name);
    setEditOrder(String(zone.displayOrder));
  };

  const saveEdit = async (zoneId: string) => {
    const trimmed = editName.trim();
    if (!trimmed) return;
    await onUpdateZone(zoneId, {
      name: trimmed,
      displayOrder: Number(editOrder) || 0,
    });
    setEditingId(null);
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Quản Lý Khu Vực Bàn Ăn"
      className="fixed inset-0 bg-stone-900/50 z-50 flex items-center justify-center p-4 backdrop-blur-xs"
    >
      <div className="bg-white rounded-xl max-w-lg w-full p-6 shadow-xl border border-ops-border space-y-4">
        <div className="flex items-center justify-between pb-3 border-b border-ops-border">
          <div className="flex items-center gap-2">
            <Layers className="w-5 h-5 text-ops-brand" />
            <h3 className="font-ops text-base font-bold text-ops-ink">Quản Lý Khu Vực Bàn Ăn</h3>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng quản lý khu vực"
            className="w-8 h-8 rounded-lg hover:bg-ops-bg text-ops-muted flex items-center justify-center cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Create new zone form */}
        <form onSubmit={handleCreate} className="flex flex-col sm:flex-row gap-2">
          <input
            type="text"
            value={newName}
            onChange={(e) => setNewName(e.target.value)}
            placeholder="Tên khu vực mới (VD: Tầng 2 VIP, Sân vườn)..."
            maxLength={100}
            className="flex-1 px-3 py-2 text-xs bg-ops-bg border border-ops-border rounded-lg text-ops-ink focus:outline-none focus:border-ops-brand"
          />
          <input
            type="number"
            min={0}
            max={999}
            value={newOrder}
            onChange={(e) => setNewOrder(e.target.value)}
            placeholder="Thứ tự"
            className="w-full sm:w-20 px-3 py-2 text-xs bg-ops-bg border border-ops-border rounded-lg text-ops-ink font-mono focus:outline-none focus:border-ops-brand"
          />
          <button
            type="submit"
            disabled={isSubmitting || !newName.trim()}
            className="inline-flex items-center justify-center gap-1.5 px-3.5 py-2 bg-ops-brand hover:bg-ops-brand-dark disabled:opacity-50 text-white text-xs font-bold rounded-lg cursor-pointer transition-colors"
          >
            {isSubmitting ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Plus className="w-3.5 h-3.5" />}
            <span>Thêm</span>
          </button>
        </form>

        {/* Zone list */}
        <div className="max-h-72 overflow-y-auto divide-y divide-stone-100 border border-stone-200 rounded-lg">
          {zones.length === 0 ? (
            <div className="p-6 text-center text-xs text-stone-500">Chưa có khu vực nào.</div>
          ) : (
            zones.map((z) => {
              const isEditing = editingId === z.id;
              return (
                <div key={z.id} className="p-3 flex items-center justify-between gap-2 text-xs bg-white">
                  {isEditing ? (
                    <div className="flex-1 flex items-center gap-2">
                      <input
                        type="text"
                        value={editName}
                        onChange={(e) => setEditName(e.target.value)}
                        className="flex-1 px-2.5 py-1.5 bg-ops-bg border border-ops-brand rounded text-xs text-ops-ink"
                      />
                      <input
                        type="number"
                        min={0}
                        max={999}
                        value={editOrder}
                        onChange={(e) => setEditOrder(e.target.value)}
                        className="w-16 px-2 py-1.5 bg-ops-bg border border-ops-border rounded text-xs font-mono text-ops-ink"
                      />
                      <button
                        type="button"
                        disabled={isSubmitting}
                        onClick={() => saveEdit(z.id)}
                        className="p-1.5 rounded bg-emerald-600 hover:bg-emerald-700 text-white cursor-pointer"
                        title="Lưu"
                      >
                        <Check className="w-3.5 h-3.5" />
                      </button>
                      <button
                        type="button"
                        onClick={() => setEditingId(null)}
                        className="p-1.5 rounded bg-stone-100 hover:bg-stone-200 text-stone-700 cursor-pointer"
                        title="Hủy"
                      >
                        <X className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  ) : (
                    <>
                      <div className="flex items-center gap-2.5 min-w-0">
                        <span className="font-mono text-[11px] font-bold px-2 py-0.5 rounded bg-stone-100 text-stone-600 border border-stone-200">
                          #{z.displayOrder}
                        </span>
                        <span className="font-semibold text-stone-900 truncate">{z.name}</span>
                        <span className="font-mono text-[11px] text-stone-500">({z.tableCount} bàn)</span>
                      </div>
                      <div className="flex items-center gap-1 shrink-0">
                        <button
                          type="button"
                          onClick={() => startEdit(z)}
                          className="p-1.5 rounded hover:bg-stone-100 text-stone-600 hover:text-stone-900 cursor-pointer"
                          title="Đổi tên / thứ tự"
                        >
                          <Pencil className="w-3.5 h-3.5" />
                        </button>
                        <button
                          type="button"
                          disabled={isSubmitting || z.tableCount > 0}
                          onClick={() => onDeleteZone(z.id)}
                          className="p-1.5 rounded hover:bg-rose-50 text-rose-600 disabled:text-stone-300 disabled:hover:bg-transparent cursor-pointer disabled:cursor-not-allowed"
                          title={z.tableCount > 0 ? 'Không thể xóa khu vực đang có bàn' : 'Xóa khu vực'}
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </>
                  )}
                </div>
              );
            })
          )}
        </div>

        <p className="text-[11px] text-stone-500">
          Lưu ý: Chỉ có thể xóa khu vực khi không còn bàn ăn nào trực thuộc.
        </p>
      </div>
    </div>
  );
}
