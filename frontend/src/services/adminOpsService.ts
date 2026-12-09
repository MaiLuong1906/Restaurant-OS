import { fetchApi } from '@/lib/api-client';
import { generateIdempotencyKey } from '@/lib/utils';

// ─── Cash Shift & Petty Cash (UC_MGR_01, UC_MGR_06, UC_CASH_05) ─────────────

export interface CashPayoutDto {
  id: string;
  shiftId: string;
  amount: number;
  actualSpentAmount?: number | null;
  note: string;
  spenderName: string;
  receiptStatus: string;
  receiptImageUrl?: string | null;
  approvedByName?: string | null;
  createdByName: string;
  idempotencyKey?: string | null;
  createdAt: string;
}

export interface CashShiftDto {
  id: string;
  cashierId: string;
  cashierName: string;
  startTime: string;
  endTime?: string | null;
  openingCash: number;
  cashSales: number;
  depositCashCollected: number;
  cashRefundsOrPayouts: number;
  expectedCashInDrawer: number;
  bankTransferSales: number;
  cardSales: number;
  qrAndCardSales: number;
  totalOrdersSettled: number;
  totalRevenue: number;
  actualCountedCash?: number | null;
  discrepancy?: number | null;
  discrepancyReason?: string | null;
  status: 'OPEN' | 'PENDING_APPROVAL' | 'CLOSED' | string;
  verifiedBy?: string | null;
  verifiedByName?: string | null;
  notes?: string | null;
  payoutLogs: CashPayoutDto[];
}

// ─── Admin Bills & Void/Refund (UC_MGR_04, UC_MGR_05) ───────────────────────

export interface BillItemSnapshotDto {
  orderItemId: string;
  dishId: string;
  dishName: string;
  portionName: string;
  quantity: number;
  unitPrice: number;
  lineTotal: number;
  status: string;
}

export interface AdminBillDto {
  id: string;
  orderId: string;
  orderCode: string;
  billCode: string;
  tableNumber: string;
  cashierName: string;
  paymentMethod: string;
  status: 'UNPAID' | 'PAID' | 'REFUNDED' | 'CANCELLED' | string;
  subtotal: number;
  discountAmount: number;
  discountReason?: string | null;
  taxAmount: number;
  serviceCharge: number;
  finalAmount: number;
  refundAmount: number;
  voidReason?: string | null;
  voidedByName?: string | null;
  voidedAt?: string | null;
  paidAt?: string | null;
  createdAt: string;
  items: BillItemSnapshotDto[];
}

