'use client';

import * as React from 'react';
import {
  Tag,
  Plus,
  Pencil,
  Trash2,
  Power,
  X,
  Clock,
  RefreshCw,
} from 'lucide-react';
import { formatVND } from '@/lib/utils';
import { AdminToast, useAdminToast, KpiCard } from '@/components/admin';
import {
  adminFinancePromoService,
  PromotionDto,
} from '@/services/adminFinancePromoService';

const DAYS = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN'];
const CATEGORY_OPTIONS = ['MAIN', 'APPETIZER', 'DRINK', 'DESSERT'];

function parseJsonStringArray(raw?: string | null): string[] {
  if (!raw) return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.filter((x): x is string => typeof x === 'string') : [];
  } catch {
    return [];
  }
}

function toDatetimeLocal(iso?: string | null): string {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

export default function AdminPromotionsPage() {
  const [promos, setPromos] = React.useState<PromotionDto[]>([]);
  const [loading, setLoading] = React.useState(true);
  const [modalOpen, setModalOpen] = React.useState(false);
  const [editingId, setEditingId] = React.useState<string | null>(null);
  const [submitting, setSubmitting] = React.useState(false);

  // Form
  const [code, setCode] = React.useState('');
  const [name, setName] = React.useState('');
  const [campaignType, setCampaignType] = React.useState('HAPPY_HOUR');
  const [discountType, setDiscountType] = React.useState('PERCENT');
  const [discountValue, setDiscountValue] = React.useState('15');
  const [minOrderVnd, setMinOrderVnd] = React.useState('0');
  const [maxDiscountVnd, setMaxDiscountVnd] = React.useState('200000');
  const [budgetCapVnd, setBudgetCapVnd] = React.useState('20000000');
  const [startTime, setStartTime] = React.useState('14:00');
  const [endTime, setEndTime] = React.useState('17:00');
  const [activeDays, setActiveDays] = React.useState<string[]>(['MON', 'TUE', 'WED', 'THU']);
  const [targetCategories, setTargetCategories] = React.useState<string[]>([]);
  const [validFrom, setValidFrom] = React.useState('');
  const [validTo, setValidTo] = React.useState('');
  const { toastMsg, showToast } = useAdminToast(3500);

  const loadPromos = React.useCallback(async () => {
    setLoading(true);
    try {
      setPromos(await adminFinancePromoService.listPromotions());
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể tải danh sách khuyến mãi.');
    } finally {
      setLoading(false);
    }
  }, [showToast]);

  React.useEffect(() => {
    void loadPromos();
  }, [loadPromos]);

  const openCreateModal = () => {
    setEditingId(null);
    setCode('');
    setName('');
    setCampaignType('HAPPY_HOUR');
    setDiscountType('PERCENT');
    setDiscountValue('15');
    setMinOrderVnd('0');
    setMaxDiscountVnd('200000');
    setBudgetCapVnd('20000000');
    setStartTime('14:00');
    setEndTime('17:00');
    setActiveDays(['MON', 'TUE', 'WED', 'THU']);
    setTargetCategories([]);
    setValidFrom('');
    setValidTo('');
    setModalOpen(true);
  };

  const openEditModal = (p: PromotionDto) => {
    setEditingId(p.id);
    setCode(p.code);
    setName(p.name);
    setCampaignType(p.campaignType);
    setDiscountType(p.discountType);
    setDiscountValue(String(p.discountValue));
    setMinOrderVnd(String(p.minOrderVnd ?? 0));
    setMaxDiscountVnd(p.maxDiscountVnd != null ? String(p.maxDiscountVnd) : '');
    setBudgetCapVnd(p.budgetCapVnd != null ? String(p.budgetCapVnd) : '');
    setStartTime(p.startTime ? p.startTime.slice(0, 5) : '14:00');
    setEndTime(p.endTime ? p.endTime.slice(0, 5) : '17:00');
    const parsedDays = parseJsonStringArray(p.activeDaysJson);
    setActiveDays(parsedDays.length > 0 ? parsedDays : [...DAYS]);
    setTargetCategories(parseJsonStringArray(p.targetCategoriesJson));
    setValidFrom(toDatetimeLocal(p.validFrom));
    setValidTo(toDatetimeLocal(p.validTo));
    setModalOpen(true);
  };

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    const validFromIso = validFrom ? new Date(validFrom).toISOString() : null;
    const validToIso = validTo ? new Date(validTo).toISOString() : null;
    if (validFromIso && validToIso && new Date(validFromIso) > new Date(validToIso)) {
      showToast('Thời gian bắt đầu hiệu lực phải trước thời gian kết thúc.');
      return;
    }

    setSubmitting(true);
    const payload = {
      code: code.trim().toUpperCase(),
      name: name.trim(),
      campaignType,
      discountType,
      discountValue: Number.parseInt(discountValue, 10) || 1,
      minOrderVnd: Number.parseInt(minOrderVnd, 10) || 0,
      maxDiscountVnd: maxDiscountVnd ? Number.parseInt(maxDiscountVnd, 10) : null,
      budgetCapVnd: budgetCapVnd ? Number.parseInt(budgetCapVnd, 10) : null,
      startTime: campaignType === 'HAPPY_HOUR' && startTime ? `${startTime}:00` : null,
      endTime: campaignType === 'HAPPY_HOUR' && endTime ? `${endTime}:00` : null,
      activeDays,
      targetCategories,
      validFrom: validFromIso,
      validTo: validToIso,
    };

    try {
      if (editingId) {
        await adminFinancePromoService.updatePromotion(editingId, payload);
        showToast('Đã cập nhật chiến dịch khuyến mãi!');
      } else {
        await adminFinancePromoService.createPromotion(payload);
        showToast('Đã tạo & kích hoạt chiến dịch khuyến mãi!');
      }
      setModalOpen(false);
      setEditingId(null);
      void loadPromos();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể lưu khuyến mãi.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleToggle = async (id: string) => {
    try {
      await adminFinancePromoService.togglePromotion(id);
      showToast('Đã cập nhật trạng thái chiến dịch.');
      void loadPromos();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể đổi trạng thái.');
    }
  };

  const handleDelete = async (id: string) => {
    try {
      await adminFinancePromoService.deletePromotion(id);
      showToast('Đã xóa chương trình khuyến mãi.');
      void loadPromos();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể xóa.');
    }
  };

  const toggleDay = (d: string) => {
    setActiveDays((prev) => (prev.includes(d) ? prev.filter((x) => x !== d) : [...prev, d]));
  };

  const toggleCategory = (c: string) => {
    setTargetCategories((prev) => (prev.includes(c) ? prev.filter((x) => x !== c) : [...prev, c]));
  };

  const activeCount = promos.filter((p) => p.isActive).length;
  const totalBudgetCap = promos.reduce((sum, p) => sum + (p.budgetCapVnd ?? 0), 0);

  return (
    <div className="p-4 sm:p-6 lg:p-8 max-w-7xl mx-auto space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Khuyến Mãi Happy Hour &amp; Chiết Khấu Giỏ Hàng</h1>
          <p className="text-sm text-ops-muted mt-0.5">
            Thiết lập chiến dịch tự động theo khung giờ vàng, danh mục món, thời gian hiệu lực &amp; trần ngân sách (UC_OWN_08)
          </p>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => void loadPromos()}
            className="p-2 bg-white border border-ops-border rounded-lg hover:bg-ops-bg cursor-pointer"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
          <button
            type="button"
            onClick={openCreateModal}
            className="inline-flex items-center gap-1.5 px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
          >
            <Plus className="h-3.5 w-3.5" />
            Tạo Chiến Dịch Mới
          </button>
        </div>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        <KpiCard title="Tổng Chiến Dịch" value={String(promos.length)} />
        <KpiCard
          title="Đang Kích Hoạt"
          value={String(activeCount)}
          badge={{ text: 'LIVE', variant: activeCount > 0 ? 'success' : 'warning' }}
        />
        <KpiCard title="Tổng Trần Ngân Sách Khuyến Mãi" value={formatVND(totalBudgetCap)} />
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
        {promos.length === 0 ? (
          <div className="col-span-full bg-white border border-ops-border rounded-xl p-10 text-center text-xs text-ops-muted">
            Chưa có chiến dịch khuyến mãi nào. Nhấn &quot;Tạo Chiến Dịch Mới&quot; để cấu hình Happy Hour hoặc chiết khấu hóa đơn.
          </div>
        ) : (
          promos.map((p) => {
            const cats = parseJsonStringArray(p.targetCategoriesJson);
            return (
              <div key={p.id} className="bg-white border border-ops-border rounded-xl p-5 space-y-3 flex flex-col justify-between">
                <div className="space-y-2">
                  <div className="flex items-center justify-between gap-2">
                    <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-ops-bg border border-ops-border font-mono text-[11px] font-bold">
                      <Tag className="h-3 w-3 text-ops-brand" />
                      {p.code}
                    </span>
                    <span
                      className={`px-2 py-0.5 rounded-full text-[10px] font-bold border ${
                        p.isActive
                          ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                          : 'bg-stone-100 text-stone-600 border-stone-200'
                      }`}
                    >
                      {p.isActive ? 'ĐANG CHẠY' : 'TẠM DỪNG'}
                    </span>
                  </div>
                  <h3 className="font-bold text-ops-ink text-sm">{p.name}</h3>
                  <div className="text-lg font-mono font-bold text-ops-brand">
                    {p.discountType === 'PERCENT' ? `Giảm ${p.discountValue}%` : `Giảm ${formatVND(p.discountValue)}`}
                  </div>
                  <div className="text-xs text-ops-muted space-y-1">
                    <div>Loại: <strong>{p.campaignType}</strong> · Đơn tối thiểu: <strong>{formatVND(p.minOrderVnd)}</strong></div>
                    {p.startTime && p.endTime && (
                      <div className="flex items-center gap-1">
                        <Clock className="h-3 w-3" />
                        Khung giờ: <strong>{p.startTime.slice(0, 5)} – {p.endTime.slice(0, 5)}</strong>
                      </div>
                    )}
                    {cats.length > 0 && (
                      <div>Danh mục áp dụng: <strong>{cats.join(', ')}</strong></div>
                    )}
                    {p.budgetCapVnd != null && (
                      <div>
                        Ngân sách: {formatVND(p.budgetUsedVnd)} / {formatVND(p.budgetCapVnd)}
                      </div>
                    )}
                  </div>
                </div>

                <div className="flex items-center justify-end gap-2 pt-3 border-t border-ops-border">
                  <button
                    type="button"
                    onClick={() => openEditModal(p)}
                    className="inline-flex items-center gap-1 px-2.5 py-1.5 bg-white border border-ops-border hover:bg-ops-bg rounded text-[11px] font-semibold cursor-pointer"
                  >
                    <Pencil className="h-3 w-3" />
                    Sửa
                  </button>
                  <button
                    type="button"
                    onClick={() => void handleToggle(p.id)}
                    className="inline-flex items-center gap-1 px-2.5 py-1.5 bg-white border border-ops-border hover:bg-ops-bg rounded text-[11px] font-semibold cursor-pointer"
                  >
                    <Power className="h-3 w-3" />
                    {p.isActive ? 'Tạm dừng' : 'Kích hoạt'}
                  </button>
                  <button
                    type="button"
                    onClick={() => void handleDelete(p.id)}
                    className="p-1.5 text-rose-600 hover:bg-rose-50 rounded cursor-pointer"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>
            );
          })
        )}
      </div>

      {/* Modal Create / Edit Promotion */}
      {modalOpen && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-lg p-6 space-y-4 max-h-[90vh] overflow-y-auto">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">
                {editingId ? 'Chỉnh Sửa Chương Trình Khuyến Mãi' : 'Tạo Chương Trình Khuyến Mãi / Happy Hour'}
              </h3>
              <button type="button" onClick={() => setModalOpen(false)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleSave} className="space-y-3">
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-semibold mb-1">Mã chiến dịch</label>
                  <input
                    type="text"
                    value={code}
                    onChange={(e) => setCode(e.target.value)}
                    disabled={Boolean(editingId)}
                    placeholder="HAPPY15"
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs uppercase disabled:opacity-60"
                    required
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Loại chiến dịch</label>
                  <select
                    value={campaignType}
                    onChange={(e) => setCampaignType(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  >
                    <option value="HAPPY_HOUR">Khung giờ vàng (Happy Hour)</option>
                    <option value="CART_DISCOUNT">Chiết khấu theo hóa đơn</option>
                    <option value="COMBO_DEAL">Ưu đãi Combo gia đình</option>
                  </select>
                </div>
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">Tên chương trình</label>
                <input
                  type="text"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="VD: Happy Hour Chiều T2–T5 giảm 15%"
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  required
                />
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-semibold mb-1">Kiểu giảm</label>
                  <select
                    value={discountType}
                    onChange={(e) => setDiscountType(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  >
                    <option value="PERCENT">Phần trăm (%)</option>
                    <option value="FIXED_VND">Số tiền cố định (VND)</option>
                  </select>
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">
                    Giá trị giảm ({discountType === 'PERCENT' ? '%' : 'VND'})
                  </label>
                  <input
                    type="number"
                    min={1}
                    max={discountType === 'PERCENT' ? 100 : undefined}
                    value={discountValue}
                    onChange={(e) => setDiscountValue(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                    required
                  />
                </div>
              </div>
              <div className="grid grid-cols-3 gap-3">
                <div>
                  <label className="block text-xs font-semibold mb-1">Đơn tối thiểu</label>
                  <input
                    type="number"
                    min={0}
                    value={minOrderVnd}
                    onChange={(e) => setMinOrderVnd(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Giảm tối đa</label>
                  <input
                    type="number"
                    min={0}
                    value={maxDiscountVnd}
                    onChange={(e) => setMaxDiscountVnd(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Trần ngân sách</label>
                  <input
                    type="number"
                    min={0}
                    value={budgetCapVnd}
                    onChange={(e) => setBudgetCapVnd(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                  />
                </div>
              </div>

              {campaignType === 'HAPPY_HOUR' && (
                <div className="grid grid-cols-2 gap-3">
                  <div>
                    <label className="block text-xs font-semibold mb-1">Giờ bắt đầu</label>
                    <input
                      type="time"
                      value={startTime}
                      onChange={(e) => setStartTime(e.target.value)}
                      className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                    />
                  </div>
                  <div>
                    <label className="block text-xs font-semibold mb-1">Giờ kết thúc (hỗ trợ qua đêm)</label>
                    <input
                      type="time"
                      value={endTime}
                      onChange={(e) => setEndTime(e.target.value)}
                      className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                    />
                  </div>
                </div>
              )}

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-semibold mb-1">Hiệu lực từ (tùy chọn)</label>
                  <input
                    type="datetime-local"
                    value={validFrom}
                    onChange={(e) => setValidFrom(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Hiệu lực đến (tùy chọn)</label>
                  <input
                    type="datetime-local"
                    value={validTo}
                    onChange={(e) => setValidTo(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                  />
                </div>
              </div>

              <div>
                <label className="block text-xs font-semibold mb-1">Ngày áp dụng trong tuần</label>
                <div className="flex flex-wrap gap-1.5">
                  {DAYS.map((d) => (
                    <button
                      key={d}
                      type="button"
                      onClick={() => toggleDay(d)}
                      className={`px-2.5 py-1 rounded text-[11px] font-mono font-bold border cursor-pointer ${
                        activeDays.includes(d)
                          ? 'bg-ops-brand text-white border-ops-brand'
                          : 'bg-ops-bg text-ops-muted border-ops-border'
                      }`}
                    >
                      {d}
                    </button>
                  ))}
                </div>
              </div>

              <div>
                <label className="block text-xs font-semibold mb-1">
                  Danh mục món áp dụng (bỏ trống = áp dụng toàn bộ thực đơn)
                </label>
                <div className="flex flex-wrap gap-1.5">
                  {CATEGORY_OPTIONS.map((c) => (
                    <button
                      key={c}
                      type="button"
                      onClick={() => toggleCategory(c)}
                      className={`px-2.5 py-1 rounded text-[11px] font-mono font-bold border cursor-pointer ${
                        targetCategories.includes(c)
                          ? 'bg-ops-ink text-white border-ops-ink'
                          : 'bg-ops-bg text-ops-muted border-ops-border'
                      }`}
                    >
                      {c}
                    </button>
                  ))}
                </div>
              </div>

              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setModalOpen(false)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={submitting}
                  className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  {editingId ? 'Lưu Thay Đổi' : 'Kích Hoạt Chiến Dịch'}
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
