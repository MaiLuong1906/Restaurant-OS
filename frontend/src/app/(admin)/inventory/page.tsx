'use client';

import * as React from 'react';
import {
  Truck,
  CheckSquare,
  Search,
  Plus,
  X,
  History,
} from 'lucide-react';
import Link from 'next/link';
import { formatVND, generateIdempotencyKey } from '@/lib/utils';
import { ApiError } from '@/lib/api-client';
import {
  apiInventoryService,
  filterInventoryItems,
  formatStockInError,
  InventoryItemStock,
  validateStockInInput,
} from '@/services/inventory';
import { AdminToast, useAdminToast, KpiCard, AdminPagination, useClientPagination } from '@/components/admin';

export default function AdminInventoryPage() {
  const [stockItems, setStockItems] = React.useState<InventoryItemStock[]>([]);
  const [loading, setLoading] = React.useState(true);
  const [errorMessage, setErrorMessage] = React.useState<string | null>(null);
  const [searchQuery, setSearchQuery] = React.useState('');
  const { toastMsg, showToast } = useAdminToast(3000);

  // Modal Nhập kho (INV-2)
  const [stockInOpen, setStockInOpen] = React.useState(false);
  const [selectedItemId, setSelectedItemId] = React.useState('');
  const [quantityInput, setQuantityInput] = React.useState('');
  const [unitCostInput, setUnitCostInput] = React.useState('');
  const [supplierIdInput, setSupplierIdInput] = React.useState('');
  const [notesInput, setNotesInput] = React.useState('');
  const [idempotencyKey, setIdempotencyKey] = React.useState('');
  const [stockInError, setStockInError] = React.useState<string | null>(null);
  const [submittingStockIn, setSubmittingStockIn] = React.useState(false);

  const loadInventory = React.useCallback(async (isActive: () => boolean = () => true) => {
    if (!isActive()) return;
    setLoading(true);
    setErrorMessage(null);
    try {
      const items = await apiInventoryService.getItems();
      if (isActive()) {
        setStockItems(items);
      }
    } catch (err) {
      if (!isActive()) return;
      if (err instanceof ApiError && (err.status === 401 || err.status === 403)) {
        setErrorMessage('không có quyền xem kho, liên hệ quản lý');
      } else {
        setErrorMessage(
          err instanceof Error ? err.message : 'Không thể tải dữ liệu tồn kho.'
        );
      }
    } finally {
      if (isActive()) {
        setLoading(false);
      }
    }
  }, []);

  React.useEffect(() => {
    let active = true;
    loadInventory(() => active);
    return () => {
      active = false;
    };
  }, [loadInventory]);

  const handleDeferredAction = () => {
    showToast('Chức năng này làm ở case sau');
  };

  const supplierOptions = React.useMemo(() => {
    const map = new Map<string, string>();
    for (const item of stockItems) {
      if (item.preferredSupplierId && item.preferredSupplierName) {
        map.set(item.preferredSupplierId, item.preferredSupplierName);
      }
    }
    return Array.from(map.entries()).map(([id, name]) => ({ id, name }));
  }, [stockItems]);

  const openStockInModal = (item?: InventoryItemStock) => {
    const target = item || stockItems[0];
    if (!target) {
      showToast('Chưa có nguyên vật liệu để nhập kho');
      return;
    }
    setSelectedItemId(target.id);
    setQuantityInput('');
    setUnitCostInput(String(target.costPerUnit ?? 0));
    setSupplierIdInput(target.preferredSupplierId || '');
    setNotesInput('');
    setIdempotencyKey(generateIdempotencyKey());
    setStockInError(null);
    setStockInOpen(true);
  };

  const handleSelectItemInModal = (nextItemId: string) => {
    setSelectedItemId(nextItemId);
    const found = stockItems.find((i) => i.id === nextItemId);
    if (found) {
      setUnitCostInput(String(found.costPerUnit ?? 0));
      setSupplierIdInput(found.preferredSupplierId || '');
    }
    setIdempotencyKey(generateIdempotencyKey());
    setStockInError(null);
  };

  const handleSubmitStockIn = async (e: React.FormEvent) => {
    e.preventDefault();
    const targetItem = stockItems.find((i) => i.id === selectedItemId);
    if (!targetItem) {
      setStockInError('Vui lòng chọn nguyên vật liệu');
      return;
    }

    if (!quantityInput.trim() || !unitCostInput.trim()) {
      setStockInError('Vui lòng nhập đầy đủ số lượng và đơn giá');
      return;
    }

    const quantity = Number(quantityInput);
    const unitCost = Number(unitCostInput);
    const validationErr = validateStockInInput(quantity, unitCost);
    if (validationErr) {
      setStockInError(validationErr);
      return;
    }

    setSubmittingStockIn(true);
    setStockInError(null);
    try {
      const res = await apiInventoryService.stockIn({
        itemId: targetItem.id,
        quantity,
        unitCost,
        ...(supplierIdInput ? { supplierId: supplierIdInput } : {}),
        ...(notesInput.trim() ? { notes: notesInput.trim() } : {}),
        idempotencyKey,
      });

      if (res.itemId && res.itemId !== targetItem.id) {
        setStockInError('Dữ liệu trả về không khớp nguyên liệu đã chọn');
        return;
      }

      const updatedId = res.itemId || targetItem.id;
      setStockItems((prev) =>
        prev.map((item) => {
          if (item.id !== updatedId) return item;
          const nextStatus =
            res.newStock <= 0
              ? 'out'
              : res.newStock <= item.minimumThreshold
              ? 'low'
              : 'ok';
          return {
            ...item,
            currentStock: res.newStock,
            costPerUnit: res.newCostPerUnit,
            totalValue: Math.round(res.newStock * res.newCostPerUnit),
            status: nextStatus,
          };
        })
      );

      setStockInOpen(false);
      showToast(
        `Đã nhập kho ${quantity} ${targetItem.unit} ${targetItem.name} (tồn mới: ${res.newStock} ${targetItem.unit})`
      );
    } catch (err) {
      setStockInError(formatStockInError(err));
    } finally {
      setSubmittingStockIn(false);
    }
  };

  const totalInventoryValue = stockItems.reduce((sum, item) => sum + item.totalValue, 0);
  const lowStockCount = stockItems.filter(
    (i) => i.status === 'low' || i.status === 'out'
  ).length;

  const filteredItems = filterInventoryItems(stockItems, searchQuery);
  const stockPagination = useClientPagination(filteredItems, 10);

  return (
    <div className="w-full">
      {/* Toast Alert */}
      <AdminToast message={toastMsg} />

      <div className="px-4 sm:px-6 lg:px-8 py-5 sm:py-6 space-y-5 sm:space-y-6 max-w-[1720px] mx-auto w-full">
        {/* Top Header */}
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-6 pb-6 border-b border-stone-200">
          <div className="space-y-1">
            <h1 className="font-ops text-xl sm:text-2xl lg:text-3xl font-bold tracking-tight text-stone-900">
              Tồn Kho Nguyên Vật Liệu &amp; Nhập Kho
            </h1>
          </div>

          <div className="flex items-center gap-3 shrink-0 flex-wrap">
            {/* Tạm ẩn nút Biên Bản Kiểm Kê (4 Mắt) khi tính năng Kiểm kê đang ẩn */}
            {false && (
              <button
                onClick={handleDeferredAction}
                className="inline-flex items-center gap-2 px-3.5 py-2.5 bg-white text-stone-800 border border-stone-200 hover:bg-stone-50 rounded-lg shadow-2xs text-xs font-mono uppercase tracking-wider font-bold cursor-pointer transition-colors"
              >
                <CheckSquare className="h-4 w-4 text-stone-600" />
                <span>Biên Bản Kiểm Kê (4 Mắt)</span>
              </button>
            )}
            <Link
              href="/inventory/audits?tab=countHistory"
              className="inline-flex items-center gap-2 px-4 py-3 min-h-[48px] bg-white text-ops-brand border-2 border-ops-brand hover:bg-ops-brand hover:text-white rounded-lg shadow-xs text-sm font-bold cursor-pointer transition-colors"
            >
              <History className="h-5 w-5" />
              <span>Lịch sử kiểm đếm</span>
            </Link>
            <button
              onClick={() => openStockInModal()}
              className="inline-flex items-center gap-2 px-4 py-2.5 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg shadow-xs text-xs font-mono uppercase tracking-wider font-bold cursor-pointer transition-colors"
            >
              <Truck className="h-4 w-4" />
              <span>+ Nhập Kho</span>
            </button>
          </div>
        </div>

        {/* KPI Blocks */}
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
          <KpiCard
            title="Tổng Giá Trị Kho Tồn"
            value={formatVND(totalInventoryValue)}
            subtext="Định giá theo phương pháp FIFO"
          />
          <KpiCard
            title="Cảnh Báo Chạm Ngưỡng An Toàn"
            value={<span className="text-rose-700">{lowStockCount} Mặt hàng</span>}
            badge={{ text: 'Sắp hết', variant: 'danger' }}
            subtext={<span className="text-rose-800 font-bold">Cần nhập bổ sung nguyên liệu</span>}
          />
          <KpiCard
            title="Vòng Quay Tồn Kho (ITR)"
            value="4.2 Lượt / Tháng"
            badge={{ text: 'Tốt', variant: 'success' }}
            subtext={<span className="text-emerald-700 font-bold">Tốc độ luân chuyển tốt</span>}
          />
          {/* Tạm ẩn thẻ Sai Số Kiểm Kê Định Kỳ khi tính năng Kiểm kê đang ẩn */}
          {false && (
            <KpiCard
              title="Sai Số Kiểm Kê Định Kỳ"
              value={<span className="text-emerald-700">0.08%</span>}
              badge={{ text: 'Chuẩn', variant: 'neutral' }}
              subtext="Dưới ngưỡng trần cho phép (0.5%)"
            />
          )}
        </div>

        {/* Filters & Table Container */}
        <div className="bg-white rounded-xl border border-stone-200 p-5 shadow-2xs space-y-4">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 pb-3 border-b border-stone-200">
            <span className="text-xs font-mono uppercase tracking-wider font-bold text-stone-600">
              Danh sách nguyên vật liệu ({filteredItems.length})
            </span>

            {/* Search Input */}
            <div className="relative">
              <Search className="w-4 h-4 text-stone-500 absolute left-3 top-1/2 -translate-y-1/2" />
              <input
                type="text"
                placeholder="Tìm mã, tên nguyên liệu, nhà cung cấp..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                className="pl-9 pr-3 py-1.5 bg-stone-50 border border-stone-200 rounded-lg text-xs font-sans text-stone-900 placeholder:text-stone-500 focus:outline-none focus:border-ops-brand w-56 sm:w-64"
              />
            </div>
          </div>

          {loading ? (
            <div className="py-12 text-center text-sm font-medium text-stone-500">
              Đang tải dữ liệu tồn kho...
            </div>
          ) : errorMessage ? (
            <div className="py-12 text-center">
              <p className="text-sm font-semibold text-rose-700">{errorMessage}</p>
            </div>
          ) : (
            <>
            <div className="overflow-x-auto">
              <table className="w-full text-left border-collapse min-w-[980px]">
                <thead>
                  <tr className="bg-stone-100 border-y border-stone-200 text-stone-800 font-mono text-xs uppercase tracking-wider">
                    <th className="py-3.5 px-4 font-bold">Mặt Hàng</th>
                    <th className="py-3.5 px-4 font-bold border-r border-stone-200">Nhà Cung Cấp Ưu Tiên</th>
                    <th className="py-3.5 px-4 text-right font-bold border-r border-stone-200">Tồn Thực Tế</th>
                    <th className="py-3.5 px-4 text-right font-bold border-r border-stone-200">Mức An Toàn</th>
                    <th className="py-3.5 px-4 text-right font-bold border-r border-stone-200">Đơn Giá Nhập</th>
                    <th className="py-3.5 px-4 text-right font-bold border-r border-stone-200">Tổng Giá Trị</th>
                    <th className="py-3.5 px-4 text-center font-bold">Trạng Thái</th>
                    <th className="py-3.5 px-4 text-center font-bold">Thao Tác</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-stone-200 font-mono text-sm">
                  {stockPagination.pageItems.length === 0 ? (
                    <tr>
                      <td colSpan={8} className="py-10 text-center text-stone-500 font-sans text-sm">
                        Không tìm thấy nguyên vật liệu nào phù hợp.
                      </td>
                    </tr>
                  ) : (
                    stockPagination.pageItems.map((item) => (
                    <tr key={item.id} className="hover:bg-stone-50/80 transition-colors">
                      <td className="py-4 px-4 font-sans">
                        <div>
                          <strong className="text-stone-900 text-sm font-bold block">{item.name}</strong>
                          <span className="font-mono text-xs text-ops-brand font-bold block pt-0.5">
                            {item.code}
                          </span>
                        </div>
                      </td>
                      <td className="py-4 px-4 font-sans text-xs sm:text-sm font-medium text-stone-700 border-r border-stone-200/80">
                        {item.preferredSupplierName ?? '—'}
                      </td>
                      <td className="py-4 px-4 text-right font-extrabold text-stone-900 text-base border-r border-stone-200/80">
                        {item.currentStock} <span className="text-xs font-semibold text-stone-500">{item.unit}</span>
                      </td>
                      <td className="py-4 px-4 text-right text-stone-600 font-semibold text-sm border-r border-stone-200/80">
                        {item.minimumThreshold} <span className="text-xs text-stone-500">{item.unit}</span>
                      </td>
                      <td className="py-4 px-4 text-right text-stone-800 font-semibold text-sm border-r border-stone-200/80">
                        {formatVND(item.costPerUnit)}
                      </td>
                      <td className="py-4 px-4 text-right font-extrabold text-stone-900 text-sm sm:text-base border-r border-stone-200/80">
                        {formatVND(item.totalValue)}
                      </td>
                      <td className="py-4 px-4 text-center font-sans">
                        <span
                          className={`px-3 py-1.5 rounded-lg text-xs font-extrabold border inline-block tracking-wide shadow-2xs ${
                            item.status === 'ok'
                              ? 'bg-emerald-100/90 text-emerald-900 border-emerald-300'
                              : item.status === 'low'
                              ? 'bg-amber-100 text-amber-900 border-amber-300'
                              : 'bg-rose-100 text-rose-900 border-rose-300 animate-pulse'
                          }`}
                        >
                          {item.status === 'ok' ? 'AN TOÀN' : item.status === 'low' ? 'SẮP HẾT' : 'HẾT HÀNG'}
                        </span>
                      </td>
                      <td className="py-4 px-4 text-center">
                        <button
                          onClick={() => openStockInModal(item)}
                          title={`Nhập kho cho ${item.name}`}
                          className="w-8 h-8 inline-flex items-center justify-center p-1.5 bg-stone-100 hover:bg-stone-900 hover:text-white border border-stone-200 text-stone-700 rounded-lg transition-colors cursor-pointer shadow-2xs"
                        >
                          <Plus className="w-4 h-4" />
                        </button>
                      </td>
                    </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
            <div className="px-4 pb-4">
              <AdminPagination
                page={stockPagination.page}
                totalPages={stockPagination.totalPages}
                totalItems={stockPagination.totalItems}
                pageSize={stockPagination.pageSize}
                onPageChange={stockPagination.setPage}
                onPageSizeChange={stockPagination.setPageSize}
                itemLabel="nguyên liệu"
              />
            </div>
            </>
          )}
        </div>
      </div>

      {/* Modal Nhập kho trực tiếp (INV-2) */}
      {stockInOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/50 backdrop-blur-xs">
          <div className="bg-white border border-stone-200 rounded-xl shadow-2xl w-full max-w-md p-6 space-y-5">
            <div className="flex items-center justify-between pb-3 border-b border-stone-200">
              <div>
                <h2 className="text-lg font-bold text-stone-900">Nhập kho</h2>
              </div>
              <button
                type="button"
                disabled={submittingStockIn}
                onClick={() => setStockInOpen(false)}
                className="p-1.5 rounded-lg text-stone-500 hover:bg-stone-100 hover:text-stone-800"
                aria-label="Đóng modal nhập kho"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <form onSubmit={handleSubmitStockIn} className="space-y-4">
              <div>
                <label className="block text-xs font-bold text-stone-700 mb-1">
                  Nguyên vật liệu
                </label>
                <select
                  value={selectedItemId}
                  onChange={(e) => handleSelectItemInModal(e.target.value)}
                  className="w-full h-10 px-3 rounded-lg border border-stone-200 bg-white text-sm text-stone-900 focus:outline-none focus:border-ops-brand"
                >
                  {stockItems.map((item) => (
                    <option key={item.id} value={item.id}>
                      {item.name} ({item.code}) — tồn {item.currentStock} {item.unit}
                    </option>
                  ))}
                </select>
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-bold text-stone-700 mb-1">
                    Số lượng nhập *
                  </label>
                  <input
                    type="number"
                    step="0.001"
                    min="0.001"
                    required
                    placeholder="VD: 5"
                    value={quantityInput}
                    onChange={(e) => {
                      setQuantityInput(e.target.value);
                      setIdempotencyKey(generateIdempotencyKey());
                      if (stockInError) setStockInError(null);
                    }}
                    className="w-full h-10 px-3 rounded-lg border border-stone-200 bg-white text-sm text-stone-900 focus:outline-none focus:border-ops-brand"
                  />
                </div>

                <div>
                  <label className="block text-xs font-bold text-stone-700 mb-1">
                    Đơn giá (VND) *
                  </label>
                  <input
                    type="number"
                    step="1"
                    min="0"
                    required
                    placeholder="VD: 200000"
                    value={unitCostInput}
                    onChange={(e) => {
                      setUnitCostInput(e.target.value);
                      setIdempotencyKey(generateIdempotencyKey());
                      if (stockInError) setStockInError(null);
                    }}
                    className="w-full h-10 px-3 rounded-lg border border-stone-200 bg-white text-sm text-stone-900 focus:outline-none focus:border-ops-brand"
                  />
                </div>
              </div>

              <div>
                <label className="block text-xs font-bold text-stone-700 mb-1">
                  Nhà cung cấp (không bắt buộc)
                </label>
                <select
                  value={supplierIdInput}
                  onChange={(e) => {
                    setSupplierIdInput(e.target.value);
                    setIdempotencyKey(generateIdempotencyKey());
                  }}
                  className="w-full h-10 px-3 rounded-lg border border-stone-200 bg-white text-sm text-stone-900 focus:outline-none focus:border-ops-brand"
                >
                  <option value="">-- Không chọn nhà cung cấp --</option>
                  {supplierOptions.map((sup) => (
                    <option key={sup.id} value={sup.id}>
                      {sup.name}
                    </option>
                  ))}
                </select>
              </div>

              <div>
                <label className="block text-xs font-bold text-stone-700 mb-1">
                  Ghi chú (không bắt buộc)
                </label>
                <input
                  type="text"
                  placeholder="VD: Nhập hàng ca sáng"
                  value={notesInput}
                  onChange={(e) => setNotesInput(e.target.value)}
                  className="w-full h-10 px-3 rounded-lg border border-stone-200 bg-white text-sm text-stone-900 focus:outline-none focus:border-ops-brand"
                />
              </div>

              {stockInError && (
                <div className="p-3 rounded-lg bg-rose-50 border border-rose-200 text-xs font-semibold text-rose-700">
                  {stockInError}
                </div>
              )}

              <div className="flex items-center justify-end gap-2 pt-2">
                <button
                  type="button"
                  disabled={submittingStockIn}
                  onClick={() => setStockInOpen(false)}
                  className="h-10 px-4 rounded-lg border border-stone-200 bg-white hover:bg-stone-50 text-sm font-semibold text-stone-700"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submittingStockIn}
                  className="h-10 px-5 rounded-lg bg-ops-brand hover:bg-ops-brand-dark text-white text-sm font-bold disabled:opacity-50"
                >
                  {submittingStockIn ? 'Đang nhập kho...' : 'Xác nhận nhập kho'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