export interface AdminBillsSummaryDto {
  totalRevenue: number;
  totalRefundedOrVoided: number;
  paidCount: number;
  unpaidCount: number;
  voidOrRefundCount: number;
  avgBillValue: number;
  bills: AdminBillDto[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

// ─── Admin Dashboard KPI & KDS SLA Monitor (UC_MGR_03) ──────────────────────

export interface PendingApprovalDto {
  id: string;
  type: 'CASH_SHIFT_DISCREPANCY' | 'LEAVE_REQUEST' | 'LOW_STOCK' | 'OVERDUE_KDS' | string;
  title: string;
  subtitle: string;
  severity: 'HIGH' | 'MEDIUM' | 'LOW' | string;
  amountVnd?: number | null;
  linkHref: string;
  createdAt: string;
}

export interface DashboardRecentOrderDto {
  id: string;
  code: string;
  tableNumber: string;
  itemsSummary: string;
  paymentMethod: string;
  subtotal: number;
  taxAmount: number;
  totalAmount: number;
  status: string;
  createdAt: string;
}

export interface DashboardSummaryDto {
  period: string;
  revenue: number;
  orderCount: number;
  avgOrderValue: number;
  voidLossAmount: number;
  voidRatePercent: number;
  occupiedTables: number;
  totalTables: number;
  pendingApprovalsCount: number;
  pendingApprovals: PendingApprovalDto[];
  recentOrders: DashboardRecentOrderDto[];
}

export interface KdsSlaItemDto {
  orderItemId: string;
  orderId: string;
  orderCode: string;
  tableNumber: string;
  dishName: string;
  portionName: string;
  quantity: number;
  status: string;
  elapsedMinutes: number;
  slaLevel: 'GREEN' | 'YELLOW' | 'RED' | string;
  isExpedited: boolean;
  allergyNote?: string | null;
  createdAt: string;
}

export interface KdsSlaMonitorDto {
  totalActiveItems: number;
  greenCount: number;
  yellowCount: number;
  redCount: number;
  avgWaitMinutes: number;
  items: KdsSlaItemDto[];
}

export const adminOpsService = {
  // Cash Shift
  getCurrentShift(): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>('/pos/shifts/current');
  },

  getShiftHistory(): Promise<CashShiftDto[]> {
    return fetchApi<CashShiftDto[]>('/pos/shifts/history');
  },

  openShift(
    openingCash: number,
    notes?: string,
    idempotencyKey = generateIdempotencyKey()
  ): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>('/pos/shifts/open', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({ openingCash, notes, idempotencyKey }),
    });
  },

  recordPayout(
    payload: {
      shiftId?: string;
      amount: number;
      note: string;
      spenderName?: string;
      receiptImageUrl?: string;
    },
    idempotencyKey = generateIdempotencyKey()
  ): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>('/pos/shifts/payouts', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({ ...payload, idempotencyKey }),
    });
  },

  reconcilePayout(
    payoutId: string,
    payload: { actualSpentAmount: number; receiptImageUrl?: string; receiptStatus?: string }
  ): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>(`/pos/shifts/payouts/${payoutId}/reconcile`, {
      method: 'PATCH',
      body: JSON.stringify(payload),
    });
  },

  approvePayout(payoutId: string): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>(`/pos/shifts/payouts/${payoutId}/approve`, {
      method: 'PATCH',
    });
  },

  settleShift(
    payload: {
      shiftId?: string;
      actualCountedCash: number;
      discrepancyReason?: string;
    },
    idempotencyKey = generateIdempotencyKey()
  ): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>('/pos/shifts/settle', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({ ...payload, idempotencyKey }),
    });
  },

  approveShift(shiftId: string, approvalNote?: string): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>(`/pos/shifts/${shiftId}/approve`, {
      method: 'POST',
      body: JSON.stringify({ approvalNote }),
    });
  },

  // Bills
  getBills(params?: {
    status?: string;
    method?: string;
    search?: string;
    page?: number;
    size?: number;
  }): Promise<AdminBillsSummaryDto> {
    const query = new URLSearchParams();
    if (params?.status && params.status !== 'ALL') query.set('status', params.status);
    if (params?.method && params.method !== 'ALL') query.set('method', params.method);
    if (params?.search?.trim()) query.set('search', params.search.trim());
    if (typeof params?.page === 'number') query.set('page', String(params.page));
    if (typeof params?.size === 'number') query.set('size', String(params.size));
    const qs = query.toString();
    return fetchApi<AdminBillsSummaryDto>(`/admin/bills${qs ? `?${qs}` : ''}`);
  },

  voidOrRefundBill(
    billId: string,
    payload: {
      reason: string;
      managerPin: string;
      refundAmount?: number;
      recordAsWastage?: boolean;
    },
    idempotencyKey = generateIdempotencyKey()
  ): Promise<AdminBillDto> {
    return fetchApi<AdminBillDto>(`/admin/bills/${billId}/void`, {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({ ...payload, idempotencyKey }),
    });
  },

  approveItemVoid(
    orderItemId: string,
    payload: {
      quantityVoided: number;
      reason: string;
      managerPin: string;
      wasted?: boolean;
    },
    idempotencyKey = generateIdempotencyKey()
  ): Promise<unknown> {
    return fetchApi<unknown>(`/admin/bills/items/${orderItemId}/void`, {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({ ...payload, idempotencyKey }),
    });
  },

  // Dashboard & KDS SLA
  getDashboardSummary(period: 'live' | 'week' | 'month' = 'live'): Promise<DashboardSummaryDto> {
    return fetchApi<DashboardSummaryDto>(`/admin/dashboard/summary?period=${period}`);
  },

  getKdsSlaMonitor(): Promise<KdsSlaMonitorDto> {
    return fetchApi<KdsSlaMonitorDto>('/admin/dashboard/kds-sla');
  },

  prioritizeKdsItem(orderItemId: string): Promise<KdsSlaItemDto> {
    return fetchApi<KdsSlaItemDto>(`/admin/dashboard/kds-sla/items/${orderItemId}/prioritize`, {
      method: 'PATCH',
    });
  },
};
