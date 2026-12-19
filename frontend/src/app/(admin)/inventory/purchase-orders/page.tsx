'use client';

import * as React from 'react';
import { Plus, Search, Trash2, X } from 'lucide-react';
import { generateIdempotencyKey } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import {
  apiInventoryService,
  CreatePurchaseOrderItemInput,
  formatPurchaseOrderError,
  InventoryItemStock,
  PurchaseOrder,
  PurchaseOrderStatus,
  SupplierSummary,
  validateCreatePurchaseOrderInput,
  validateReceivePurchaseOrderInput,
} from '@/services/inventory';
import { AdminToast, useAdminToast, AdminPagination, useClientPagination } from '@/components/admin';

function formatVndCurrency(amount: number): string {
  return `${new Intl.NumberFormat('vi-VN').format(Math.round(amount))}đ`;
}

function formatQty(qty: number): string {
  return new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 3 }).format(qty);
}

function formatDateTimeVn(isoString: string | null | undefined): string {
  if (!isoString) return '—';
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) return '—';
  return new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
}

function getStatusBadge(status: PurchaseOrderStatus): { label: string; className: string } {
  switch (status) {
    case 'DRAFT':
      return { label: 'DRAFT', className: 'bg-[#F6F4F0] text-[#6F6659] border-[#E9E4DC]' };
    case 'ORDERED':
      return { label: 'ORDERED', className: 'bg-amber-50 text-amber-800 border-amber-300' };
    case 'RECEIVED':
      return { label: 'RECEIVED', className: 'bg-emerald-50 text-emerald-800 border-emerald-300' };
    case 'CANCELLED':
      return { label: 'CANCELLED', className: 'bg-rose-50 text-rose-800 border-rose-300' };
  }
}

interface DraftRow {
  rowKey: string;
  itemId: string;
  quantityOrdered: string;
  unitCost: string;
}

interface ReceiveFormRow {
  itemId: string;
  itemName: string;
  unit: string;
  quantityOrdered: number;
  alreadyReceived: number;
  remaining: number;
  quantityReceived: string;
  qualityStatus: 'ACCEPTED' | 'REJECTED';
  rejectionReason: string;
}

