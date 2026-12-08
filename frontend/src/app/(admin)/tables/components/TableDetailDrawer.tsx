'use client';

import * as React from 'react';
import {
  X,
  QrCode,
  Split,
  Pencil,
  Trash2,
  Clock,
  Users,
  GitMerge,
  Loader2,
  Unlink,
} from 'lucide-react';
import type {
  AdminOrderDetailDto,
  AdminTableDto,
  BackendTableStatus,
} from '@/services/adminFloorPlanService';
import {
  TABLE_STATUS_META,
  computeBillableOrderSubtotal,
  getElapsedMinutes,
  getMergedGroupCapacity,
  getMergedGroupLabel,
  groupOrderItemsBySourceTable,
} from '../tables-helpers';
import { formatVND } from '@/lib/utils';

interface TableDetailDrawerProps {
  table: AdminTableDto | null;
  orderDetail: AdminOrderDetailDto | null;
  isOrderLoading: boolean;
  isSubmitting: boolean;
  nowMs: number;
  canManageLayout: boolean;
  canUpdateState: boolean;
  canMergeSplit: boolean;
  onClose: () => void;
  onUpdateStatus: (tableId: string, status: BackendTableStatus) => Promise<void>;
  onOpenQr: (table: AdminTableDto) => void;
  onOpenMerge: (tableId: string) => void;
  onSplitMember: (masterTableId: string, memberTableId: string) => Promise<void>;
  onEditTable: (table: AdminTableDto) => void;
  onDeleteTable: (table: AdminTableDto) => Promise<void>;
}

const ALL_STATUSES: BackendTableStatus[] = [
  'VACANT',
  'RESERVED',
  'SERVING',
  'BILLING',
  'CLEANING',
];

