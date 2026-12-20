'use client';

import * as React from 'react';
import {
  ClipboardCheck,
  Undo2,
  AlertTriangle,
  Plus,
  X,
} from 'lucide-react';
import { formatVND, generateIdempotencyKey } from '@/lib/utils';
import { AdminToast, useAdminToast, KpiCard, AdminPagination, useClientPagination } from '@/components/admin';
import {
  adminHrInventoryService,
  PoReturnNoteDto,
  RawAuditDto,
  IngredientCountHistorySession,
  PortionAdjustmentHistoryItem,
} from '@/services/adminHrInventoryService';
import {
  apiInventoryService,
  InventoryItemStock,
  PurchaseOrder,
} from '@/services/inventory';

function formatTimeVn(iso?: string | null): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '—';
  return new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(d);
}

export default function AdminInventoryAuditsPage() {
  const [tab, setTab] = React.useState<'audit' | 'returns' | 'countHistory'>('audit');
  const [items, setItems] = React.useState<InventoryItemStock[]>([]);
  const [pos, setPos] = React.useState<PurchaseOrder[]>([]);
  const [audits, setAudits] = React.useState<RawAuditDto[]>([]);
  const [returns, setReturns] = React.useState<PoReturnNoteDto[]>([]);
  const [countHistory, setCountHistory] = React.useState<IngredientCountHistorySession[]>([]);
  const [portionHistory, setPortionHistory] = React.useState<PortionAdjustmentHistoryItem[]>([]);
  const [submitting, setSubmitting] = React.useState(false);
  const { toastMsg, showToast } = useAdminToast(3500);

  // Audit Modal
  const [auditModalOpen, setAuditModalOpen] = React.useState(false);
  const [auditItemId, setAuditItemId] = React.useState('');
  const [actualQtyInput, setActualQtyInput] = React.useState('');
  const [discrepancyReport, setDiscrepancyReport] = React.useState('');
  const [auditKey, setAuditKey] = React.useState('');

  // PO Return Modal
  const [returnModalOpen, setReturnModalOpen] = React.useState(false);
  const [returnPoId, setReturnPoId] = React.useState('');
  const [returnItemId, setReturnItemId] = React.useState('');
  const [returnQtyInput, setReturnQtyInput] = React.useState('');
  const [returnUnitCostInput, setReturnUnitCostInput] = React.useState('');
  const [returnReason, setReturnReason] = React.useState('');
  const [returnEvidenceUrl, setReturnEvidenceUrl] = React.useState('');
  const [returnKey, setReturnKey] = React.useState('');

  const loadAll = React.useCallback(async () => {
    try {
      const [invRes, poRes, auditRes, rtnRes, historyRes, portionRes] = await Promise.all([
        apiInventoryService.getItems(),
        apiInventoryService.listPurchaseOrders(),
        adminHrInventoryService.getRawAudits(),
        adminHrInventoryService.getPoReturnNotes(),
        adminHrInventoryService.getIngredientCountHistory().catch(() => []),
        adminHrInventoryService.getPortionAdjustmentHistory().catch(() => []),
      ]);
      setItems(invRes);
      setPos(poRes);
      setAudits(auditRes);
      setReturns(rtnRes);
      setCountHistory(historyRes);
      setPortionHistory(portionRes);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể tải dữ liệu kiểm kê kho.');
    }  }, [showToast]);

  React.useEffect(() => {
    void loadAll();
  }, [loadAll]);

  React.useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    if (params.get('tab') === 'countHistory') {
      setTab('countHistory');
    }
  }, []);

  const selectedAuditItem = React.useMemo(
    () => items.find((i) => i.id === auditItemId) ?? null,
    [items, auditItemId]
  );

  const previewVariancePct = React.useMemo(() => {
    if (!selectedAuditItem) return 0;
    const actual = Number.parseFloat(actualQtyInput);
    if (Number.isNaN(actual)) return 0;
    const theoretical = selectedAuditItem.currentStock;
    if (theoretical <= 0) return actual === 0 ? 0 : 100;
    return Math.round((Math.abs(actual - theoretical) / theoretical) * 10000) / 100;
  }, [selectedAuditItem, actualQtyInput]);

  const handleSubmitAudit = async (e: React.FormEvent) => {
    e.preventDefault();
    const actual = Number.parseFloat(actualQtyInput);
    if (!auditItemId || Number.isNaN(actual) || actual < 0) {
      showToast('Vui lòng chọn nguyên liệu và nhập khối lượng thực tế hợp lệ.');
      return;
    }
    if (previewVariancePct > 2 && !discrepancyReport.trim()) {
      showToast('Chênh lệch vượt ngưỡng 2% — bắt buộc nhập biên bản điều tra nguyên nhân!');
      return;
    }
    setSubmitting(true);
    try {
      const created = await adminHrInventoryService.createRawAudit(
        {
          inventoryItemId: auditItemId,
          actualQuantity: actual,
          discrepancyReport: discrepancyReport.trim() || undefined,
        },
        auditKey || generateIdempotencyKey()
      );
      setAuditModalOpen(false);
      setDiscrepancyReport('');
      showToast(
        created.status === 'FLAGGED'
          ? 'Phiên kiểm kê lệch >2% đã gắn cờ FLAGGED — chờ quản lý khác phê duyệt trước khi điều chỉnh kho!'
          : 'Đã ghi nhận kiểm kê kho & điều chỉnh số dư sổ cái!'
      );
      void loadAll();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể lưu phiên kiểm kê.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleApproveAudit = async (auditId: string) => {
    setSubmitting(true);
    try {
      await adminHrInventoryService.approveRawAudit(auditId);
      showToast('Đã phê duyệt biên bản kiểm kê & cập nhật tồn kho thực tế!');
      void loadAll();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể phê duyệt phiên kiểm kê.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleSubmitReturn = async (e: React.FormEvent) => {
    e.preventDefault();
    const qty = Number.parseFloat(returnQtyInput);
    const unitCost = Number.parseInt(returnUnitCostInput.replace(/\D/g, ''), 10);
    if (!returnPoId || !returnItemId || Number.isNaN(qty) || qty <= 0 || Number.isNaN(unitCost)) {
      showToast('Vui lòng nhập đầy đủ thông tin biên bản trả hàng.');
      return;
    }
    setSubmitting(true);
    try {
      await adminHrInventoryService.createPoReturnNote(
        {
          purchaseOrderId: returnPoId,
          inventoryItemId: returnItemId,
          returnedQuantity: qty,
          unitCostVnd: unitCost,
          reason: returnReason.trim(),
          evidenceImageUrl: returnEvidenceUrl.trim() || undefined,
        },
        returnKey || generateIdempotencyKey()
      );
      setReturnModalOpen(false);
      setReturnReason('');
      setReturnEvidenceUrl('');
      showToast('Đã lập biên bản trả hàng & cấn trừ công nợ NCC!');
      void loadAll();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể lập biên bản trả hàng.');
    } finally {
      setSubmitting(false);
    }
  };

  const totalDebtOffset = returns.reduce((sum, r) => sum + r.debtOffsetVnd, 0);
  const flaggedCount = audits.filter((a) => a.status === 'FLAGGED').length;
  const auditsPagination = useClientPagination(audits, 10);
  const returnsPagination = useClientPagination(returns, 10);

  return (
    <div className="p-4 sm:p-6 lg:p-8 max-w-7xl mx-auto space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Kiểm Kê Kho &amp; Trả Hàng Nhà Cung Cấp</h1>

        <div className="flex items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={() => {
              setAuditKey(generateIdempotencyKey());
              if (items[0]) {
                setAuditItemId(items[0].id);
                setActualQtyInput(String(items[0].currentStock));
              }
              setAuditModalOpen(true);
            }}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Plus className="h-3.5 w-3.5" />
            Kiểm Kê Kho
          </button>
          <button
            type="button"
            onClick={() => {
              setReturnKey(generateIdempotencyKey());
              if (pos[0]) setReturnPoId(pos[0].id);
              if (items[0]) {
                setReturnItemId(items[0].id);
                setReturnUnitCostInput(String(items[0].costPerUnit));
              }
              setReturnModalOpen(true);
            }}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-amber-600 hover:bg-amber-700 text-white rounded-lg text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Undo2 className="h-3.5 w-3.5" />
            Trả Hàng NCC
          </button>
        </div>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        <KpiCard title="Phiên Kiểm Kê Đã Ghi Nhận" value={String(audits.length)} />
        <KpiCard
          title="Hao Hụt Vượt Ngưỡng 2%"
          value={String(flaggedCount)}
          badge={{ text: 'Cần điều tra', variant: flaggedCount > 0 ? 'danger' : 'success' }}
        />
        <KpiCard
          title="Tổng Công Nợ NCC Đã Cấn Trừ"
          value={formatVND(totalDebtOffset)}
          badge={{ text: `${returns.length} biên bản`, variant: 'warning' }}
        />
      </div>

      {/* Tabs */}
      <div className="flex gap-2 border-b border-ops-border">
        <button
          type="button"
          onClick={() => setTab('audit')}
          className={`px-4 py-2.5 text-xs font-bold border-b-2 cursor-pointer ${
            tab === 'audit' ? 'border-ops-brand text-ops-brand' : 'border-transparent text-ops-muted'
          }`}
        >
          <ClipboardCheck className="h-3.5 w-3.5 inline mr-1.5" />
          Lịch Sử Kiểm Kê Kho ({audits.length})
        </button>
        <button
          type="button"
          onClick={() => setTab('returns')}
          className={`px-4 py-2.5 text-xs font-bold border-b-2 cursor-pointer ${
            tab === 'returns' ? 'border-ops-brand text-ops-brand' : 'border-transparent text-ops-muted'
          }`}
        >
          <Undo2 className="h-3.5 w-3.5 inline mr-1.5" />
          Biên Bản Trả Hàng & Công Nợ NCC ({returns.length})
        </button>
        <button
          type="button"
          onClick={() => setTab('countHistory')}
          className={`px-4 py-2.5 text-xs font-bold border-b-2 cursor-pointer ${
            tab === 'countHistory' ? 'border-ops-brand text-ops-brand' : 'border-transparent text-ops-muted'
          }`}
        >
          <ClipboardCheck className="h-3.5 w-3.5 inline mr-1.5" />
          Lịch Sử Kiểm Đếm Bếp ({countHistory.length})
        </button>
      </div>

      {tab === 'countHistory' ? (
        <div className="space-y-4">
          <div className="bg-white border border-ops-border rounded-xl p-5 overflow-x-auto">
            <div className="font-bold text-sm text-ops-ink mb-3">Lịch sử bếp chỉnh số phần món ({portionHistory.length})</div>
            {portionHistory.length === 0 ? (
              <div className="py-6 text-center text-xs text-ops-muted">Chưa có lần chỉnh số phần món nào.</div>
            ) : (
              <table className="w-full text-left border-collapse text-xs min-w-[640px]">
                <thead><tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
                  <th className="py-2.5 px-3">Thời gian</th>
                  <th className="py-2.5 px-3">Món</th>
                  <th className="py-2.5 px-3 text-right">Số phần cũ</th>
                  <th className="py-2.5 px-3 text-right">Số phần mới</th>
                  <th className="py-2.5 px-3">Lý do</th>
                </tr></thead>
                <tbody className="divide-y divide-ops-border">
                  {portionHistory.map((h, i) => (
                    <tr key={`${h.adjustedAt}-${i}`} className="hover:bg-ops-bg/50">
                      <td className="py-2.5 px-3">{formatTimeVn(h.adjustedAt)}</td>
                      <td className="py-2.5 px-3 font-semibold text-ops-ink">{h.dishName}</td>
                      <td className="py-2.5 px-3 text-right font-mono">{h.oldPortions} phần</td>
                      <td className="py-2.5 px-3 text-right font-mono font-bold">{h.newPortions} phần</td>
                      <td className="py-2.5 px-3 text-ops-muted">{h.reason || '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
          {countHistory.length === 0 ? (
            <div className="bg-white border border-ops-border rounded-xl p-10 text-center text-xs text-ops-muted">Chưa có lần kiểm đếm cuối ca nào được ghi lại.</div>
          ) : countHistory.map((session, idx) => (
            <div key={`${session.countedAt}-${idx}`} className="bg-white border border-ops-border rounded-xl p-5 overflow-x-auto">
              <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
                <div className="font-bold text-sm text-ops-ink">Chốt lúc {formatTimeVn(session.countedAt)}</div>
                <div className="text-[11px] text-ops-muted">{session.totalItems} nguyên liệu · {session.discrepancies} dòng lệch</div>
              </div>
              <table className="w-full text-left border-collapse text-xs min-w-[720px]">
                <thead><tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
                  <th className="py-2.5 px-3">Nguyên liệu</th>
                  <th className="py-2.5 px-3 text-right">Số hệ thống</th>
                  <th className="py-2.5 px-3 text-right">Số thực tế</th>
                  <th className="py-2.5 px-3 text-right">Lệch</th>
                  <th className="py-2.5 px-3">Lý do</th>
                </tr></thead>
                <tbody className="divide-y divide-ops-border">
                  {session.items.map((it) => (
                    <tr key={it.name} className="hover:bg-ops-bg/50">
                      <td className="py-2.5 px-3 font-semibold text-ops-ink">{it.name}</td>
                      <td className="py-2.5 px-3 text-right font-mono">{it.theoreticalStock} {it.unit}</td>
                      <td className="py-2.5 px-3 text-right font-mono font-bold">{it.actualStock} {it.unit}</td>
                      <td className={`py-2.5 px-3 text-right font-mono font-bold ${it.variance !== 0 ? 'text-rose-700' : 'text-emerald-700'}`}>{it.variance > 0 ? '+' : ''}{it.variance} {it.unit}</td>
                      <td className="py-2.5 px-3 text-ops-muted">{it.reason || '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ))}
        </div>
      ) : tab === 'audit' ? (
        <div className="bg-white border border-ops-border rounded-xl p-5 overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs min-w-[820px]">
            <thead>
              <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
                <th className="py-2.5 px-3">Mã / Thời gian</th>
                <th className="py-2.5 px-3">Nguyên liệu</th>
                <th className="py-2.5 px-3 text-right">Lý thuyết</th>
                <th className="py-2.5 px-3 text-right">Thực tế</th>
                <th className="py-2.5 px-3 text-right">Chênh lệch</th>
                <th className="py-2.5 px-3 text-right">Giá trị lệch</th>
                <th className="py-2.5 px-3">Biên bản / Trạng thái</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-ops-border">
              {auditsPagination.pageItems.length === 0 ? (
                <tr>
                  <td colSpan={7} className="py-10 text-center text-ops-muted">
                    Chưa có phiên kiểm kê kho nguyên liệu nào.
                  </td>
                </tr>
              ) : (
                auditsPagination.pageItems.map((a) => (
                  <tr key={a.id} className="hover:bg-ops-bg/50">
                    <td className="py-3 px-3">
                      <div className="font-mono font-bold text-ops-ink">{a.auditCode}</div>
                      <div className="text-[11px] text-ops-muted">{formatTimeVn(a.createdAt)} · {a.auditedByName}</div>
                    </td>
                    <td className="py-3 px-3 font-semibold text-ops-ink">{a.itemName}</td>
                    <td className="py-3 px-3 text-right font-mono">{a.theoreticalQuantity} {a.unit}</td>
                    <td className="py-3 px-3 text-right font-mono font-bold">{a.actualQuantity} {a.unit}</td>
                    <td className={`py-3 px-3 text-right font-mono font-bold ${a.variancePercent > 2 ? 'text-rose-700' : 'text-emerald-700'}`}>
                      {a.varianceQuantity} ({a.variancePercent}%)
                    </td>
                    <td className="py-3 px-3 text-right font-mono">{formatVND(a.costImpactVnd)}</td>
                    <td className="py-3 px-3">
                      <div className="flex flex-wrap items-center gap-2">
                        <span
                          className={`px-2 py-0.5 rounded-full text-[10px] font-bold border ${
                            a.status === 'FLAGGED'
                              ? 'bg-rose-50 text-rose-800 border-rose-200'
                              : 'bg-emerald-50 text-emerald-800 border-emerald-200'
                          }`}
                        >
                          {a.status === 'FLAGGED' ? 'CHỜ DUYỆT (>2%)' : 'ĐÃ HOÀN TẤT'}
                        </span>
                        {a.status === 'FLAGGED' && (
                          <button
                            type="button"
                            disabled={submitting}
                            onClick={() => void handleApproveAudit(a.id)}
                            className="px-2 py-0.5 bg-ops-brand hover:bg-ops-brand-dark text-white rounded text-[10px] font-bold cursor-pointer"
                          >
                            Duyệt &amp; Điều Chỉnh Kho
                          </button>
                        )}
                      </div>
                      {a.discrepancyReport && (
                        <div className="text-[11px] text-ops-muted mt-1">{a.discrepancyReport}</div>
                      )}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
          <AdminPagination
            page={auditsPagination.page}
            totalPages={auditsPagination.totalPages}
            totalItems={auditsPagination.totalItems}
            pageSize={auditsPagination.pageSize}
            onPageChange={auditsPagination.setPage}
            onPageSizeChange={auditsPagination.setPageSize}
            itemLabel="phiên kiểm kê"
          />
        </div>
      ) : (
        <div className="bg-white border border-ops-border rounded-xl p-5 overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs min-w-[820px]">
            <thead>
              <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
                <th className="py-2.5 px-3">Mã trả hàng</th>
                <th className="py-2.5 px-3">Đơn PO / NCC</th>
                <th className="py-2.5 px-3">Nguyên liệu</th>
                <th className="py-2.5 px-3 text-right">SL trả</th>
                <th className="py-2.5 px-3 text-right">Cấn trừ công nợ</th>
                <th className="py-2.5 px-3">Lý do</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-ops-border">
              {returnsPagination.pageItems.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-10 text-center text-ops-muted">
                    Chưa có biên bản trả hàng nhà cung cấp nào.
                  </td>
                </tr>
              ) : (
                returnsPagination.pageItems.map((r) => (
                  <tr key={r.id} className="hover:bg-ops-bg/50">
                    <td className="py-3 px-3">
                      <div className="font-mono font-bold text-ops-ink">{r.returnCode}</div>
                      <div className="text-[11px] text-ops-muted">{formatTimeVn(r.createdAt)}</div>
                    </td>
                    <td className="py-3 px-3">
                      <div className="font-mono font-semibold text-ops-ink">{r.poCode}</div>
                      <div className="text-[11px] text-ops-muted">{r.supplierName}</div>
                    </td>
                    <td className="py-3 px-3 font-semibold text-ops-ink">{r.itemName}</td>
                    <td className="py-3 px-3 text-right font-mono">{r.returnedQuantity} {r.unit}</td>
                    <td className="py-3 px-3 text-right font-mono font-bold text-emerald-700">
                      -{formatVND(r.debtOffsetVnd)}
                    </td>
                    <td className="py-3 px-3 text-ops-muted">{r.reason}</td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
          <AdminPagination
            page={returnsPagination.page}
            totalPages={returnsPagination.totalPages}
            totalItems={returnsPagination.totalItems}
            pageSize={returnsPagination.pageSize}
            onPageChange={returnsPagination.setPage}
            onPageSizeChange={returnsPagination.setPageSize}
            itemLabel="biên bản trả hàng"
          />
        </div>
      )}

      {/* Modal Kiểm Kê Kho */}
      {auditModalOpen && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">Kiểm Kê Nguyên Liệu Định Kỳ (UC_MGR_08)</h3>
              <button type="button" onClick={() => setAuditModalOpen(false)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleSubmitAudit} className="space-y-3">
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Nguyên liệu</label>
                <select
                  value={auditItemId}
                  onChange={(e) => {
                    setAuditItemId(e.target.value);
                    const found = items.find((i) => i.id === e.target.value);
                    if (found) setActualQtyInput(String(found.currentStock));
                  }}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                >
                  {items.map((i) => (
                    <option key={i.id} value={i.id}>
                      {i.name} (Tồn sổ sách: {i.currentStock} {i.unit})
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">
                  Khối lượng cân thực tế ({selectedAuditItem?.unit ?? ''})
                </label>
                <input
                  type="number"
                  step="0.001"
                  min={0}
                  value={actualQtyInput}
                  onChange={(e) => setActualQtyInput(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-sm font-bold"
                  required
                />
              </div>
              {previewVariancePct > 2 && (
                <div className="p-3 bg-rose-50 border border-rose-200 rounded-lg text-xs text-rose-800 flex items-center gap-2">
                  <AlertTriangle className="h-4 w-4 shrink-0" />
                  Chênh lệch tạm tính <strong>{previewVariancePct}%</strong> (&gt;2%) — bắt buộc lập biên bản giải trình!
                </div>
              )}
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">
                  Biên bản điều tra nguyên nhân {previewVariancePct > 2 ? '(Bắt buộc)' : '(Tùy chọn)'}
                </label>
                <textarea
                  rows={3}
                  value={discrepancyReport}
                  onChange={(e) => setDiscrepancyReport(e.target.value)}
                  placeholder="Ghi rõ nguyên nhân thất thoát, hỏng hóc, định lượng làm sai..."
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  required={previewVariancePct > 2}
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setAuditModalOpen(false)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting}
                  className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  {submitting ? 'Đang lưu...' : 'Xác Nhận Kiểm Kê'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Modal Trả Hàng PO */}
      {returnModalOpen && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">Biên Bản Trả Hàng & Cấn Trừ Công Nợ NCC</h3>
              <button type="button" onClick={() => setReturnModalOpen(false)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleSubmitReturn} className="space-y-3">
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Đơn mua hàng (PO)</label>
                <select
                  value={returnPoId}
                  onChange={(e) => setReturnPoId(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  required
                >
                  {pos.map((po) => (
                    <option key={po.id} value={po.id}>
                      {po.poCode} — {po.supplierName} ({po.status})
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Nguyên liệu trả lại</label>
                <select
                  value={returnItemId}
                  onChange={(e) => {
                    setReturnItemId(e.target.value);
                    const found = items.find((i) => i.id === e.target.value);
                    if (found) setReturnUnitCostInput(String(found.costPerUnit));
                  }}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  required
                >
                  {items.map((i) => (
                    <option key={i.id} value={i.id}>
                      {i.name} ({i.unit})
                    </option>
                  ))}
                </select>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-semibold text-ops-ink mb-1">Số lượng trả</label>
                  <input
                    type="number"
                    step="0.001"
                    min="0.001"
                    value={returnQtyInput}
                    onChange={(e) => setReturnQtyInput(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                    required
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold text-ops-ink mb-1">Đơn giá (VND)</label>
                  <input
                    type="number"
                    min={0}
                    value={returnUnitCostInput}
                    onChange={(e) => setReturnUnitCostInput(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                    required
                  />
                </div>
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Lý do từ chối nhận hàng</label>
                <textarea
                  rows={2}
                  value={returnReason}
                  onChange={(e) => setReturnReason(e.target.value)}
                  placeholder="VD: Rau dập nát, hải sản không đạt độ tươi, thiếu 2.5kg so với phiếu giao..."
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  required
                />
              </div>
              <div>
                <label className="block text-xs font-semibold text-ops-ink mb-1">Ảnh bằng chứng (URL tùy chọn)</label>
                <input
                  type="url"
                  value={returnEvidenceUrl}
                  onChange={(e) => setReturnEvidenceUrl(e.target.value)}
                  placeholder="https://..."
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setReturnModalOpen(false)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting}
                  className="px-4 py-2 bg-amber-600 hover:bg-amber-700 text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  {submitting ? 'Đang lưu...' : 'Lập Biên Bản Trả Hàng'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      <AdminToast message={toastMsg} />
    </div>
  );
}
