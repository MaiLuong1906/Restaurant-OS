import { fetchApi } from '../lib/api-client';
import { generateIdempotencyKey } from '../lib/utils';

export type DenominationMap = Record<string, number>;

export const VND_DENOMINATIONS = [
  500_000,
  200_000,
  100_000,
  50_000,
  20_000,
  10_000,
  5_000,
  2_000,
  1_000,
] as const;

export const PETTY_CASH_SELF_LIMIT_VND = 500_000;

export function computeDenominationTotal(denoms?: DenominationMap | null): number {
  if (!denoms) return 0;
  return Object.entries(denoms).reduce((sum, [key, count]) => {
    const face = Number.parseInt(key, 10);
    const qty = Number.isFinite(count) ? Math.max(0, Math.round(count)) : 0;
    return Number.isNaN(face) ? sum : sum + face * qty;
  }, 0);
}

export interface CashPayoutDto {
  id: string;
  shiftId: string;
  amount: number;
  actualSpentAmount?: number | null;
  note: string;
  spenderName: string;
  receiptStatus: 'PENDING_RECEIPT' | 'RECEIPT_ATTACHED' | 'RECONCILED' | string;
  receiptImageUrl?: string | null;
  approvedByName?: string | null;
  createdByName: string;
  idempotencyKey?: string | null;
  createdAt: string;
}

export interface CashDrawerEventDto {
  id: string;
  shiftId: string;
  eventType: string;
  reason: string;
  actorName: string;
  approverName?: string | null;
  idempotencyKey?: string | null;
  createdAt: string;
}

export interface PreCloseCheckDto {
  shiftId: string;
  openTablesCount: number;
  pendingPayoutsCount: number;
  unapprovedPayoutsCount: number;
  canCloseCleanly: boolean;
  warnings: string[];
}

export interface CashShiftDto {
  id: string;
  cashierId: string;
  cashierName: string;
  startTime: string;
  endTime?: string | null;
  openingCash: number;
  cashSales: number | null;
  depositCashCollected: number;
  cashRefundsOrPayouts: number;
  expectedCashInDrawer: number | null;
  bankTransferSales: number;
  cardSales: number;
  qrAndCardSales: number;
  totalOrdersSettled: number;
  totalRevenue: number | null;
  actualCountedCash?: number | null;
  discrepancy?: number | null;
  discrepancyReason?: string | null;
  status: 'OPEN' | 'PENDING_APPROVAL' | 'CLOSED' | string;
  blindMode: boolean;
  verifiedBy?: string | null;
  verifiedByName?: string | null;
  notes?: string | null;
  openingDenominations?: DenominationMap;
  closingDenominations?: DenominationMap;
  payoutLogs: CashPayoutDto[];
  drawerEvents?: CashDrawerEventDto[];
}

export interface VerifyManagerPinResponse {
  approvalToken: string;
  approverName: string;
  approverRole: string;
}

export const posShiftService = {
  getCurrentShift(): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>('/pos/shifts/current');
  },

  getShiftHistory(): Promise<CashShiftDto[]> {
    return fetchApi<CashShiftDto[]>('/pos/shifts/history');
  },

  preCloseCheck(): Promise<PreCloseCheckDto> {
    return fetchApi<PreCloseCheckDto>('/pos/shifts/pre-close-check');
  },

  openShift(
    openingCash: number,
    notes?: string,
    idempotencyKey = generateIdempotencyKey(),
    openingDenominations?: DenominationMap
  ): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>('/pos/shifts/open', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        openingCash,
        openingDenominations:
          openingDenominations && Object.keys(openingDenominations).length > 0
            ? openingDenominations
            : undefined,
        notes,
        idempotencyKey,
      }),
    });
  },

  recordPayout(
    payload: {
      shiftId?: string;
      amount: number;
      note: string;
      spenderName?: string;
      receiptImageUrl?: string;
      managerApprovalToken?: string;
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

  recordDrawerEvent(
    payload: {
      shiftId?: string;
      eventType?: string;
      reason: string;
      managerApprovalToken?: string;
    },
    idempotencyKey = generateIdempotencyKey()
  ): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>('/pos/shifts/drawer-events', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        ...payload,
        eventType: payload.eventType ?? 'NO_SALE_OPEN',
        idempotencyKey,
      }),
    });
  },

  settleShift(
    payload: {
      shiftId?: string;
      actualCountedCash: number;
      closingDenominations?: DenominationMap;
      discrepancyReason?: string;
    },
    idempotencyKey = generateIdempotencyKey()
  ): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>('/pos/shifts/settle', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        ...payload,
        closingDenominations:
          payload.closingDenominations && Object.keys(payload.closingDenominations).length > 0
            ? payload.closingDenominations
            : undefined,
        idempotencyKey,
      }),
    });
  },

  approveShift(shiftId: string, approvalNote?: string): Promise<CashShiftDto> {
    return fetchApi<CashShiftDto>(`/pos/shifts/${shiftId}/approve`, {
      method: 'POST',
      body: JSON.stringify({ approvalNote }),
    });
  },

  verifyManagerPin(
    pin: string,
    requiredPermission: 'POS:PETTY_CASH:APPROVE' | 'POS:CASH_SHIFT:APPROVE'
  ): Promise<VerifyManagerPinResponse> {
    return fetchApi<VerifyManagerPinResponse>('/auth/verify-manager-pin', {
      method: 'POST',
      body: JSON.stringify({ pin, requiredPermission }),
    });
  },
};
