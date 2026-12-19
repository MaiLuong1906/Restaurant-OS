import { describe, expect, it, vi, beforeEach } from 'vitest';
import {
  computeDenominationTotal,
  PETTY_CASH_SELF_LIMIT_VND,
  posShiftService,
} from '../posShiftService';
import { usePosStore } from '../../stores/usePosStore';
import { ApiError } from '../../lib/api-client';

describe('posShiftService & Blind Count / Shift Guard', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    usePosStore.setState({
      backendShift: null,
      shiftHistory: [],
      preCloseCheck: null,
      shiftLoading: false,
      shiftError: null,
      shiftInitialized: false,
    });
  });

  it('computes VND denomination totals accurately as integer VND', () => {
    expect(
      computeDenominationTotal({
        '500000': 3,
        '200000': 2,
        '50000': 1,
        '10000': 5,
      })
    ).toBe(2_000_000);
    expect(computeDenominationTotal({})).toBe(0);
    expect(computeDenominationTotal(null)).toBe(0);
    expect(PETTY_CASH_SELF_LIMIT_VND).toBe(500_000);
  });

  it('sets backendShift to null cleanly when GET /pos/shifts/current returns 404', async () => {
    vi.spyOn(posShiftService, 'getCurrentShift').mockRejectedValue(
      new ApiError('NOT_FOUND', 'Chưa mở ca', 404)
    );

    const res = await usePosStore.getState().fetchCurrentShift();
    expect(res).toBeNull();
    expect(usePosStore.getState().backendShift).toBeNull();
    expect(usePosStore.getState().shiftInitialized).toBe(true);
    expect(usePosStore.getState().shiftError).toBeNull();
  });

  it('returns DISCREPANCY_REASON_REQUIRED code on blind count mismatch without losing state', async () => {
    vi.spyOn(posShiftService, 'settleShift').mockRejectedValue(
      new ApiError('DISCREPANCY_REASON_REQUIRED', 'Lệch -50000 VND', 409)
    );

    const res = await usePosStore.getState().settleCashShift({
      actualCountedCash: 1_950_000,
      closingDenominations: { '500000': 3, '100000': 4, '50000': 1 },
    });

    expect(res.ok).toBe(false);
    expect(res.code).toBe('DISCREPANCY_REASON_REQUIRED');
  });

  it('returns PETTY_CASH_APPROVAL_REQUIRED when payout exceeds cashier limit', async () => {
    vi.spyOn(posShiftService, 'recordPayout').mockRejectedValue(
      new ApiError('PETTY_CASH_APPROVAL_REQUIRED', 'Vượt hạn mức 500.000 VND', 403)
    );

    const res = await usePosStore.getState().recordCashPayout({
      amount: 600_000,
      note: 'Mua gấp hải sản',
    });

    expect(res.ok).toBe(false);
    expect(res.code).toBe('PETTY_CASH_APPROVAL_REQUIRED');
  });
});