export default function PurchaseOrdersPage() {
  const staffUser = useAuthStore((s) => s.staffUser);
  const isOwner = staffUser?.role === 'OWNER';
  const { toastMsg, showToast } = useAdminToast(3000);

  const [orders, setOrders] = React.useState<PurchaseOrder[]>([]);
  const [loading, setLoading] = React.useState(true);
  const [errorMessage, setErrorMessage] = React.useState<string | null>(null);
  const [statusFilter, setStatusFilter] = React.useState<string>('');
  const [searchQuery, setSearchQuery] = React.useState<string>('');

  // Create PO Modal
  const [createOpen, setCreateOpen] = React.useState(false);
  const [suppliers, setSuppliers] = React.useState<SupplierSummary[]>([]);
  const [inventoryItems, setInventoryItems] = React.useState<InventoryItemStock[]>([]);
  const [supplierId, setSupplierId] = React.useState('');
  const [draftRows, setDraftRows] = React.useState<DraftRow[]>([]);
  const [createError, setCreateError] = React.useState<string | null>(null);
  const [creating, setCreating] = React.useState(false);

  // Detail Drawer
  const [selectedPo, setSelectedPo] = React.useState<PurchaseOrder | null>(null);
  const [detailLoading, setDetailLoading] = React.useState(false);
  const [detailError, setDetailError] = React.useState<string | null>(null);
  const [actionBusy, setActionBusy] = React.useState(false);

  // Receive Modal
  const [receiveOpen, setReceiveOpen] = React.useState(false);
  const [receiveRows, setReceiveRows] = React.useState<ReceiveFormRow[]>([]);
  const [receiveKey, setReceiveKey] = React.useState('');
  const [receiveError, setReceiveError] = React.useState<string | null>(null);
  const [receiving, setReceiving] = React.useState(false);

  const loadOrders = React.useCallback(
    async (isActive: () => boolean = () => true) => {
      if (!isActive()) return;
      setLoading(true);
      setErrorMessage(null);
      try {
        const list = await apiInventoryService.listPurchaseOrders({
          ...(statusFilter ? { status: statusFilter } : {}),
          ...(searchQuery.trim() ? { q: searchQuery.trim() } : {}),
        });
        if (isActive()) {
          setOrders(list);
        }
      } catch (err) {
        if (!isActive()) return;
        setErrorMessage(formatPurchaseOrderError(err, 'Không thể tải danh sách đơn mua hàng.'));
      } finally {
        if (isActive()) {
          setLoading(false);
        }
      }
    },
    [statusFilter, searchQuery]
  );

  React.useEffect(() => {
    let active = true;
    loadOrders(() => active);
    return () => {
      active = false;
    };
  }, [loadOrders]);

  const openCreateModal = async () => {
    setCreateError(null);
    setSupplierId('');
    setDraftRows([
      {
        rowKey: generateIdempotencyKey(),
        itemId: '',
        quantityOrdered: '1',
        unitCost: '0',
      },
    ]);
    setCreateOpen(true);

    try {
      const [supList, itemList] = await Promise.all([
        apiInventoryService.listSuppliers(),
        apiInventoryService.getItems(),
      ]);
      setSuppliers(supList);
      setInventoryItems(itemList);
    } catch (err) {
      setCreateError(formatPurchaseOrderError(err, 'Không thể tải danh sách NCC và nguyên liệu.'));
    }
  };

  const addDraftRow = () => {
    setDraftRows((prev) => [
      ...prev,
      {
        rowKey: generateIdempotencyKey(),
        itemId: '',
        quantityOrdered: '1',
        unitCost: '0',
      },
    ]);
    setCreateError(null);
  };

  const removeDraftRow = (rowKey: string) => {
    setDraftRows((prev) => prev.filter((r) => r.rowKey !== rowKey));
    setCreateError(null);
  };

  const updateDraftRow = (rowKey: string, patch: Partial<DraftRow>) => {
    setDraftRows((prev) =>
      prev.map((row) => {
        if (row.rowKey !== rowKey) return row;
        const next = { ...row, ...patch };
        if (patch.itemId !== undefined) {
          const found = inventoryItems.find((i) => i.id === patch.itemId);
          if (found) {
            next.unitCost = String(found.costPerUnit ?? 0);
          }
        }
        return next;
      })
    );
    setCreateError(null);
  };

  const liveCreateTotal = React.useMemo(() => {
    return draftRows.reduce((sum, row) => {
      const qty = Number(row.quantityOrdered);
      const cost = Number(row.unitCost);
      if (!Number.isFinite(qty) || !Number.isFinite(cost) || qty < 0 || cost < 0) {
        return sum;
      }
      return sum + qty * cost;
    }, 0);
  }, [draftRows]);

  const handleSubmitCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    const parsedItems: CreatePurchaseOrderItemInput[] = draftRows.map((row) => ({
      itemId: row.itemId,
      quantityOrdered: row.quantityOrdered.trim() ? Number(row.quantityOrdered) : NaN,
      unitCost: row.unitCost.trim() ? Number(row.unitCost) : NaN,
    }));

    const validationErr = validateCreatePurchaseOrderInput(supplierId, parsedItems);
    if (validationErr) {
      setCreateError(validationErr);
      return;
    }

    setCreating(true);
    setCreateError(null);
    try {
      const created = await apiInventoryService.createPurchaseOrder({
        supplierId,
        items: parsedItems,
      });
      setCreateOpen(false);
      showToast(`Đã tạo PO ${created.poCode}`);
      await loadOrders();
    } catch (err) {
      setCreateError(formatPurchaseOrderError(err, 'Không thể tạo đơn mua hàng.'));
    } finally {
      setCreating(false);
    }
  };

  const detailRequestIdRef = React.useRef(0);

  const closeDetailDrawer = () => {
    detailRequestIdRef.current += 1;
    setSelectedPo(null);
    setDetailLoading(false);
    setDetailError(null);
  };

  const openDetailDrawer = async (po: PurchaseOrder) => {
    const reqId = ++detailRequestIdRef.current;
    setSelectedPo(po);
    setDetailError(null);
    setDetailLoading(true);
    try {
      const fresh = await apiInventoryService.getPurchaseOrder(po.id);
      if (detailRequestIdRef.current === reqId) {
        setSelectedPo(fresh);
      }
    } catch (err) {
      if (detailRequestIdRef.current === reqId) {
        setDetailError(formatPurchaseOrderError(err, 'Không thể tải chi tiết đơn mua hàng.'));
      }
    } finally {
      if (detailRequestIdRef.current === reqId) {
        setDetailLoading(false);
      }
    }
  };

  const handleOrderPo = async () => {
    if (!selectedPo || actionBusy) return;
    setActionBusy(true);
    setDetailError(null);
    try {
      const updated = await apiInventoryService.orderPurchaseOrder(selectedPo.id);
      setSelectedPo(updated);
      showToast(`Đã đặt hàng PO ${updated.poCode}`);
      await loadOrders();
    } catch (err) {
      setDetailError(formatPurchaseOrderError(err, 'Không thể đặt hàng PO.'));
    } finally {
      setActionBusy(false);
    }
  };

  const handleCancelPo = async () => {
    if (!selectedPo || actionBusy) return;
    if (typeof window !== 'undefined' && !window.confirm(`Xác nhận hủy đơn mua hàng ${selectedPo.poCode}?`)) {
      return;
    }
    setActionBusy(true);
    setDetailError(null);
    try {
      const updated = await apiInventoryService.cancelPurchaseOrder(selectedPo.id);
      setSelectedPo(updated);
      showToast(`Đã hủy PO ${updated.poCode}`);
      await loadOrders();
    } catch (err) {
      setDetailError(formatPurchaseOrderError(err, 'Không thể hủy PO.'));
    } finally {
      setActionBusy(false);
    }
  };

  const openReceiveModal = () => {
    if (!selectedPo) return;
    const rows: ReceiveFormRow[] = selectedPo.items
      .map((item) => {
        const remaining = Math.max(
          0,
          Number((item.quantityOrdered - (item.quantityReceived || 0)).toFixed(3))
        );
        return {
          item,
          remaining,
        };
      })
      .filter(({ item, remaining }) => remaining > 0 && item.qualityStatus !== 'REJECTED')
      .map(({ item, remaining }) => ({
        itemId: item.itemId,
        itemName: item.itemName || item.itemId,
        unit: item.unit || '',
        quantityOrdered: item.quantityOrdered,
        alreadyReceived: item.quantityReceived || 0,
        remaining,
        quantityReceived: String(remaining),
        qualityStatus: 'ACCEPTED',
        rejectionReason: '',
      }));

    if (rows.length === 0) {
      showToast('PO này không còn mặt hàng nào cần nhận');
      return;
    }

    setReceiveRows(rows);
    setReceiveKey(generateIdempotencyKey());
    setReceiveError(null);
    setReceiveOpen(true);
  };

  const updateReceiveRow = (itemId: string, patch: Partial<ReceiveFormRow>) => {
    setReceiveRows((prev) =>
      prev.map((row) => {
        if (row.itemId !== itemId) return row;
        const nextPatch: Partial<ReceiveFormRow> =
          patch.qualityStatus === 'REJECTED'
            ? { ...patch, quantityReceived: '0' }
            : patch;
        return { ...row, ...nextPatch };
      })
    );
    setReceiveError(null);
  };

  const handleSubmitReceive = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedPo || receiving) return;

    const validationRows = receiveRows.map((r) => ({
      itemId: r.itemId,
      quantityReceived: r.quantityReceived.trim() ? Number(r.quantityReceived) : NaN,
      remainingQuantity: r.remaining,
      qualityStatus: r.qualityStatus,
      rejectionReason: r.rejectionReason,
    }));

    const validationErr = validateReceivePurchaseOrderInput(validationRows);
    if (validationErr) {
      setReceiveError(validationErr);
      return;
    }

    setReceiving(true);
    setReceiveError(null);
    try {
      const updated = await apiInventoryService.receivePurchaseOrder(
        selectedPo.id,
        {
          items: receiveRows.map((r) => ({
            itemId: r.itemId,
            quantityReceived: Number(r.quantityReceived),
            qualityStatus: r.qualityStatus,
            ...(r.qualityStatus === 'REJECTED'
              ? { rejectionReason: r.rejectionReason.trim() }
              : {}),
          })),
        },
        receiveKey
      );
      setReceiveOpen(false);
      setSelectedPo(updated);
      showToast(`Đã nhận hàng cho PO ${updated.poCode} (${updated.status})`);
      await loadOrders();
    } catch (err) {
      setReceiveError(formatPurchaseOrderError(err, 'Không thể nhận hàng cho PO.'));
    } finally {
      setReceiving(false);
    }
  };

  const poPagination = useClientPagination(orders, 10);

  return (
    <div className="min-h-screen bg-[#F6F4F0] text-[#2B2118] w-full">
      <AdminToast message={toastMsg} />

      <div className="px-4 sm:px-6 lg:px-8 py-6 space-y-6 max-w-[1720px] mx-auto w-full">
        {/* Header */}
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 pb-5 border-b border-[#E9E4DC]">
          <div className="space-y-1">
            <h1 className="text-2xl sm:text-3xl font-bold tracking-tight text-[#2B2118]">
              Đơn Mua Hàng (PO)
            </h1>
          </div>

          {isOwner && (
            <button
              type="button"
              onClick={openCreateModal}
              className="inline-flex items-center justify-center gap-2 min-h-[48px] px-5 bg-[#8C1D2C] hover:bg-[#731623] text-white rounded-lg text-sm font-bold cursor-pointer transition-colors"
            >
              <Plus className="w-4 h-4" />
              <span>Tạo PO</span>
            </button>
          )}
        </div>

        {/* Filter & Table Card */}
        <div className="bg-white rounded-xl border border-[#E9E4DC] p-5 space-y-4">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 pb-3 border-b border-[#E9E4DC]">
            <div className="flex items-center gap-3 flex-wrap">
              <label htmlFor="po-status-filter" className="text-xs font-bold uppercase text-[#6F6659]">
                Trạng thái
              </label>
              <select
                id="po-status-filter"
                value={statusFilter}
                onChange={(e) => setStatusFilter(e.target.value)}
                className="min-h-[48px] px-3 rounded-lg border border-[#E9E4DC] bg-white text-sm text-[#2B2118] focus:outline-none focus:border-[#8C1D2C]"
              >
                <option value="">Tất cả</option>
                <option value="DRAFT">DRAFT</option>
                <option value="ORDERED">ORDERED</option>
                <option value="RECEIVED">RECEIVED</option>
                <option value="CANCELLED">CANCELLED</option>
              </select>
            </div>

            <div className="relative">
              <Search className="w-4 h-4 text-[#6F6659] absolute left-3 top-1/2 -translate-y-1/2" />
              <input
                type="text"
                placeholder="Tìm theo mã PO..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                className="min-h-[48px] pl-9 pr-3 bg-white border border-[#E9E4DC] rounded-lg text-sm text-[#2B2118] placeholder:text-[#6F6659] focus:outline-none focus:border-[#8C1D2C] w-64"
              />
            </div>
          </div>

          {loading ? (
            <div className="py-12 text-center text-sm text-[#6F6659]">
              Đang tải danh sách đơn mua hàng...
            </div>
          ) : errorMessage ? (
            <div className="py-12 text-center space-y-3">
              <p className="text-sm font-semibold text-rose-700">{errorMessage}</p>
              {errorMessage !== 'không có quyền, liên hệ quản lý' && (
                <button
                  type="button"
                  onClick={() => loadOrders()}
                  className="inline-flex items-center justify-center min-h-[48px] px-5 rounded-lg border border-[#E9E4DC] bg-white hover:bg-[#F6F4F0] text-sm font-bold text-[#2B2118] cursor-pointer"
                >
                  Thử lại
                </button>
              )}
            </div>
          ) : orders.length === 0 ? (
            <div className="py-12 text-center text-sm text-[#6F6659]">
              Chưa có đơn mua hàng nào
            </div>
          ) : (
            <>
            <div className="overflow-x-auto">
              <table className="w-full text-left border-collapse min-w-[780px]">
                <thead>
                  <tr className="bg-[#F6F4F0] border-y border-[#E9E4DC] text-[#2B2118] text-xs uppercase tracking-wider">
                    <th className="py-3.5 px-4 font-bold">Mã PO</th>
                    <th className="py-3.5 px-4 font-bold">Nhà Cung Cấp</th>
                    <th className="py-3.5 px-4 text-right font-bold">Tổng Tiền</th>
                    <th className="py-3.5 px-4 text-center font-bold">Trạng Thái</th>
                    <th className="py-3.5 px-4 text-right font-bold">Ngày Tạo</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#E9E4DC] text-sm">
                  {poPagination.pageItems.map((po) => {
                    const badge = getStatusBadge(po.status);
                    return (
                      <tr
                        key={po.id}
                        onClick={() => openDetailDrawer(po)}
                        className="hover:bg-[#F6F4F0]/70 cursor-pointer transition-colors"
                      >
                        <td className="py-4 px-4 font-bold text-[#8C1D2C] tabular-nums">
                          {po.poCode}
                        </td>
                        <td className="py-4 px-4 text-[#2B2118]">
                          {po.supplierName || '—'}
                        </td>
                        <td className="py-4 px-4 text-right font-bold text-[#2B2118] tabular-nums">
                          {formatVndCurrency(po.totalCost)}
                        </td>
                        <td className="py-4 px-4 text-center">
                          <span
                            className={`inline-block px-3 py-1 rounded-full text-xs font-bold border ${badge.className}`}
                          >
                            {badge.label}
                          </span>
                        </td>
                        <td className="py-4 px-4 text-right text-[#6F6659] tabular-nums">
                          {formatDateTimeVn(po.createdAt)}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
            <div className="px-4 pb-4">
              <AdminPagination
                page={poPagination.page}
                totalPages={poPagination.totalPages}
                totalItems={poPagination.totalItems}
                pageSize={poPagination.pageSize}
                onPageChange={poPagination.setPage}
                onPageSizeChange={poPagination.setPageSize}
                itemLabel="đơn mua hàng"
              />
            </div>
            </>
          )}
        </div>
      </div>

      {/* Create PO Modal */}
      {createOpen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
          role="dialog"
          aria-modal="true"
          aria-label="Tạo đơn mua hàng"
        >
          <div className="bg-white rounded-xl border border-[#E9E4DC] w-full max-w-3xl max-h-[90vh] overflow-y-auto p-6 space-y-5">
            <div className="flex items-center justify-between pb-3 border-b border-[#E9E4DC]">
              <h2 className="text-lg font-bold text-[#2B2118]">Tạo Đơn Mua Hàng (PO)</h2>
              <button
                type="button"
                disabled={creating}
                onClick={() => setCreateOpen(false)}
                aria-label="Đóng modal tạo PO"
                className="min-h-[48px] min-w-[48px] inline-flex items-center justify-center rounded-lg text-[#6F6659] hover:bg-[#F6F4F0] cursor-pointer"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <form onSubmit={handleSubmitCreate} className="space-y-4">
              <div>
                <label htmlFor="create-po-supplier" className="block text-xs font-bold text-[#2B2118] mb-1">
                  Nhà cung cấp *
                </label>
                <select
                  id="create-po-supplier"
                  value={supplierId}
                  onChange={(e) => {
                    setSupplierId(e.target.value);
                    setCreateError(null);
                  }}
                  className="w-full min-h-[48px] px-3 rounded-lg border border-[#E9E4DC] bg-white text-sm text-[#2B2118] focus:outline-none focus:border-[#8C1D2C]"
                >
                  <option value="">-- Chọn nhà cung cấp --</option>
                  {suppliers.map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.name}
                    </option>
                  ))}
                </select>
              </div>

              <div className="space-y-3">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-bold uppercase text-[#6F6659]">
                    Danh sách nguyên vật liệu
                  </span>
                  <button
                    type="button"
                    onClick={addDraftRow}
                    className="inline-flex items-center gap-1.5 min-h-[48px] px-4 rounded-lg border border-[#E9E4DC] bg-white hover:bg-[#F6F4F0] text-xs font-bold text-[#2B2118] cursor-pointer"
                  >
                    <Plus className="w-4 h-4" />
                    <span>Thêm dòng</span>
                  </button>
                </div>

                {draftRows.map((row, idx) => (
                  <div
                    key={row.rowKey}
                    className="grid grid-cols-1 sm:grid-cols-12 gap-2 items-end p-3 rounded-lg border border-[#E9E4DC] bg-[#F6F4F0]/50"
                  >
                    <div className="sm:col-span-5">
                      <label className="block text-xs font-bold text-[#6F6659] mb-1">
                        Nguyên liệu #{idx + 1}
                      </label>
                      <select
                        aria-label={`Nguyên liệu dòng ${idx + 1}`}
                        value={row.itemId}
                        onChange={(e) => updateDraftRow(row.rowKey, { itemId: e.target.value })}
                        className="w-full min-h-[48px] px-3 rounded-lg border border-[#E9E4DC] bg-white text-sm text-[#2B2118]"
                      >
                        <option value="">-- Chọn nguyên liệu --</option>
                        {inventoryItems.map((inv) => (
                          <option key={inv.id} value={inv.id}>
                            {inv.name} ({inv.unit})
                          </option>
                        ))}
                      </select>
                    </div>

                    <div className="sm:col-span-3">
                      <label className="block text-xs font-bold text-[#6F6659] mb-1">
                        Số lượng
                      </label>
                      <input
                        type="number"
                        step="0.001"
                        min="0.001"
                        aria-label={`Số lượng dòng ${idx + 1}`}
                        value={row.quantityOrdered}
                        onChange={(e) =>
                          updateDraftRow(row.rowKey, { quantityOrdered: e.target.value })
                        }
                        className="w-full min-h-[48px] px-3 rounded-lg border border-[#E9E4DC] bg-white text-sm text-[#2B2118] tabular-nums"
                      />
                    </div>

                    <div className="sm:col-span-3">
                      <label className="block text-xs font-bold text-[#6F6659] mb-1">
                        Đơn giá (VND)
                      </label>
                      <input
                        type="number"
                        step="1"
                        min="0"
                        aria-label={`Đơn giá dòng ${idx + 1}`}
                        value={row.unitCost}
                        onChange={(e) => updateDraftRow(row.rowKey, { unitCost: e.target.value })}
                        className="w-full min-h-[48px] px-3 rounded-lg border border-[#E9E4DC] bg-white text-sm text-[#2B2118] tabular-nums"
                      />
                    </div>

                    <div className="sm:col-span-1 flex justify-end">
                      <button
                        type="button"
                        onClick={() => removeDraftRow(row.rowKey)}
                        aria-label={`Xóa dòng ${idx + 1}`}
                        className="min-h-[48px] min-w-[48px] inline-flex items-center justify-center rounded-lg border border-[#E9E4DC] bg-white hover:bg-rose-50 text-rose-700 cursor-pointer"
                      >
                        <Trash2 className="w-4 h-4" />
                      </button>
                    </div>
                  </div>
                ))}
              </div>

              <div className="flex items-center justify-between pt-3 border-t border-[#E9E4DC]">
                <span className="text-sm font-bold text-[#6F6659]">Tổng tiền dự kiến:</span>
                <span className="text-lg font-bold text-[#8C1D2C] tabular-nums" data-testid="live-po-total">
                  {formatVndCurrency(liveCreateTotal)}
                </span>
              </div>

              {createError && (
                <p className="text-xs font-bold text-rose-700 bg-rose-50 border border-rose-200 rounded-lg p-3">
                  {createError}
                </p>
              )}

              <div className="flex justify-end gap-3 pt-2">
                <button
                  type="button"
                  disabled={creating}
                  onClick={() => setCreateOpen(false)}
                  className="min-h-[48px] px-5 rounded-lg border border-[#E9E4DC] bg-white text-sm font-bold text-[#2B2118] cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={creating}
                  className="min-h-[48px] px-6 rounded-lg bg-[#8C1D2C] hover:bg-[#731623] text-white text-sm font-bold cursor-pointer disabled:opacity-50"
                >
                  {creating ? 'Đang tạo...' : 'Lưu PO nháp'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Detail Drawer */}
      {selectedPo && (
        <div
          className="fixed inset-0 z-40 flex justify-end bg-black/40"
          role="dialog"
          aria-modal="true"
          aria-label={`Chi tiết đơn mua hàng ${selectedPo.poCode}`}
        >
          <div className="bg-white w-full max-w-2xl h-full overflow-y-auto p-6 space-y-5 border-l border-[#E9E4DC]">
            <div className="flex items-start justify-between gap-4 pb-4 border-b border-[#E9E4DC]">
              <div className="space-y-1">
                <div className="flex items-center gap-3">
                  <h2 className="text-xl font-bold text-[#2B2118] tabular-nums">
                    {selectedPo.poCode}
                  </h2>
                  <span
                    className={`inline-block px-3 py-1 rounded-full text-xs font-bold border ${
                      getStatusBadge(selectedPo.status).className
                    }`}
                  >
                    {selectedPo.status}
                  </span>
                </div>
                <p className="text-sm text-[#6F6659]">
                  NCC: <strong className="text-[#2B2118]">{selectedPo.supplierName || '—'}</strong>
                </p>
                <p className="text-xs text-[#6F6659]">
                  Ngày tạo: {formatDateTimeVn(selectedPo.createdAt)}
                </p>
              </div>

              <button
                type="button"
                onClick={closeDetailDrawer}
                aria-label="Đóng chi tiết PO"
                className="min-h-[48px] min-w-[48px] inline-flex items-center justify-center rounded-lg text-[#6F6659] hover:bg-[#F6F4F0] cursor-pointer"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            {detailLoading ? (
              <div className="py-8 text-center text-sm text-[#6F6659]">Đang tải chi tiết...</div>
            ) : (
              <>
                {detailError && (
                  <p className="text-xs font-bold text-rose-700 bg-rose-50 border border-rose-200 rounded-lg p-3">
                    {detailError}
                  </p>
                )}

                <div className="overflow-x-auto">
                  <table className="w-full text-left border-collapse text-sm">
                    <thead>
                      <tr className="bg-[#F6F4F0] border-y border-[#E9E4DC] text-xs uppercase text-[#2B2118]">
                        <th className="py-3 px-3 font-bold">Nguyên liệu</th>
                        <th className="py-3 px-3 text-right font-bold">Số đặt</th>
                        <th className="py-3 px-3 text-right font-bold">Đã nhận</th>
                        <th className="py-3 px-3 text-right font-bold">Đơn giá</th>
                        <th className="py-3 px-3 text-center font-bold">Chất lượng</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[#E9E4DC]">
                      {selectedPo.items.map((item) => (
                        <tr key={item.id}>
                          <td className="py-3 px-3">
                            <span className="font-semibold text-[#2B2118] block">
                              {item.itemName || item.itemId}
                            </span>
                            {item.rejectionReason && (
                              <span className="text-xs text-rose-700 block">
                                Lý do từ chối: {item.rejectionReason}
                              </span>
                            )}
                          </td>
                          <td className="py-3 px-3 text-right tabular-nums">
                            {formatQty(item.quantityOrdered)} {item.unit || ''}
                          </td>
                          <td className="py-3 px-3 text-right tabular-nums font-semibold">
                            {formatQty(item.quantityReceived)} {item.unit || ''}
                          </td>
                          <td className="py-3 px-3 text-right tabular-nums">
                            {formatVndCurrency(item.unitCost)}
                          </td>
                          <td className="py-3 px-3 text-center text-xs font-bold">
                            {item.qualityStatus}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>

                <div className="bg-[#F6F4F0] rounded-lg p-4 space-y-2 text-xs text-[#6F6659]">
                  <div className="flex justify-between text-sm font-bold text-[#2B2118]">
                    <span>Tổng tiền PO</span>
                    <span className="tabular-nums">{formatVndCurrency(selectedPo.totalCost)}</span>
                  </div>
                  <div>Người tạo: {selectedPo.orderedBy}</div>
                  {selectedPo.receivedBy && (
                    <div>
                      Người nhận: {selectedPo.receivedBy} ({formatDateTimeVn(selectedPo.receivedAt)})
                    </div>
                  )}
                </div>

                {/* Actions by status */}
                {(selectedPo.status === 'DRAFT' || selectedPo.status === 'ORDERED') && (
                  <div className="flex flex-wrap gap-3 pt-2 border-t border-[#E9E4DC]">
                    {selectedPo.status === 'DRAFT' && (
                      <button
                        type="button"
                        disabled={actionBusy}
                        onClick={handleOrderPo}
                        className="min-h-[48px] px-5 rounded-lg bg-[#8C1D2C] hover:bg-[#731623] text-white text-sm font-bold cursor-pointer disabled:opacity-50"
                      >
                        {actionBusy ? 'Đang xử lý...' : 'Đặt hàng'}
                      </button>
                    )}

                    {selectedPo.status === 'ORDERED' && (
                      <button
                        type="button"
                        disabled={actionBusy}
                        onClick={openReceiveModal}
                        className="min-h-[48px] px-5 rounded-lg bg-[#8C1D2C] hover:bg-[#731623] text-white text-sm font-bold cursor-pointer disabled:opacity-50"
                      >
                        Nhận hàng
                      </button>
                    )}

                    <button
                      type="button"
                      disabled={actionBusy}
                      onClick={handleCancelPo}
                      className="min-h-[48px] px-5 rounded-lg border border-rose-300 bg-white hover:bg-rose-50 text-rose-700 text-sm font-bold cursor-pointer disabled:opacity-50"
                    >
                      Hủy PO
                    </button>
                  </div>
                )}
              </>
            )}
          </div>
        </div>
      )}

      {/* Receive PO Modal */}
      {receiveOpen && selectedPo && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
          role="dialog"
          aria-modal="true"
          aria-label={`Nhận hàng PO ${selectedPo.poCode}`}
        >
          <div className="bg-white rounded-xl border border-[#E9E4DC] w-full max-w-3xl max-h-[90vh] overflow-y-auto p-6 space-y-5">
            <div className="flex items-center justify-between pb-3 border-b border-[#E9E4DC]">
              <h2 className="text-lg font-bold text-[#2B2118]">
                Nghiệm Thu &amp; Nhận Hàng — {selectedPo.poCode}
              </h2>
              <button
                type="button"
                disabled={receiving}
                onClick={() => setReceiveOpen(false)}
                aria-label="Đóng modal nhận hàng"
                className="min-h-[48px] min-w-[48px] inline-flex items-center justify-center rounded-lg text-[#6F6659] hover:bg-[#F6F4F0] cursor-pointer"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <form onSubmit={handleSubmitReceive} className="space-y-4">
              {receiveRows.map((row) => (
                <div
                  key={row.itemId}
                  className="p-4 rounded-lg border border-[#E9E4DC] bg-[#F6F4F0]/40 space-y-3"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <strong className="text-sm text-[#2B2118]">
                      {row.itemName} ({row.unit})
                    </strong>
                    <span className="text-xs text-[#6F6659] tabular-nums">
                      Đặt: {formatQty(row.quantityOrdered)} | Đã nhận: {formatQty(row.alreadyReceived)} | Còn lại: {formatQty(row.remaining)}
                    </span>
                  </div>

                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                    <div>
                      <label className="block text-xs font-bold text-[#6F6659] mb-1">
                        Số lượng nhận lần này
                      </label>
                      <input
                        type="number"
                        step="0.001"
                        min="0"
                        max={row.remaining}
                        disabled={row.qualityStatus === 'REJECTED' || receiving}
                        aria-label={`Số lượng nhận ${row.itemName}`}
                        value={row.quantityReceived}
                        onChange={(e) =>
                          updateReceiveRow(row.itemId, { quantityReceived: e.target.value })
                        }
                        className="w-full min-h-[48px] px-3 rounded-lg border border-[#E9E4DC] bg-white text-sm text-[#2B2118] tabular-nums disabled:bg-[#F6F4F0] disabled:text-[#6F6659]"
                      />
                    </div>

                    <div>
                      <label className="block text-xs font-bold text-[#6F6659] mb-1">
                        Chất lượng
                      </label>
                      <select
                        aria-label={`Chất lượng ${row.itemName}`}
                        value={row.qualityStatus}
                        onChange={(e) =>
                          updateReceiveRow(row.itemId, {
                            qualityStatus: e.target.value as 'ACCEPTED' | 'REJECTED',
                          })
                        }
                        className="w-full min-h-[48px] px-3 rounded-lg border border-[#E9E4DC] bg-white text-sm text-[#2B2118]"
                      >
                        <option value="ACCEPTED">ACCEPTED</option>
                        <option value="REJECTED">REJECTED</option>
                      </select>
                    </div>
                  </div>

                  {row.qualityStatus === 'REJECTED' && (
                    <div>
                      <label className="block text-xs font-bold text-rose-700 mb-1">
                        Lý do từ chối *
                      </label>
                      <input
                        type="text"
                        placeholder="Nhập lý do từ chối..."
                        aria-label={`Lý do từ chối ${row.itemName}`}
                        value={row.rejectionReason}
                        onChange={(e) =>
                          updateReceiveRow(row.itemId, { rejectionReason: e.target.value })
                        }
                        className="w-full min-h-[48px] px-3 rounded-lg border border-rose-300 bg-white text-sm text-[#2B2118]"
                      />
                    </div>
                  )}
                </div>
              ))}

              {receiveError && (
                <p className="text-xs font-bold text-rose-700 bg-rose-50 border border-rose-200 rounded-lg p-3">
                  {receiveError}
                </p>
              )}

              <div className="flex justify-end gap-3 pt-2">
                <button
                  type="button"
                  disabled={receiving}
                  onClick={() => setReceiveOpen(false)}
                  className="min-h-[48px] px-5 rounded-lg border border-[#E9E4DC] bg-white text-sm font-bold text-[#2B2118] cursor-pointer"
                >
                  Đóng
                </button>
                <button
                  type="submit"
                  disabled={receiving}
                  className="min-h-[48px] px-6 rounded-lg bg-[#8C1D2C] hover:bg-[#731623] text-white text-sm font-bold cursor-pointer disabled:opacity-50"
                >
                  {receiving ? 'Đang xác nhận...' : 'Xác nhận nhận hàng'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
