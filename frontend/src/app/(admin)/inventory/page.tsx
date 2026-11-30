'use client';

import * as React from 'react';
import {
  Truck,
  CheckSquare,
  Search,
  Plus,
} from 'lucide-react';
import { formatVND } from '@/lib/utils';
import { ApiError } from '@/lib/api-client';
import { apiInventoryService, filterInventoryItems, InventoryItemStock } from '@/services/inventory';
import { AdminToast, useAdminToast, KpiCard } from '@/components/admin';

export default function AdminInventoryPage() {
  const [stockItems, setStockItems] = React.useState<InventoryItemStock[]>([]);
  const [loading, setLoading] = React.useState(true);
  const [errorMessage, setErrorMessage] = React.useState<string | null>(null);
  const [searchQuery, setSearchQuery] = React.useState('');
  const { toastMsg, showToast } = useAdminToast(3000);

  React.useEffect(() => {
    let active = true;
    const loadInventory = async () => {
      setLoading(true);
      setErrorMessage(null);
      try {
        const items = await apiInventoryService.getItems();
        if (active) {
          setStockItems(items);
        }
      } catch (err) {
        if (!active) return;
        if (err instanceof ApiError && (err.status === 401 || err.status === 403)) {
          setErrorMessage('không có quyền xem kho, liên hệ quản lý');
        } else {
          setErrorMessage(
            err instanceof Error ? err.message : 'Không thể tải dữ liệu tồn kho.'
          );
        }
      } finally {
        if (active) {
          setLoading(false);
        }
      }
    };

    loadInventory();
    return () => {
      active = false;
    };
  }, []);

  const handleDeferredAction = () => {
    showToast('Chức năng này làm ở case sau');
  };

  const totalInventoryValue = stockItems.reduce((sum, item) => sum + item.totalValue, 0);
  const lowStockCount = stockItems.filter(
    (i) => i.status === 'low' || i.status === 'out'
  ).length;

  const filteredItems = filterInventoryItems(stockItems, searchQuery);

  return (
    <div className="w-full">
      {/* Toast Alert */}
      <AdminToast message={toastMsg} />

      <div className="px-4 sm:px-6 lg:px-8 py-5 sm:py-6 space-y-5 sm:space-y-6 max-w-[1720px] mx-auto w-full">
        {/* Top Header */}
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-6 pb-6 border-b border-stone-200">
          <div className="space-y-1">
            <h1 className="font-ops text-xl sm:text-2xl lg:text-3xl font-bold tracking-tight text-stone-900">
              Tồn Kho Nguyên Vật Liệu &amp; Nhập PO
            </h1>
            <p className="text-sm font-medium text-stone-600">
              Kiểm soát số lượng tồn kho theo thời gian thực, nghiệm thu đơn nhập và kiểm kê định kỳ
            </p>
          </div>

          <div className="flex items-center gap-3 shrink-0 flex-wrap">
            <button
              onClick={handleDeferredAction}
              className="inline-flex items-center gap-2 px-3.5 py-2.5 bg-white text-stone-800 border border-stone-200 hover:bg-stone-50 rounded-lg shadow-2xs text-xs font-mono uppercase tracking-wider font-bold cursor-pointer transition-colors"
            >
              <CheckSquare className="h-4 w-4 text-stone-600" />
              <span>Biên Bản Kiểm Kê (4 Mắt)</span>
            </button>
            <button
              onClick={handleDeferredAction}
              className="inline-flex items-center gap-2 px-4 py-2.5 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg shadow-xs text-xs font-mono uppercase tracking-wider font-bold cursor-pointer transition-colors"
            >
              <Truck className="h-4 w-4" />
              <span>+ Nghiệm Thu Hàng Nhập (PO)</span>
            </button>
          </div>
        </div>

        {/* 4 KPI Blocks */}
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
          <KpiCard
            title="Tổng Giá Trị Kho Tồn"
            value={formatVND(totalInventoryValue)}
            subtext="Định giá theo phương pháp FIFO"
          />
          <KpiCard
            title="Cảnh Báo Chạm Ngưỡng An Toàn"
            value={<span className="text-rose-700">{lowStockCount} Mặt hàng</span>}
            badge={{ text: 'PO khẩn', variant: 'danger' }}
            subtext={<span className="text-rose-800 font-bold">Cần bổ sung đơn PO khẩn</span>}
          />
          <KpiCard
            title="Vòng Quay Tồn Kho (ITR)"
            value="4.2 Lượt / Tháng"
            badge={{ text: 'Tốt', variant: 'success' }}
            subtext={<span className="text-emerald-700 font-bold">Tốc độ luân chuyển tốt</span>}
          />
          <KpiCard
            title="Sai Số Kiểm Kê Định Kỳ"
            value={<span className="text-emerald-700">0.08%</span>}
            badge={{ text: 'Chuẩn', variant: 'neutral' }}
            subtext="Dưới ngưỡng trần cho phép (0.5%)"
          />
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
                  {filteredItems.length === 0 ? (
                    <tr>
                      <td colSpan={8} className="py-10 text-center text-stone-500 font-sans text-sm">
                        Không tìm thấy nguyên vật liệu nào phù hợp.
                      </td>
                    </tr>
                  ) : (
                    filteredItems.map((item) => (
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
                          onClick={handleDeferredAction}
                          title={`Tạo đơn nhập hàng cho ${item.name}`}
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
          )}
        </div>
      </div>
    </div>
  );
}
