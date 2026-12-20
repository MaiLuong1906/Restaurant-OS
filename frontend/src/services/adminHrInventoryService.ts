import { fetchApi } from '@/lib/api-client';
import { generateIdempotencyKey } from '@/lib/utils';

// ─── Roster, Leaves & Shift Swaps (UC_MGR_09, UC_OWN_09) ────────────────────

export interface WorkShiftCellDto {
  shiftId: string;
  shiftDate: string;
  shiftType: string;
  startTime: string;
  endTime: string;
  roleInShift: string;
  status: string;
  isPublished: boolean;
}

export interface StaffRosterRowDto {
  userId: string;
  employeeCode?: string | null;
  fullName: string;
  roleCode: string;
  roleDisplayName: string;
  department: string;
  shiftsByDate: Record<string, WorkShiftCellDto>;
  shiftsListByDate?: Record<string, WorkShiftCellDto[]>;
}

export interface AdminLeaveDto {
  id: string;
  staffId: string;
  staffName: string;
  type: string;
  startDate: string;
  endDate: string;
  reason: string;
  status: string;
  approvedBy?: string | null;
  createdAt?: string | null;
  calendarDays?: number | null;
  affectedShifts?: number | null;
}

export interface AdminOpenShiftDto {
  id: string;
  dateKey: string;
  startTime: string;
  endTime: string;
  role: string;
  title: string;
  zone: string;
  slotsTotal: number;
  slotsTaken: number;
  postedById?: string;
  note?: string | null;
}

export interface AdminShiftRegistrationDto {
  id: string;
  staffId: string;
  staffName: string;
  staffRole: string;
  openShiftId: string;
  dateKey: string;
  shiftTitle: string;
  startTime: string;
  endTime: string;
  zone: string;
  role: string;
  status: string;
  note?: string | null;
  createdAt?: string | null;
}

export interface ShiftSwapAdminDto {
  id: string;
  requesterId: string;
  requesterName: string;
  requesterShiftDate?: string | null;
  requesterShiftType: string;
  targetUserId: string;
  targetUserName: string;
  targetShiftDate?: string | null;
  targetShiftType: string;
  status: string;
  reason?: string | null;
  createdAt: string;
}

export interface WeeklyRosterDto {
  weekStart: string;
  weekEnd: string;
  allPublished: boolean;
  totalAssignedShifts: number;
  pendingLeavesCount: number;
  pendingSwapsCount: number;
  staffRows: StaffRosterRowDto[];
  leaveRequests: AdminLeaveDto[];
  shiftSwaps: ShiftSwapAdminDto[];
}

export interface AiRosterSuggestionDto {
  weekStart: string;
  estimatedLaborSavingsVnd: number;
  strategySummary: string;
  suggestions: {
    userId: string;
    fullName: string;
    roleCode: string;
    shiftDate: string;
    shiftType: string;
    reason: string;
  }[];
}

// ─── Payroll & Tip Pool (UC_OWN_05) ─────────────────────────────────────────

export interface PayrollEntryDto {
  id: string;
  staffId: string;
  employeeCode: string;
  staffName: string;
  roleCode: string;
  month: string;
  status: string;
  paymentStatus: string;
  workedHours: number;
  hourlyRate: number;
  baseSalary: number;
  allowance: number;
  bonus: number;
  tipAmount: number;
  deductions: number;
  bhxhAmount: number;
  advanceAmount: number;
  netSalary: number;
  paidAt?: string | null;
  paymentNote?: string | null;
}

export interface AdminPayrollSummaryDto {
  month: string;
  isLocked: boolean;
  staffCount: number;
  totalWorkedHours: number;
  totalBaseAndAllowance: number;
  totalTipPool: number;
  totalNetPayroll: number;
  entries: PayrollEntryDto[];
}

export type PayrollAdjustmentCategory = 'LATE_PENALTY' | 'VIOLATION' | 'BONUS' | 'ADVANCE';

export interface PayrollAdjustmentItemDto {
  id: string;
  staffId: string;
  staffName: string;
  employeeCode: string;
  roleCode: string;
  workDate: string;
  monthKey: string;
  category: PayrollAdjustmentCategory;
  amountVnd: number;
  reason: string;
  createdBy?: string | null;
  createdAt: string;
}

// ─── Periodic Inventory Audit & PO Return Notes (UC_MGR_07, UC_MGR_08) ──────

export interface RawAuditDto {
  id: string;
  auditCode: string;
  inventoryItemId: string;
  itemName: string;
  unit: string;
  theoreticalQuantity: number;
  actualQuantity: number;
  varianceQuantity: number;
  variancePercent: number;
  costImpactVnd: number;
  discrepancyReport?: string | null;
  status: 'COMPLETED' | 'FLAGGED' | string;
  auditedByName: string;
  createdAt: string;
}

