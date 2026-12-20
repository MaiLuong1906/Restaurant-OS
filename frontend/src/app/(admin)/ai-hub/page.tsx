'use client';

import * as React from 'react';
import {
  Sparkles,
  ShoppingCart,
  MessageSquareWarning,
  Building2,
  Printer,
  Plus,
  Trash2,
  Send,
  AlertTriangle,
  CheckCircle2,
  X,
} from 'lucide-react';
import { formatVND, generateIdempotencyKey } from '@/lib/utils';
import { PERMISSIONS } from '@/lib/rbac';
import { useAuthStore } from '@/stores/useAuthStore';
import { AdminToast, useAdminToast, KpiCard, AdminPagination, useClientPagination } from '@/components/admin';
import {
  adminBranchAiService,
  BranchDto,
  DemandForecastDto,
  PosDeviceDto,
  SentimentDashboardDto,
} from '@/services/adminBranchAiService';

export default function AdminAiHubPage() {
  const hasPermission = useAuthStore((s) => s.hasPermission);
  const canViewAi = hasPermission(PERMISSIONS.AI_VOICE_FORECAST_SENTIMENT_EXECUTE);
  const canManageBranchDevice = hasPermission(PERMISSIONS.SYS_STORE_PROFILE_LAN_UPDATE);

  const [activeTab, setActiveTab] = React.useState<'forecast' | 'sentiment' | 'branches' | 'devices'>(
    canViewAi ? 'forecast' : 'branches'
  );
  const [factor, setFactor] = React.useState<'normal' | 'rain' | 'weekend' | 'holiday'>('weekend');
  const [forecast, setForecast] = React.useState<DemandForecastDto | null>(null);
  const [sentiment, setSentiment] = React.useState<SentimentDashboardDto | null>(null);
  const [branches, setBranches] = React.useState<BranchDto[]>([]);
  const [devices, setDevices] = React.useState<PosDeviceDto[]>([]);
  const [busy, setBusy] = React.useState(false);

  // Review response inline state
  const [replyDrafts, setReplyDrafts] = React.useState<Record<string, string>>({});

  // Branch Modal
  const [branchModal, setBranchModal] = React.useState(false);
  const [editingBranch, setEditingBranch] = React.useState<BranchDto | null>(null);
  const [branchName, setBranchName] = React.useState('');
  const [branchAddress, setBranchAddress] = React.useState('');
  const [branchPhone, setBranchPhone] = React.useState('');
  const [vietqrBank, setVietqrBank] = React.useState('MB');
  const [vietqrAcc, setVietqrAcc] = React.useState('');
  const [vietqrOwner, setVietqrOwner] = React.useState('');
  const [geoRadius, setGeoRadius] = React.useState('50');
  const [maxTables, setMaxTables] = React.useState('30');

  // Device Modal
  const [deviceModal, setDeviceModal] = React.useState(false);
  const [devBranchId, setDevBranchId] = React.useState('');
  const [devName, setDevName] = React.useState('');
  const [devType, setDevType] = React.useState('CASHIER_PRINTER');
  const [devModel, setDevModel] = React.useState('Epson TM-T88VI');
  const [devIp, setDevIp] = React.useState('192.168.1.20');
  const [devPort, setDevPort] = React.useState('9100');

  const { toastMsg, showToast } = useAdminToast(3500);

  const loadAll = React.useCallback(async () => {
    if (!canViewAi && !canManageBranchDevice) {
      return;
    }
    const tasks: Promise<unknown>[] = [];
      const labels: ('forecast' | 'sentiment' | 'branches' | 'devices')[] = [];
      if (canViewAi) {
        tasks.push(adminBranchAiService.getDemandForecast(factor));
        labels.push('forecast');
        tasks.push(adminBranchAiService.getSentimentDashboard());
        labels.push('sentiment');
      }
      if (canManageBranchDevice) {
        tasks.push(adminBranchAiService.listBranches());
        labels.push('branches');
        tasks.push(adminBranchAiService.listDevices());
        labels.push('devices');
      }
      const results = await Promise.allSettled(tasks);
      let failedCount = 0;
      results.forEach((res, idx) => {
        if (res.status === 'fulfilled') {
          const kind = labels[idx];
          if (kind === 'forecast') setForecast(res.value as DemandForecastDto);
          if (kind === 'sentiment') setSentiment(res.value as SentimentDashboardDto);
          if (kind === 'branches') setBranches(res.value as BranchDto[]);
          if (kind === 'devices') setDevices(res.value as PosDeviceDto[]);
        } else {
          failedCount += 1;
        }
      });
      if (failedCount > 0) {
        showToast(`Có ${failedCount} phân hệ không thể tải dữ liệu. Vui lòng thử lại sau.`);
      }
  }, [canManageBranchDevice, canViewAi, factor, showToast]);

  React.useEffect(() => {
    if ((activeTab === 'forecast' || activeTab === 'sentiment') && !canViewAi && canManageBranchDevice) {
      setActiveTab('branches');
    } else if ((activeTab === 'branches' || activeTab === 'devices') && !canManageBranchDevice && canViewAi) {
      setActiveTab('forecast');
    }
  }, [activeTab, canManageBranchDevice, canViewAi]);

  React.useEffect(() => {
    void loadAll();
  }, [loadAll]);

  const handleGeneratePos = async () => {
    const count = forecast?.itemsNeedingReorder ?? 0;
    const total = forecast?.totalEstimatedPoVnd ?? 0;
    const confirmed = window.confirm(
      `Xác nhận tự động tạo đơn đặt hàng nháp (DRAFT PO) cho ${count} mặt hàng đã gán NCC với tổng dự toán ${formatVND(total)}?`
    );
    if (!confirmed) return;
    setBusy(true);
    try {
      const res = await adminBranchAiService.generateAutoPos(factor, generateIdempotencyKey());
      showToast(
        `Đã tự động tạo ${res.createdPoCount} đơn mua hàng PO tổng trị giá ${formatVND(res.totalAmountVnd)}!`
      );
      void loadAll();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể sinh đơn PO tự động.');
    } finally {
      setBusy(false);
    }
  };

  const handleRespondReview = async (reviewId: string) => {
    const text = (replyDrafts[reviewId] ?? '').trim();
    if (!text) {
      showToast('Vui lòng nhập nội dung phản hồi khách hàng.');
      return;
    }
    setBusy(true);
    try {
      await adminBranchAiService.respondToReview(reviewId, text);
      setReplyDrafts((prev) => ({ ...prev, [reviewId]: '' }));
      showToast('Đã lưu phản hồi & đóng cảnh báo đỏ thành công!');
      void loadAll();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể gửi phản hồi.');
    } finally {
      setBusy(false);
    }
  };

  const openBranchForm = (b?: BranchDto) => {
    if (b) {
      setEditingBranch(b);
      setBranchName(b.name);
      setBranchAddress(b.address);
      setBranchPhone(b.phone);
      setVietqrBank(b.vietqrBankId ?? 'MB');
      setVietqrAcc(b.vietqrAccountNo ?? '');
      setVietqrOwner(b.vietqrAccountName ?? '');
      setGeoRadius(String(b.geofenceRadiusMeters ?? 50));
      setMaxTables(String(b.maxTables ?? 30));
    } else {
      setEditingBranch(null);
      setBranchName('');
      setBranchAddress('');
      setBranchPhone('');
      setVietqrBank('MB');
      setVietqrAcc('');
      setVietqrOwner('');
      setGeoRadius('50');
      setMaxTables('30');
    }
    setBranchModal(true);
  };

  const handleSaveBranch = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    try {
      const payload = {
        name: branchName.trim(),
        address: branchAddress.trim(),
        phone: branchPhone.trim(),
        vietqrBankId: vietqrBank.trim().toUpperCase(),
        vietqrAccountNo: vietqrAcc.trim() || undefined,
        vietqrAccountName: vietqrOwner.trim() || undefined,
        geofenceRadiusMeters: Number.parseInt(geoRadius, 10) || 50,
        maxTables: Number.parseInt(maxTables, 10) || 30,
      };
      if (editingBranch) {
        await adminBranchAiService.updateBranch(editingBranch.id, payload);
        showToast('Đã cập nhật cấu hình chi nhánh & VietQR!');
      } else {
        await adminBranchAiService.createBranch(payload);
        showToast('Đã khởi tạo chi nhánh mới trong hệ thống!');
      }
      setBranchModal(false);
      void loadAll();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể lưu chi nhánh.');
    } finally {
      setBusy(false);
    }
  };

  const handleAddDevice = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    try {
      await adminBranchAiService.createDevice({
        branchId: devBranchId || branches[0]?.id || null,
        name: devName.trim(),
        deviceType: devType,
        model: devModel.trim() || undefined,
        ipAddress: devIp.trim(),
        port: Number.parseInt(devPort, 10) || 9100,
      });
      setDeviceModal(false);
      setDevName('');
      showToast('Đã thêm thiết bị phần cứng LAN mới!');
      void loadAll();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể thêm thiết bị.');
    } finally {
      setBusy(false);
    }
  };

  const handleTestPrint = async (id: string, name: string) => {
    try {
      await adminBranchAiService.testPrintDevice(id);
      showToast(`Kết nối TCP thành công tới thiết bị "${name}"!`);
      void loadAll();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể kết nối TCP tới thiết bị.');
    }
  };

  const handleDeleteDevice = async (id: string) => {
    try {
      await adminBranchAiService.deleteDevice(id);
      showToast('Đã xóa thiết bị khỏi danh sách.');
      void loadAll();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Không thể xóa thiết bị.');
    }
  };

  const forecastItems = React.useMemo(() => forecast?.items ?? [], [forecast]);
  const reviewItems = React.useMemo(() => sentiment?.reviews ?? [], [sentiment]);
  const forecastPagination = useClientPagination(forecastItems, 10);
  const reviewsPagination = useClientPagination(reviewItems, 10);

  return (
    <div className="p-4 sm:p-6 lg:p-8 max-w-7xl mx-auto space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <h1 className="text-2xl font-bold text-ops-ink tracking-tight">Tự Động Hóa, Chi Nhánh &amp; Thiết Bị</h1>
      </div>

      {!canViewAi && !canManageBranchDevice ? (
        <div className="bg-amber-50 border border-amber-200 rounded-xl p-6 text-sm text-amber-900">
          Tài khoản của bạn chưa được cấp quyền truy cập phân hệ Tự động hóa hoặc Cấu hình Chi nhánh &amp; Thiết bị.
        </div>
      ) : (
        <>
      {/* Tabs */}
      <div className="flex flex-wrap gap-2 border-b border-ops-border">
        {(
          [
            ...(canViewAi
              ? ([
                  { id: 'forecast', label: 'Dự Báo Kho & Nhập Hàng', icon: ShoppingCart },
                  {
                    id: 'sentiment',
                    label: `Phản Hồi & Cảnh Báo Đỏ (${sentiment?.unresolvedRedAlertsCount ?? 0})`,
                    icon: MessageSquareWarning,
                  },
                ] as const)
              : []),
            ...(canManageBranchDevice
              ? ([
                  { id: 'branches', label: `Chi Nhánh & VietQR (${branches.length})`, icon: Building2 },
                  { id: 'devices', label: `Thiết Bị In (${devices.length})`, icon: Printer },
                ] as const)
              : []),
          ]
        ).map((t) => {
          const Icon = t.icon;
          return (
            <button
              key={t.id}
              type="button"
              onClick={() => setActiveTab(t.id)}
              className={`px-4 py-2.5 text-xs font-bold border-b-2 inline-flex items-center gap-1.5 cursor-pointer ${
                activeTab === t.id
                  ? 'border-ops-brand text-ops-brand'
                  : 'border-transparent text-ops-muted hover:text-ops-ink'
              }`}
            >
              <Icon className="h-3.5 w-3.5" />
              {t.label}
            </button>
          );
        })}
      </div>

      {/* TAB 1: AI Demand Forecast & Auto-PO */}
      {activeTab === 'forecast' && (
        <div className="space-y-4">
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
            <KpiCard
              title="Mặt Hàng Cần Nhập (7 Ngày Tới)"
              value={String(forecast?.itemsNeedingReorder ?? 0)}
              badge={{ text: `Hệ số ×${forecast?.multiplier ?? 1}`, variant: 'warning' }}
            />
            <KpiCard
              title="Dự Toán Tổng Ngân Sách PO"
              value={formatVND(forecast?.totalEstimatedPoVnd ?? 0)}
              subtext="Tính từ tiêu thụ BOM thực tế 30 ngày"
            />
            <div className="bg-white border border-ops-border rounded-xl p-4 flex flex-col justify-between gap-2">
              <div className="flex items-center justify-between text-xs">
                <span className="font-semibold text-ops-muted">Hệ số thời tiết / sự kiện:</span>
                <select
                  value={factor}
                  onChange={(e) => setFactor(e.target.value as 'normal' | 'rain' | 'weekend' | 'holiday')}
                  className="px-2 py-1 bg-ops-bg border border-ops-border rounded text-xs font-bold"
                >
                  <option value="normal">Ngày thường (×1.0)</option>
                  <option value="weekend">Cuối tuần (×1.35)</option>
                  <option value="holiday">Ngày lễ / Cao điểm (×1.5)</option>
                  <option value="rain">Trời mưa (×0.85)</option>
                </select>
              </div>
              {/* Tạm ẩn nút sinh đơn PO tự động khi mục Đơn mua hàng đang ẩn */}
              {false && (
                <button
                  type="button"
                  disabled={busy || (forecast?.itemsNeedingReorder ?? 0) === 0}
                  onClick={() => void handleGeneratePos()}
                  className="w-full py-2 bg-ops-brand hover:bg-ops-brand-dark disabled:opacity-50 text-white rounded-lg text-xs font-bold inline-flex items-center justify-center gap-1.5 cursor-pointer"
                >
                  <Sparkles className="h-3.5 w-3.5" />
                  {busy ? 'Đang sinh PO...' : 'Tự Động Tạo Đơn PO Theo NCC'}
                </button>
              )}
            </div>
          </div>

          <div className="bg-white border border-ops-border rounded-xl p-5 overflow-x-auto">
            <table className="w-full text-left border-collapse text-xs min-w-[860px]">
              <thead>
                <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
                  <th className="py-2.5 px-3">Nguyên liệu / NCC</th>
                  <th className="py-2.5 px-3 text-right">Tồn hiện tại</th>
                  <th className="py-2.5 px-3 text-right">Dự báo 7 ngày</th>
                  <th className="py-2.5 px-3 text-right">Đề xuất nhập</th>
                  <th className="py-2.5 px-3 text-right">Dự toán (VND)</th>
                  <th className="py-2.5 px-3">Mức độ</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-ops-border">
                {forecastPagination.pageItems.map((row) => (
                  <tr key={row.inventoryItemId} className="hover:bg-ops-bg/50">
                    <td className="py-3 px-3">
                      <div className="font-bold text-ops-ink">{row.itemName}</div>
                      <div className="text-[11px] text-ops-muted">{row.supplierName}</div>
                    </td>
                    <td className="py-3 px-3 text-right font-mono">
                      {row.currentStock} {row.unit}
                    </td>
                    <td className="py-3 px-3 text-right font-mono">
                      {row.projected7DayDemand} {row.unit}
                    </td>
                    <td className="py-3 px-3 text-right font-mono font-bold text-ops-brand">
                      {row.recommendedReorderQty} {row.unit}
                    </td>
                    <td className="py-3 px-3 text-right font-mono font-bold">
                      {formatVND(row.estimatedReorderCostVnd)}
                    </td>
                    <td className="py-3 px-3 whitespace-nowrap">
                      <span
                        className={`px-2 py-0.5 rounded-full text-[10px] font-bold border whitespace-nowrap ${
                          row.urgency === 'CRITICAL'
                            ? 'bg-rose-50 text-rose-800 border-rose-200'
                            : row.urgency === 'RECOMMENDED'
                            ? 'bg-amber-50 text-amber-800 border-amber-300'
                            : 'bg-emerald-50 text-emerald-800 border-emerald-200'
                        }`}
                      >
                        {row.urgency === 'CRITICAL'
                          ? 'Cần nhập gấp'
                          : row.urgency === 'RECOMMENDED'
                          ? 'Nên nhập thêm'
                          : 'Đủ dùng'}
                      </span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            <AdminPagination
              page={forecastPagination.page}
              totalPages={forecastPagination.totalPages}
              totalItems={forecastPagination.totalItems}
              pageSize={forecastPagination.pageSize}
              onPageChange={forecastPagination.setPage}
              onPageSizeChange={forecastPagination.setPageSize}
              itemLabel="nguyên liệu"
            />
          </div>
        </div>
      )}

      {/* TAB 2: AI Sentiment & Red Alerts */}
      {activeTab === 'sentiment' && (
        <div className="space-y-4">
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
            <KpiCard
              title="Điểm Đánh Giá Trung Bình"
              value={`${sentiment?.avgRating ?? 0} ★`}
              subtext={`${sentiment?.totalReviews ?? 0} đánh giá thực tế`}
            />
            <KpiCard
              title="Phản Hồi Tích Cực"
              value={String(sentiment?.positiveCount ?? 0)}
              badge={{ text: 'POSITIVE', variant: 'success' }}
            />
            <KpiCard
              title="Phản Hồi Tiêu Cực"
              value={String(sentiment?.negativeCount ?? 0)}
              badge={{ text: 'NEGATIVE', variant: 'warning' }}
            />
            <KpiCard
              title="Cảnh Báo Đỏ Chưa Xử Lý"
              value={String(sentiment?.unresolvedRedAlertsCount ?? 0)}
              badge={{
                text: (sentiment?.unresolvedRedAlertsCount ?? 0) > 0 ? 'KHẨN CẤP' : 'An toàn',
                variant: (sentiment?.unresolvedRedAlertsCount ?? 0) > 0 ? 'danger' : 'success',
              }}
            />
          </div>

          <div className="space-y-3">
            {(sentiment?.reviews ?? []).length === 0 ? (
              <div className="bg-white border border-ops-border rounded-xl p-10 text-center text-xs text-ops-muted">
                Chưa có đánh giá nào từ thực khách.
              </div>
            ) : (
              reviewsPagination.pageItems.map((rev) => (
                <div
                  key={rev.id}
                  className={`bg-white border rounded-xl p-4 space-y-2.5 ${
                    rev.isRedAlert && !rev.resolvedAt ? 'border-rose-400 bg-rose-50/40' : 'border-ops-border'
                  }`}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-center gap-2 text-xs">
                      {rev.isRedAlert && !rev.resolvedAt && (
                        <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-rose-700 text-white text-[10px] font-bold">
                          <AlertTriangle className="h-3 w-3" />
                          CẢNH BÁO ĐỎ
                        </span>
                      )}
                      <strong className="text-ops-ink">{rev.customerName}</strong>
                      <span className="font-mono text-amber-600 font-bold">{'★'.repeat(rev.ratingStars)}</span>
                      <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-ops-bg border border-ops-border">
                        {rev.sentimentLabel}
                      </span>
                    </div>
                    <div className="flex flex-wrap gap-1">
                      {rev.topics.map((topic) => (
                        <span
                          key={topic}
                          className="px-2 py-0.5 rounded bg-stone-100 text-stone-700 text-[10px] font-semibold"
                        >
                          #{topic}
                        </span>
                      ))}
                    </div>
                  </div>

                  <p className="text-xs text-ops-ink">{rev.comment || '(Không có nội dung nhận xét)'}</p>

                  {rev.managerResponse ? (
                    <div className="p-2.5 rounded-lg bg-emerald-50 border border-emerald-200 text-xs text-emerald-900 flex items-center gap-2">
                      <CheckCircle2 className="h-4 w-4 shrink-0" />
                      <span>
                        <strong>Đã phản hồi:</strong> {rev.managerResponse}
                      </span>
                    </div>
                  ) : (
                    <div className="flex gap-2">
                      <input
                        type="text"
                        value={replyDrafts[rev.id] ?? ''}
                        onChange={(e) => setReplyDrafts((prev) => ({ ...prev, [rev.id]: e.target.value }))}
                        placeholder="Nhập lời xin lỗi / hướng xử lý đền bù để đóng cảnh báo..."
                        className="flex-1 px-3 py-1.5 text-xs bg-ops-bg border border-ops-border rounded-lg"
                      />
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void handleRespondReview(rev.id)}
                        className="inline-flex items-center gap-1 px-3 py-1.5 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
                      >
                        <Send className="h-3 w-3" />
                        Gửi &amp; Xử lý
                      </button>
                    </div>
                  )}
                </div>
              ))
            )}
          </div>
          <AdminPagination
            page={reviewsPagination.page}
            totalPages={reviewsPagination.totalPages}
            totalItems={reviewsPagination.totalItems}
            pageSize={reviewsPagination.pageSize}
            onPageChange={reviewsPagination.setPage}
            onPageSizeChange={reviewsPagination.setPageSize}
            itemLabel="đánh giá"
          />
        </div>
      )}

      {/* TAB 3: Branches & VietQR */}
      {activeTab === 'branches' && (
        <div className="space-y-4">
          <div className="flex justify-end">
            <button
              type="button"
              onClick={() => openBranchForm()}
              className="inline-flex items-center gap-1.5 px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
            >
              <Plus className="h-3.5 w-3.5" />
              Thêm Chi Nhánh Mới
            </button>
          </div>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            {branches.map((b) => (
              <div key={b.id} className="bg-white border border-ops-border rounded-xl p-5 space-y-3">
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <div className="font-mono text-[11px] text-ops-brand font-bold">{b.branchCode ?? 'MAIN'}</div>
                    <h3 className="font-bold text-ops-ink text-base">{b.name}</h3>
                    <p className="text-xs text-ops-muted">{b.address} · {b.phone}</p>
                  </div>
                  <button
                    type="button"
                    onClick={() => openBranchForm(b)}
                    className="px-3 py-1 bg-ops-bg border border-ops-border hover:bg-stone-200 rounded text-xs font-semibold cursor-pointer"
                  >
                    Cấu hình
                  </button>
                </div>
                <div className="grid grid-cols-2 gap-2 pt-2 border-t border-ops-border text-xs">
                  <div>
                    <span className="text-ops-muted block text-[11px]">VietQR thụ hưởng</span>
                    <strong className="font-mono">{b.vietqrBankId ?? '—'} · {b.vietqrAccountNo ?? 'Chưa cấu hình'}</strong>
                  </div>
                  <div>
                    <span className="text-ops-muted block text-[11px]">Geofence / Quy mô</span>
                    <strong>Bán kính {b.geofenceRadiusMeters}m · {b.maxTables} bàn</strong>
                  </div>
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* TAB 4: LAN Devices & ESC/POS */}
      {activeTab === 'devices' && (
        <div className="space-y-4">
          <div className="flex justify-end">
            <button
              type="button"
              onClick={() => setDeviceModal(true)}
              className="inline-flex items-center gap-1.5 px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
            >
              <Plus className="h-3.5 w-3.5" />
              Thêm Máy In / Thiết Bị LAN
            </button>
          </div>
          <div className="bg-white border border-ops-border rounded-xl p-5 overflow-x-auto">
            <table className="w-full text-left border-collapse text-xs min-w-[700px]">
              <thead>
                <tr className="border-b border-ops-border text-ops-muted uppercase font-mono text-[11px]">
                  <th className="py-2.5 px-3">Thiết bị</th>
                  <th className="py-2.5 px-3">Loại / Model</th>
                  <th className="py-2.5 px-3">IP : Port</th>
                  <th className="py-2.5 px-3">Trạng thái</th>
                  <th className="py-2.5 px-3 text-right">Thao tác</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-ops-border">
                {devices.length === 0 ? (
                  <tr>
                    <td colSpan={5} className="py-8 text-center text-ops-muted">
                      Chưa khai báo thiết bị LAN nào. Nhấn &quot;Thêm Máy In / Thiết Bị LAN&quot; để cấu hình.
                    </td>
                  </tr>
                ) : (
                  devices.map((d) => (
                    <tr key={d.id} className="hover:bg-ops-bg/50">
                      <td className="py-3 px-3 font-bold text-ops-ink">{d.name}</td>
                      <td className="py-3 px-3 text-ops-muted">
                        {d.deviceType} {d.model ? `· ${d.model}` : ''}
                      </td>
                      <td className="py-3 px-3 font-mono">{d.ipAddress}:{d.port}</td>
                      <td className="py-3 px-3">
                        <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-50 text-emerald-800 border border-emerald-200">
                          {d.status} ({d.lastPingMs ?? 5}ms)
                        </span>
                      </td>
                      <td className="py-3 px-3 text-right space-x-2">
                        <button
                          type="button"
                          onClick={() => void handleTestPrint(d.id, d.name)}
                          className="px-2.5 py-1 bg-white border border-ops-border hover:bg-ops-bg rounded text-[11px] font-bold cursor-pointer"
                        >
                          In Test
                        </button>
                        <button
                          type="button"
                          onClick={() => void handleDeleteDevice(d.id)}
                          className="p-1 text-rose-600 hover:bg-rose-50 rounded cursor-pointer align-middle"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* Modal Branch */}
      {branchModal && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-lg p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">
                {editingBranch ? 'Cập Nhật Chi Nhánh & VietQR' : 'Khởi Tạo Chi Nhánh Mới'}
              </h3>
              <button type="button" onClick={() => setBranchModal(false)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleSaveBranch} className="space-y-3">
              <div>
                <label className="block text-xs font-semibold mb-1">Tên chi nhánh</label>
                <input
                  type="text"
                  value={branchName}
                  onChange={(e) => setBranchName(e.target.value)}
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  required
                />
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-semibold mb-1">Địa chỉ</label>
                  <input
                    type="text"
                    value={branchAddress}
                    onChange={(e) => setBranchAddress(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                    required
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Hotline</label>
                  <input
                    type="text"
                    value={branchPhone}
                    onChange={(e) => setBranchPhone(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                    required
                  />
                </div>
              </div>
              <div className="grid grid-cols-3 gap-3">
                <div>
                  <label className="block text-xs font-semibold mb-1">Ngân hàng VietQR</label>
                  <input
                    type="text"
                    value={vietqrBank}
                    onChange={(e) => setVietqrBank(e.target.value)}
                    placeholder="MB / VCB"
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs uppercase"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Số tài khoản</label>
                  <input
                    type="text"
                    value={vietqrAcc}
                    onChange={(e) => setVietqrAcc(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Chủ tài khoản</label>
                  <input
                    type="text"
                    value={vietqrOwner}
                    onChange={(e) => setVietqrOwner(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  />
                </div>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-semibold mb-1">Bán kính Geofence (m)</label>
                  <input
                    type="number"
                    min={10}
                    value={geoRadius}
                    onChange={(e) => setGeoRadius(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Số bàn tối đa</label>
                  <input
                    type="number"
                    min={1}
                    value={maxTables}
                    onChange={(e) => setMaxTables(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                  />
                </div>
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setBranchModal(false)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={busy}
                  className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  Lưu Chi Nhánh
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Modal Device */}
      {deviceModal && (
        <div className="fixed inset-0 z-50 bg-stone-900/50 flex items-center justify-center p-4">
          <div className="bg-white border border-ops-border rounded-xl shadow-2xl w-full max-w-md p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-ops-border pb-3">
              <h3 className="font-bold text-ops-ink">Thêm Thiết Bị LAN / Máy In ESC/POS</h3>
              <button type="button" onClick={() => setDeviceModal(false)} className="text-ops-muted cursor-pointer">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleAddDevice} className="space-y-3">
              {branches.length > 0 && (
                <div>
                  <label className="block text-xs font-semibold mb-1">Chi nhánh lắp đặt</label>
                  <select
                    value={devBranchId || branches[0]?.id || ''}
                    onChange={(e) => setDevBranchId(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  >
                    {branches.map((b) => (
                      <option key={b.id} value={b.id}>
                        {b.name} {b.branchCode ? `(${b.branchCode})` : ''}
                      </option>
                    ))}
                  </select>
                </div>
              )}
              <div>
                <label className="block text-xs font-semibold mb-1">Tên thiết bị</label>
                <input
                  type="text"
                  value={devName}
                  onChange={(e) => setDevName(e.target.value)}
                  placeholder="Máy in Bill Thu ngân"
                  className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  required
                />
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-semibold mb-1">Loại</label>
                  <select
                    value={devType}
                    onChange={(e) => setDevType(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  >
                    <option value="CASHIER_PRINTER">Máy in Thu ngân</option>
                    <option value="KITCHEN_PRINTER">Máy in Bếp KDS</option>
                    <option value="KDS_TABLET">Tablet KDS</option>
                    <option value="POS_TERMINAL">Trạm POS</option>
                  </select>
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Model</label>
                  <input
                    type="text"
                    value={devModel}
                    onChange={(e) => setDevModel(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg text-xs"
                  />
                </div>
              </div>
              <div className="grid grid-cols-3 gap-3">
                <div className="col-span-2">
                  <label className="block text-xs font-semibold mb-1">Địa chỉ IP LAN</label>
                  <input
                    type="text"
                    value={devIp}
                    onChange={(e) => setDevIp(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                    required
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Port</label>
                  <input
                    type="number"
                    value={devPort}
                    onChange={(e) => setDevPort(e.target.value)}
                    className="w-full px-3 py-2 bg-ops-bg border border-ops-border rounded-lg font-mono text-xs"
                    required
                  />
                </div>
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setDeviceModal(false)}
                  className="px-4 py-2 border border-ops-border rounded-lg text-xs font-semibold cursor-pointer"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={busy}
                  className="px-4 py-2 bg-ops-brand hover:bg-ops-brand-dark text-white rounded-lg text-xs font-bold cursor-pointer"
                >
                  Thêm Thiết Bị
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
        </>
      )}

      <AdminToast message={toastMsg} />
    </div>
  );
}