export function TableDetailDrawer({
  table,
  orderDetail,
  isOrderLoading,
  isSubmitting,
  nowMs,
  canManageLayout,
  canUpdateState,
  canMergeSplit,
  onClose,
  onUpdateStatus,
  onOpenQr,
  onOpenMerge,
  onSplitMember,
  onEditTable,
  onDeleteTable,
}: TableDetailDrawerProps) {
  if (!table) return null;

  const elapsed = getElapsedMinutes(table.occupiedAt, nowMs);
  const statusMeta = TABLE_STATUS_META[table.status];
  const orderItems = orderDetail?.items ?? [];
  const subtotal =
    orderItems.length > 0
      ? computeBillableOrderSubtotal(orderItems)
      : orderDetail?.totalAmount ?? 0;
  const isMergedMaster = (table.mergedMemberTables?.length ?? 0) > 0;
  const displayLabel = getMergedGroupLabel(table);
  const displayCapacity = getMergedGroupCapacity(table);
  const groupedItems = groupOrderItemsBySourceTable(table, orderItems);

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={`Chi Tiết ${displayLabel}`}
      className="fixed inset-0 z-50 overflow-hidden flex justify-end"
    >
      <div
        role="presentation"
        onClick={onClose}
        className="fixed inset-0 bg-stone-900/40 backdrop-blur-xs transition-opacity"
      />
      <div className="relative w-full max-w-md bg-white h-full shadow-2xl border-l border-ops-border flex flex-col justify-between z-10">
        {/* Header */}
        <div className="p-5 border-b border-ops-border flex items-start justify-between gap-3">
          <div className="space-y-1">
            <div className="flex items-center gap-2 flex-wrap">
              <h3 className="font-ops text-xl font-bold text-ops-ink">{displayLabel}</h3>
              <span className="font-mono text-xs px-2 py-0.5 rounded bg-ops-bg text-ops-muted font-semibold border border-ops-border inline-flex items-center gap-1">
                <Users className="w-3 h-3" />
                {displayCapacity} chỗ
              </span>
              <span
                className={`text-[11px] font-bold px-2 py-0.5 rounded border ${statusMeta.badgeClass}`}
              >
                {statusMeta.label}
              </span>
            </div>
            <p className="text-xs text-ops-muted">
              Khu vực: <strong className="text-stone-800">{table.zoneName ?? 'Chưa phân khu'}</strong>
              {elapsed > 0 && (
                <span className="ml-2 inline-flex items-center gap-1 font-mono text-stone-700">
                  · <Clock className="w-3 h-3" /> {elapsed} phút
                </span>
              )}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng chi tiết bàn"
            className="w-8 h-8 rounded-lg hover:bg-ops-bg text-ops-muted hover:text-ops-ink flex items-center justify-center cursor-pointer"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Body */}
        <div className="p-5 overflow-y-auto flex-1 space-y-5 text-xs">
          {/* Merged Table Banner */}
          {table.mergedIntoTableNumber && (
            <div className="p-3 rounded-lg bg-amber-50 border border-amber-200 text-amber-900 flex items-center gap-2">
              <GitMerge className="w-4 h-4 shrink-0" />
              <span>
                Bàn này đang được gộp vào bàn chính <strong>{table.mergedIntoTableNumber}</strong>.
              </span>
            </div>
          )}

          {table.mergedMemberTables && table.mergedMemberTables.length > 0 && (
            <div className="p-3 rounded-lg bg-stone-50 border border-stone-200 space-y-2">
              <div className="flex items-center gap-1.5 font-bold text-stone-800">
                <GitMerge className="w-3.5 h-3.5 text-ops-brand" />
                <span>Bàn thành viên đang gộp cùng ({table.mergedMemberTables.length}):</span>
              </div>
              <div className="flex flex-wrap gap-1.5">
                {table.mergedMemberTables.map((m) => (
                  <span
                    key={m.tableId}
                    className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md bg-white border border-stone-200 font-mono text-[11px] font-bold text-stone-800"
                  >
                    <span>{m.tableNumber}</span>
                    {canMergeSplit && (
                      <button
                        type="button"
                        disabled={isSubmitting}
                        onClick={() => onSplitMember(table.id, m.tableId)}
                        className="text-rose-600 hover:text-rose-800 cursor-pointer"
                        title={`Tách bàn ${m.tableNumber}`}
                      >
                        <Unlink className="w-3 h-3" />
                      </button>
                    )}
                  </span>
                ))}
              </div>
            </div>
          )}

          {/* Quick Status Changer */}
          {canUpdateState && (
            <div className="space-y-2">
              <span className="font-mono text-[10px] uppercase font-bold text-ops-muted block">
                Điều Phối Trạng Thái Bàn:
              </span>
              <div className="grid grid-cols-3 gap-1.5">
                {ALL_STATUSES.map((st) => (
                  <button
                    key={st}
                    type="button"
                    disabled={isSubmitting || table.status === st}
                    onClick={() => onUpdateStatus(table.id, st)}
                    className={`py-1.5 px-2 rounded font-mono text-[11px] font-semibold border transition-colors cursor-pointer disabled:cursor-default ${
                      table.status === st
                        ? 'bg-ops-brand text-white border-ops-brand'
                        : 'bg-ops-bg border-ops-border text-ops-ink hover:bg-stone-200'
                    }`}
                  >
                    {TABLE_STATUS_META[st].shortLabel}
                  </button>
                ))}
              </div>
            </div>
          )}

          {/* Active Order Items */}
          <div className="space-y-2 pt-3 border-t border-ops-border">
            <div className="flex items-center justify-between">
              <span className="font-mono text-[10px] uppercase font-bold text-ops-muted">
                Đơn Hàng Hiện Tại {orderDetail?.orderCode ? `(${orderDetail.orderCode})` : ''}
              </span>
              {orderItems.length > 0 && (
                <span className="font-mono text-[11px] font-bold text-stone-700">
                  {orderItems.length} dòng món
                </span>
              )}
            </div>

            {isOrderLoading ? (
              <div className="p-6 flex items-center justify-center gap-2 text-stone-500 bg-ops-bg rounded-lg border border-ops-border">
                <Loader2 className="w-4 h-4 animate-spin" />
                <span>Đang tải đơn hàng...</span>
              </div>
            ) : !table.currentOrderId || orderItems.length === 0 ? (
              <div className="p-5 text-center text-ops-muted bg-ops-bg rounded-lg border border-ops-border">
                Bàn hiện chưa có món gọi đang mở.
              </div>
            ) : isMergedMaster ? (
              <div className="space-y-3">
                {groupedItems.map((group) => (
                  <div
                    key={group.tableId}
                    className="rounded-lg border border-stone-200 overflow-hidden bg-white"
                  >
                    <div className="px-3 py-2 bg-stone-100/80 border-b border-stone-200 flex items-center justify-between gap-2">
                      <div className="flex items-center gap-1.5 min-w-0">
                        <span className="font-bold text-stone-900 truncate">{group.tableNumber}</span>
                        <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-white border border-stone-200 text-stone-600">
                          {group.isMaster ? 'Bàn chính' : 'Bàn gộp'}
                        </span>
                      </div>
                      <div className="flex items-center gap-2 shrink-0">
                        <span className="font-mono font-bold text-stone-800">
                          {formatVND(group.subtotal)}
                        </span>
                        {!group.isMaster && canMergeSplit && (
                          <button
                            type="button"
                            disabled={isSubmitting}
                            onClick={() => onSplitMember(table.id, group.tableId)}
                            className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 text-[10px] font-bold cursor-pointer disabled:opacity-50"
                            title={`Tách ${group.tableNumber} ra khỏi nhóm gộp`}
                          >
                            <Unlink className="w-3 h-3" />
                            <span>Tách</span>
                          </button>
                        )}
                      </div>
                    </div>
                    {group.items.length === 0 ? (
                      <div className="p-3 text-[11px] text-stone-500 italic">
                        Chưa có món riêng từ bàn này.
                      </div>
                    ) : (
                      <div className="divide-y divide-stone-100">
                        {group.items.map((item) => (
                          <div
                            key={item.id}
                            className="p-2.5 flex items-start justify-between gap-2"
                          >
                            <div className="min-w-0">
                              <strong className="text-ops-ink block truncate">
                                {item.quantity}x {item.dishNameSnapshot}
                                {item.portionNameSnapshot ? ` (${item.portionNameSnapshot})` : ''}
                              </strong>
                              <span className="text-[11px] text-ops-muted">
                                Trạng thái: {item.status}
                                {item.notes ? ` · ${item.notes}` : ''}
                              </span>
                            </div>
                            <span className="font-mono font-bold text-ops-ink shrink-0">
                              {formatVND(Math.round(item.unitPrice) * item.quantity)}
                            </span>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                ))}
              </div>
            ) : (
              <div className="space-y-2">
                {orderItems.map((item) => (
                  <div
                    key={item.id}
                    className="p-3 rounded-lg bg-ops-bg border border-ops-border flex items-start justify-between gap-2"
                  >
                    <div className="min-w-0">
                      <strong className="text-ops-ink block truncate">
                        {item.quantity}x {item.dishNameSnapshot}
                        {item.portionNameSnapshot ? ` (${item.portionNameSnapshot})` : ''}
                      </strong>
                      <span className="text-[11px] text-ops-muted">
                        Trạng thái: {item.status}
                        {item.notes ? ` · ${item.notes}` : ''}
                      </span>
                    </div>
                    <span className="font-mono font-bold text-ops-ink shrink-0">
                      {formatVND(Math.round(item.unitPrice) * item.quantity)}
                    </span>
                  </div>
                ))}
              </div>
            )}
          </div>

          {/* Totals */}
          {subtotal > 0 && (
            <div className="p-3.5 bg-ops-bg rounded-lg space-y-1.5 font-mono border border-ops-border">
              <div className="flex justify-between text-sm font-bold text-ops-ink">
                <span>Tạm tính hiện tại:</span>
                <span className="text-ops-brand">{formatVND(subtotal)}</span>
              </div>
            </div>
          )}
        </div>

        {/* Footer Actions */}
        <div className="p-4 border-t border-ops-border bg-white space-y-2">
          <div className="grid grid-cols-2 gap-2">
            {(canManageLayout || Boolean(table.qrCodeToken)) && (
              <button
                type="button"
                onClick={() => onOpenQr(table)}
                className="py-2.5 px-3 bg-ops-bg border border-ops-border hover:bg-stone-200 text-ops-ink text-xs font-mono uppercase rounded-lg font-bold flex items-center justify-center gap-1.5 cursor-pointer"
              >
                <QrCode className="w-4 h-4 text-ops-brand" />
                <span>Mã QR Bàn</span>
              </button>
            )}

            {canMergeSplit && (
              <button
                type="button"
                onClick={() => onOpenMerge(table.id)}
                className="py-2.5 px-3 bg-ops-bg border border-ops-border hover:bg-stone-200 text-ops-ink text-xs font-mono uppercase rounded-lg font-bold flex items-center justify-center gap-1.5 cursor-pointer"
              >
                <Split className="w-4 h-4 text-ops-brand" />
                <span>Gộp Bàn</span>
              </button>
            )}
          </div>

          {canManageLayout && (
            <div className="grid grid-cols-2 gap-2 pt-1">
              <button
                type="button"
                onClick={() => onEditTable(table)}
                className="py-2 px-3 bg-white border border-stone-300 hover:bg-stone-50 text-stone-800 text-xs font-bold rounded-lg flex items-center justify-center gap-1.5 cursor-pointer"
              >
                <Pencil className="w-3.5 h-3.5" />
                <span>Sửa Thông Số</span>
              </button>
              <button
                type="button"
                disabled={isSubmitting || table.status !== 'VACANT'}
                onClick={() => onDeleteTable(table)}
                className="py-2 px-3 bg-rose-50 hover:bg-rose-100 border border-rose-200 text-rose-700 disabled:opacity-40 text-xs font-bold rounded-lg flex items-center justify-center gap-1.5 cursor-pointer disabled:cursor-not-allowed"
                title={
                  table.status !== 'VACANT'
                    ? 'Chỉ được xóa bàn đang ở trạng thái Trống'
                    : 'Xóa bàn ăn'
                }
              >
                <Trash2 className="w-3.5 h-3.5" />
                <span>Xóa Bàn</span>
              </button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