export interface IngredientCountHistorySession {
  countedAt: string;
  totalItems: number;
  discrepancies: number;
  items: Array<{
    name: string;
    unit: string;
    theoreticalStock: number;
    actualStock: number;
    variance: number;
    reason?: string | null;
  }>;
}

export interface PortionAdjustmentHistoryItem {
  adjustedAt: string;
  dishName: string;
  oldPortions: number;
  newPortions: number;
  reason?: string | null;
}

export interface PoReturnNoteDto {
  id: string;
  returnCode: string;
  purchaseOrderId: string;
  poCode: string;
  supplierId: string;
  supplierName: string;
  inventoryItemId: string;
  itemName: string;
  unit: string;
  returnedQuantity: number;
  unitCostVnd: number;
  debtOffsetVnd: number;
  reason: string;
  evidenceImageUrl?: string | null;
  createdByName: string;
  createdAt: string;
}

export const adminHrInventoryService = {
  // Roster & Approvals
  getWeeklyRoster(weekStart?: string): Promise<WeeklyRosterDto> {
    const qs = weekStart ? `?weekStart=${encodeURIComponent(weekStart)}` : '';
    return fetchApi<WeeklyRosterDto>(`/admin/roster${qs}`);
  },

  upsertWorkShift(payload: {
    userId: string;
    shiftDate: string;
    shiftType: string;
    roleInShift?: string;
  }): Promise<WorkShiftCellDto | null> {
    return fetchApi<WorkShiftCellDto | null>('/admin/roster/shifts', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  setDayShifts(payload: {
    userId: string;
    shiftDate: string;
    shiftTypes: string[];
    roleInShift?: string;
  }): Promise<WorkShiftCellDto[]> {
    return fetchApi<WorkShiftCellDto[]>('/admin/roster/shifts/day', {
      method: 'PUT',
      body: JSON.stringify(payload),
    });
  },

  publishRoster(weekStart?: string): Promise<{
    publishedShifts: number;
    skippedPastShifts?: number;
    coverageWarnings?: string[];
  }> {
    const qs = weekStart ? `?weekStart=${encodeURIComponent(weekStart)}` : '';
    return fetchApi<{
      publishedShifts: number;
      skippedPastShifts?: number;
      coverageWarnings?: string[];
    }>(`/admin/roster/publish${qs}`, {
      method: 'POST',
    });
  },

  suggestAiRoster(weekStart?: string, autoApply = false): Promise<AiRosterSuggestionDto> {
    const params = new URLSearchParams();
    if (weekStart) params.set('weekStart', weekStart);
    params.set('autoApply', String(autoApply));
    return fetchApi<AiRosterSuggestionDto>(`/admin/roster/ai-suggest?${params.toString()}`, {
      method: 'POST',
    });
  },

  approveLeave(leaveId: string): Promise<AdminLeaveDto> {
    return fetchApi<AdminLeaveDto>(`/admin/leaves/${leaveId}/approve`, { method: 'PATCH' });
  },

  rejectLeave(leaveId: string): Promise<AdminLeaveDto> {
    return fetchApi<AdminLeaveDto>(`/admin/leaves/${leaveId}/reject`, { method: 'PATCH' });
  },

  approveShiftSwap(swapId: string): Promise<ShiftSwapAdminDto> {
    return fetchApi<ShiftSwapAdminDto>(`/admin/roster/shift-swaps/${swapId}/approve`, {
      method: 'PATCH',
    });
  },

  rejectShiftSwap(swapId: string): Promise<ShiftSwapAdminDto> {
    return fetchApi<ShiftSwapAdminDto>(`/admin/roster/shift-swaps/${swapId}/reject`, {
      method: 'PATCH',
    });
  },

  getOpenShifts(weekStart?: string): Promise<AdminOpenShiftDto[]> {
    const qs = weekStart ? `?weekStart=${encodeURIComponent(weekStart)}` : '';
    return fetchApi<AdminOpenShiftDto[]>(`/admin/roster/open-shifts${qs}`);
  },

  createOpenShift(payload: {
    dateKey: string;
    shiftType: string;
    role: string;
    title?: string;
    zone?: string;
    slotsTotal: number;
    note?: string;
  }): Promise<AdminOpenShiftDto> {
    return fetchApi<AdminOpenShiftDto>('/admin/roster/open-shifts', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  deleteOpenShift(openShiftId: string): Promise<void> {
    return fetchApi<void>(`/admin/roster/open-shifts/${openShiftId}`, {
      method: 'DELETE',
    });
  },

  getShiftRegistrations(weekStart?: string): Promise<AdminShiftRegistrationDto[]> {
    const qs = weekStart ? `?weekStart=${encodeURIComponent(weekStart)}` : '';
    return fetchApi<AdminShiftRegistrationDto[]>(`/admin/roster/shift-registrations${qs}`);
  },

  approveShiftRegistration(registrationId: string): Promise<AdminShiftRegistrationDto> {
    return fetchApi<AdminShiftRegistrationDto>(`/admin/roster/shift-registrations/${registrationId}/approve`, {
      method: 'PATCH',
    });
  },

  rejectShiftRegistration(registrationId: string): Promise<AdminShiftRegistrationDto> {
    return fetchApi<AdminShiftRegistrationDto>(`/admin/roster/shift-registrations/${registrationId}/reject`, {
      method: 'PATCH',
    });
  },

  // Payroll
  getPayroll(month?: string): Promise<AdminPayrollSummaryDto> {
    const qs = month ? `?month=${encodeURIComponent(month)}` : '';
    return fetchApi<AdminPayrollSummaryDto>(`/admin/payroll${qs}`);
  },

  generatePayroll(
    month: string,
    tipPoolVnd: number,
    idempotencyKey = generateIdempotencyKey()
  ): Promise<AdminPayrollSummaryDto> {
    return fetchApi<AdminPayrollSummaryDto>('/admin/payroll/generate', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({ month, tipPoolVnd, idempotencyKey }),
    });
  },

  approvePayroll(
    month: string,
    managerPin: string,
    note?: string
  ): Promise<AdminPayrollSummaryDto> {
    return fetchApi<AdminPayrollSummaryDto>('/admin/payroll/approve', {
      method: 'POST',
      body: JSON.stringify({ month, managerPin, note }),
    });
  },

  markPayrollPaid(month: string, note?: string): Promise<AdminPayrollSummaryDto> {
    return fetchApi<AdminPayrollSummaryDto>('/admin/payroll/mark-paid', {
      method: 'POST',
      body: JSON.stringify({ month, note }),
    });
  },

  adjustPayslip(
    payslipId: string,
    payload: { bonus: number; deductions: number; advanceAmount: number; note?: string }
  ): Promise<AdminPayrollSummaryDto> {
    return fetchApi<AdminPayrollSummaryDto>(`/admin/payroll/${payslipId}/adjust`, {
      method: 'PATCH',
      body: JSON.stringify(payload),
    });
  },

  getPayrollAdjustments(month?: string): Promise<PayrollAdjustmentItemDto[]> {
    const qs = month ? `?month=${encodeURIComponent(month)}` : '';
    return fetchApi<PayrollAdjustmentItemDto[]>(`/admin/payroll/adjustments${qs}`);
  },

  createPayrollAdjustment(payload: {
    staffId: string;
    workDate: string;
    category: PayrollAdjustmentCategory;
    amountVnd: number;
    reason: string;
  }): Promise<PayrollAdjustmentItemDto> {
    return fetchApi<PayrollAdjustmentItemDto>('/admin/payroll/adjustments', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  deletePayrollAdjustment(adjustmentId: string): Promise<void> {
    return fetchApi<void>(`/admin/payroll/adjustments/${adjustmentId}`, {
      method: 'DELETE',
    });
  },

  // Periodic Inventory Audits & PO Return Notes
  getRawAudits(): Promise<RawAuditDto[]> {
    return fetchApi<RawAuditDto[]>('/admin/inventory/audits');
  },

  getIngredientCountHistory(): Promise<IngredientCountHistorySession[]> {
    return fetchApi<IngredientCountHistorySession[]>('/admin/inventory/ingredient-count-history');
  },

  getPortionAdjustmentHistory(): Promise<PortionAdjustmentHistoryItem[]> {
    return fetchApi<PortionAdjustmentHistoryItem[]>('/admin/inventory/portion-adjustment-history');
  },

  createRawAudit(
    payload: {
      inventoryItemId: string;
      actualQuantity: number;
      discrepancyReport?: string;
    },
    idempotencyKey = generateIdempotencyKey()
  ): Promise<RawAuditDto> {
    return fetchApi<RawAuditDto>('/admin/inventory/audits', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({ ...payload, idempotencyKey }),
    });
  },

  approveRawAudit(auditId: string): Promise<RawAuditDto> {
    return fetchApi<RawAuditDto>(`/admin/inventory/audits/${auditId}/approve`, {
      method: 'PATCH',
    });
  },

  getPoReturnNotes(purchaseOrderId?: string): Promise<PoReturnNoteDto[]> {
    const qs = purchaseOrderId ? `?purchaseOrderId=${encodeURIComponent(purchaseOrderId)}` : '';
    return fetchApi<PoReturnNoteDto[]>(`/admin/inventory/po-returns${qs}`);
  },

  createPoReturnNote(
    payload: {
      purchaseOrderId: string;
      inventoryItemId: string;
      returnedQuantity: number;
      unitCostVnd: number;
      reason: string;
      evidenceImageUrl?: string;
    },
    idempotencyKey = generateIdempotencyKey()
  ): Promise<PoReturnNoteDto> {
    return fetchApi<PoReturnNoteDto>('/admin/inventory/po-returns', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({ ...payload, idempotencyKey }),
    });
  },
};
