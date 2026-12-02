import { create } from 'zustand';
import {
  AttendanceMethod,
  CashDrawerLog,
  CashPayoutEntry,
  CashierAttendanceEntry,
  CashierTable,
  CashierTableArea,
  DiscountRule,
  MergedTableSnapshot,
  PaymentMethodType,
  ShiftSettlementRecord,
  TableReservation,
} from '../types';
import { getStompClient } from '../lib/stomp';
import { fetchApi } from '../lib/api-client';
import {
  SSR_FALLBACK_DATE,
  formatIsoDate,
  formatShortDateVN,
  formatTimeHHMM,
  formatTimeHHMMSS,
  generateIdempotencyKey,
  getRealtimeShiftMeta,
  resolveReservationTargetDate,
} from '../lib/utils';

interface BackendReservationResponse {
  id: string;
  tableId: string | null;
  tableNumber: string | null;
  tableCapacity: number | null;
  tableStatus: 'VACANT' | 'SERVING' | 'BILLING' | 'CLEANING' | 'RESERVED' | null;
  qrCodeToken: string | null;
  zoneId: string | null;
  zoneName: string | null;
  customerName: string;
  customerPhone: string;
  guestCount: number;
  reservationTime: string;
  depositAmount: number;
  depositMethod: PaymentMethodType | null;
  status: 'PENDING' | 'CONFIRMED' | 'SEATED' | 'CANCELLED' | 'NO_SHOW';
  notes: string | null;
  depositAppliedBillId?: string | null;
}

interface BackendAvailableTableResponse {
  id: string;
  tableNumber: string;
  capacity: number;
  status: 'VACANT' | 'SERVING' | 'BILLING' | 'CLEANING' | 'RESERVED';
  zoneId: string | null;
  zoneName: string | null;
  qrCodeToken: string | null;
}

interface BackendMergedMemberTableInfo {
  tableId: string;
  tableNumber: string;
  capacity?: number | null;
  originalStatus?: string | null;
}

interface BackendTableResponse {
  id: string;
  tableNumber: string;
  capacity: number;
  status: string;
  currentOrderId?: string | null;
  zoneId?: string | null;
  zoneName?: string | null;
  occupiedAt?: string | null;
  mergedIntoTableId?: string | null;
  mergedIntoTableNumber?: string | null;
  mergedMemberTables?: BackendMergedMemberTableInfo[] | null;
}

interface BackendSettlementResponse {
  billId: string;
  billCode: string;
  orderId: string;
  tableId: string;
  tableNumber: string;
  settledTableIds: string[];
  subtotal: number;
  discountAmount: number;
  discountReason?: string | null;
  taxAmount: number;
  serviceCharge: number;
  finalAmount: number;
  depositDeducted: number;
  amountPaid: number;
  paymentMethod: string;
  tenderedAmount: number;
  changeAmount: number;
  idempotencyKey?: string | null;
  paidAt: string;
}

interface BackendCashPayoutResponse {
  id: string;
  shiftId: string;
  amount: number;
  note: string;
  createdByName: string;
  idempotencyKey?: string | null;
  createdAt: string;
}

interface BackendCashShiftResponse {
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
  status: string;
  verifiedBy?: string | null;
  verifiedByName?: string | null;
  notes?: string | null;
  payoutLogs?: BackendCashPayoutResponse[] | null;
}

interface BackendOrderItemResponse {
  id: string;
  dishId: string;
  dishNameSnapshot: string;
  portionId?: string | null;
  portionNameSnapshot?: string | null;
  quantity: number;
  unitPrice: number;
  status: string;
  notes?: string | null;
  allergyNote?: string | null;
  sourceTableId?: string | null;
}

interface BackendOrderResponse {
  id: string;
  tableId: string;
  orderCode?: string | null;
  status: string;
  totalAmount: number;
  customerNotes?: string | null;
  openedAt?: string | null;
  createdAt?: string | null;
  items: BackendOrderItemResponse[];
}

const UUID_V4_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

// Lưu idempotencyKey theo chữ ký thao tác để các lần retry (double-click hoặc thử lại sau lỗi mạng)
// luôn gửi lại đúng cùng 1 khóa cho Backend dedup (MF-3). Chỉ xóa khóa khi API thành công.
const pendingMergeSplitKeys = new Map<string, string>();
const pendingSettlementKeys = new Map<string, string>();
const inFlightSettlementTables = new Set<string>();

function buildMergeSplitSignature(op: 'MERGE' | 'SPLIT', primaryId: string, memberIds: string[]): string {
  return `${op}:${primaryId}:${[...memberIds].sort().join(',')}`;
}

function resolveStableOpKey(signature: string, explicitKey?: string): string {
  const trimmed = explicitKey?.trim();
  if (trimmed) {
    pendingMergeSplitKeys.set(signature, trimmed);
    return trimmed;
  }
  const existing = pendingMergeSplitKeys.get(signature);
  if (existing) {
    return existing;
  }
  const created = generateIdempotencyKey();
  pendingMergeSplitKeys.set(signature, created);
  return created;
}

function mapZoneNameToArea(zoneName?: string | null): CashierTableArea {
  if (!zoneName) return 'Sảnh Tầng 1';
  const lower = zoneName.toLowerCase();
  if (lower.includes('tầng 2') || lower.includes('vip')) return 'Tầng 2 VIP';
  if (lower.includes('sân vườn') || lower.includes('ngoài trời')) return 'Sân vườn';
  return 'Sảnh Tầng 1';
}

function mapBackendTableStatus(
  status?: string | null
): CashierTable['status'] {
  switch ((status || '').toUpperCase()) {
    case 'RESERVED':
      return 'RESERVED';
    case 'SERVING':
    case 'DINING':
    case 'OCCUPIED':
      return 'OCCUPIED';
    case 'BILLING':
    case 'LOCKED':
      return 'LOCKED';
    case 'CLEANING':
      return 'CLEANING';
    case 'VACANT':
    case 'IDLE':
    case 'FREE':
    default:
      return 'IDLE';
  }
}

function mapBackendItemStatus(
  status?: string | null
): 'WAITING' | 'READY' | 'SERVED' | 'REJECTED' {
  const normalized = (status || '').toUpperCase();
  if (normalized === 'REJECTED') return 'REJECTED';
  if (normalized === 'SERVED') return 'SERVED';
  if (normalized === 'READY') return 'READY';
  return 'WAITING';
}

function computeSeatedMinutes(openedAtIso?: string | null, nowMs: number = Date.now()): number {
  if (!openedAtIso) return 0;
  const parsed = new Date(openedAtIso).getTime();
  if (Number.isNaN(parsed)) return 0;
  return Math.max(1, Math.round((nowMs - parsed) / 60000));
}

function mapBackendReservationToFrontend(res: BackendReservationResponse): TableReservation {
  const dt = new Date(res.reservationTime);
  const isValidDate = !Number.isNaN(dt.getTime());
  if (!isValidDate) {
    console.warn('[POS] Backend trả về reservationTime không hợp lệ:', res.reservationTime);
  }
  const reservedTime = isValidDate ? formatTimeHHMM(dt) : '19:00';
  const reservedDate = isValidDate ? formatShortDateVN(dt) : formatShortDateVN(new Date());
  const mappedStatus: TableReservation['status'] =
    res.status === 'SEATED'
      ? 'CHECKED_IN'
      : res.status === 'CANCELLED' || res.status === 'NO_SHOW'
      ? 'CANCELLED'
      : 'CONFIRMED';

  return {
    id: res.id,
    customerName: res.customerName,
    phone: res.customerPhone,
    partySize: res.guestCount,
    reservedTime,
    reservedDate,
    area: mapZoneNameToArea(res.zoneName),
    tableId: res.tableId ?? '',
    tableLabel: res.tableNumber ?? 'Bàn đặt',
    depositAmount: Math.max(0, Math.round(Number(res.depositAmount) || 0)),
    depositMethod: res.depositMethod ?? 'VIETQR',
    note: res.notes ?? undefined,
    status: mappedStatus,
  };
}

function buildReservationInstantIso(shortDateVN: string, timeHHMM: string): string {
  const parts = shortDateVN.split('/').map(Number);
  const [hh, mm] = timeHHMM.split(':').map(Number);
  if (parts.length === 3 && parts.every((n) => Number.isFinite(n))) {
    const [d, m, y] = parts;
    const dt = new Date(
      y,
      m - 1,
      d,
      Number.isFinite(hh) ? hh : 19,
      Number.isFinite(mm) ? mm : 0,
      0
    );
    if (!Number.isNaN(dt.getTime())) {
      return dt.toISOString();
    }
  }
  return new Date(Date.now() + 30 * 60 * 1000).toISOString();
}

export const PRESET_DISCOUNTS: DiscountRule[] = [
  { id: 'd_none', code: 'NONE', label: 'Không giảm giá', type: 'FIXED', value: 0 },
  { id: 'd_vip10', code: 'VIP10', label: 'Thẻ thành viên VIP (-10%)', type: 'PERCENT', value: 10 },
  { id: 'd_lunch15', code: 'CA_SANG15', label: 'Ưu đãi Ca Sáng (-15%)', type: 'PERCENT', value: 15 },
  { id: 'd_voucher50k', code: 'GIAM50K', label: 'Voucher đối tác (-50.000 ₫)', type: 'FIXED', value: 50000 },
  { id: 'd_voucher100k', code: 'GIAM100K', label: 'Voucher tri ân (-100.000 ₫)', type: 'FIXED', value: 100000 },
];

const INITIAL_TABLES: CashierTable[] = [];

function mapBackendShiftToFrontend(
  remote: BackendCashShiftResponse,
  prevShift: ShiftSettlementRecord
): ShiftSettlementRecord {
  const startDate = remote.startTime ? new Date(remote.startTime) : new Date();
  const validStart = !Number.isNaN(startDate.getTime()) ? startDate : new Date();
  const meta = getRealtimeShiftMeta(validStart);

  const endDate = remote.endTime ? new Date(remote.endTime) : null;
  const settledAt =
    endDate && !Number.isNaN(endDate.getTime()) ? formatTimeHHMMSS(endDate) : undefined;

  const mappedPayouts: CashPayoutEntry[] = (remote.payoutLogs ?? []).map((p) => {
    const dt = p.createdAt ? new Date(p.createdAt) : new Date();
    const ts = !Number.isNaN(dt.getTime()) ? formatTimeHHMMSS(dt) : formatTimeHHMMSS(new Date());
    return {
      id: p.id,
      timestamp: ts,
      amount: Math.max(0, Math.round(Number(p.amount) || 0)),
      note: p.note,
      createdBy: p.createdByName || remote.cashierName || 'Thu ngân',
      idempotencyKey: p.idempotencyKey || p.id,
    };
  });

  const rawStatus = (remote.status || '').toUpperCase();
  const normalizedStatus: 'OPEN' | 'PENDING_APPROVAL' | 'SETTLED' =
    rawStatus === 'OPEN'
      ? 'OPEN'
      : rawStatus === 'PENDING_APPROVAL'
      ? 'PENDING_APPROVAL'
      : 'SETTLED';

  const notesList = remote.notes && remote.notes.trim().length > 0 ? [remote.notes.trim()] : [];

  return {
    ...prevShift,
    shiftId: remote.id,
    shiftName: meta.shiftName,
    startTime: meta.startTime,
    endTime: meta.endTime,
    nextShift: meta.nextShift,
    checkedInAt: formatTimeHHMM(validStart),
    cashierName: remote.cashierName || prevShift.cashierName || 'Thu ngân',
    openingCash: Math.max(0, Math.round(Number(remote.openingCash) || 0)),
    cashSales: Math.round(Number(remote.cashSales) || 0),
    depositCashCollected: Math.max(0, Math.round(Number(remote.depositCashCollected) || 0)),
    cashRefundsOrPayouts: Math.max(0, Math.round(Number(remote.cashRefundsOrPayouts) || 0)),
    bankTransferSales: Math.max(0, Math.round(Number(remote.bankTransferSales) || 0)),
    cardSales: Math.max(0, Math.round(Number(remote.cardSales) || 0)),
    qrAndCardSales: Math.max(0, Math.round(Number(remote.qrAndCardSales) || 0)),
    totalOrdersSettled: Math.max(0, Math.round(Number(remote.totalOrdersSettled) || 0)),
    totalRevenue: Math.round(Number(remote.totalRevenue) || 0),
    actualCountedCash:
      typeof remote.actualCountedCash === 'number'
        ? Math.max(0, Math.round(remote.actualCountedCash))
        : null,
    discrepancyReason: remote.discrepancyReason ?? '',
    status: normalizedStatus,
    settledAt,
    verifiedByName: remote.verifiedByName ?? null,
    payoutLogs: mappedPayouts,
    notes: notesList,
  };
}

function createInitialShift(now: Date = new Date()): ShiftSettlementRecord {
  const meta = getRealtimeShiftMeta(now);
  return {
    shiftId: `shift_${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, '0')}${String(
      now.getDate()
    ).padStart(2, '0')}`,
    shiftName: meta.shiftName,
    area: 'Sảnh Tầng 1',
    startTime: meta.startTime,
    endTime: meta.endTime,
    nextShift: meta.nextShift,
    checkedInAt: meta.checkedInAt,
    cashierName: 'Thu ngân',
    openingCash: 0,
    cashSales: 0,
    qrAndCardSales: 0,
    depositCashCollected: 0,
    cashRefundsOrPayouts: 0,
    actualCountedCash: null,
    discrepancyReason: '',
    status: 'OPEN',
    drawerOpenLogs: [],
    payoutLogs: [],
    bankTransferSales: 0,
    cardSales: 0,
    totalOrdersSettled: 0,
    totalRevenue: 0,
    notes: [],
  };
}

function parseMinutesOfDay(hhmm: string): number {
  const [h, m] = hhmm.split(':').map(Number);
  return (Number.isFinite(h) ? h : 0) * 60 + (Number.isFinite(m) ? m : 0);
}

function createInitialAttendance(
  shift: ShiftSettlementRecord,
  now: Date = new Date()
): { current: CashierAttendanceEntry; logs: CashierAttendanceEntry[] } {
  const todayStr = formatShortDateVN(now);
  const yesterday = formatShortDateVN(new Date(now.getTime() - 24 * 60 * 60 * 1000));
  const twoDaysAgo = formatShortDateVN(new Date(now.getTime() - 2 * 24 * 60 * 60 * 1000));
  const threeDaysAgo = formatShortDateVN(new Date(now.getTime() - 3 * 24 * 60 * 60 * 1000));

  const current: CashierAttendanceEntry = {
    id: `att_${shift.shiftId}`,
    staffId: 'cashier_minh_anh',
    staffName: shift.cashierName,
    shiftId: shift.shiftId,
    shiftName: shift.shiftName,
    date: todayStr,
    checkInTime: shift.checkedInAt,
    method: 'PIN',
    isLate: false,
    lateMinutes: 0,
    status: 'WORKING',
    breakMinutes: 0,
    note: 'Nhận két và kiểm đếm tiền đầu ca',
    idempotencyKey: 'init-att-today',
  };

  const history: CashierAttendanceEntry[] = [
    current,
    {
      id: 'att_hist_01',
      staffId: 'cashier_minh_anh',
      staffName: shift.cashierName,
      shiftId: 'shift_hist_01',
      shiftName: 'Ca chiều • Sảnh Tầng 1',
      date: yesterday,
      checkInTime: '13:54',
      checkOutTime: '18:05',
      method: 'FACE_SCAN',
      isLate: false,
      lateMinutes: 0,
      status: 'CHECKED_OUT',
      breakMinutes: 15,
      note: 'Đúng giờ, bàn giao két đủ',
    },
    {
      id: 'att_hist_02',
      staffId: 'cashier_minh_anh',
      staffName: shift.cashierName,
      shiftId: 'shift_hist_02',
      shiftName: 'Ca tối • Sảnh Tầng 1',
      date: twoDaysAgo,
      checkInTime: '18:06',
      checkOutTime: '22:08',
      method: 'PIN',
      isLate: true,
      lateMinutes: 6,
      status: 'CHECKED_OUT',
      breakMinutes: 0,
      note: 'Kẹt xe đầu ca tối',
    },
    {
      id: 'att_hist_03',
      staffId: 'cashier_minh_anh',
      staffName: shift.cashierName,
      shiftId: 'shift_hist_03',
      shiftName: 'Ca sáng • Sảnh Tầng 1',
      date: threeDaysAgo,
      checkInTime: '08:52',
      checkOutTime: '14:00',
      method: 'FACE_SCAN',
      isLate: false,
      lateMinutes: 0,
      status: 'CHECKED_OUT',
      breakMinutes: 20,
    },
  ];

  return { current, logs: history };
}

export function computeTableSubtotal(table: CashierTable): number {
  return table.items.reduce(
    (sum, item) => (item.status === 'REJECTED' ? sum : sum + item.qty * item.unitPrice),
    0
  );
}

/**
 * Tính VAT 8% SAU chiết khấu theo Thông tư 219/2013/TT-BTC và ràng buộc V3 chk_bills_math_balance.
 */
export function computeTableVat(table: CashierTable): number {
  const subtotal = computeTableSubtotal(table);
  const taxable = Math.max(0, subtotal - table.discountAmount);
  return Math.round(taxable * 0.08);
}

export function computeTablePayable(table: CashierTable): number {
  const subtotal = computeTableSubtotal(table);
  const taxable = Math.max(0, subtotal - table.discountAmount);
  const vat = Math.round(taxable * 0.08);
  const net = taxable + vat - table.depositAmount;
  return Math.max(0, net);
}

interface CreateReservationInput {
  customerName: string;
  phone: string;
  partySize: number;
  reservedTime: string;
  reservedDate: string;
  area: CashierTableArea;
  tableId: string;
  depositAmount: number;
  depositMethod: PaymentMethodType;
  note?: string;
  idempotencyKey?: string;
  allowLocalOnly?: boolean;
}

interface PosStoreState {
  tables: CashierTable[];
  reservations: TableReservation[];
  shift: ShiftSettlementRecord;
  currentAttendance: CashierAttendanceEntry;
  attendanceLogs: CashierAttendanceEntry[];
  selectedTableId: string | null;
  hasHydratedClock: boolean;
  isCashDrawerOpen: boolean;
  isConnected: boolean;
  isLoading: boolean;
  hasBackendTableUuids: boolean;
  syncError: string | null;
  lastSyncedAt: number | null;
  lastActionToast: string | null;
  lastPrintedReceipt: {
    receiptNo: string;
    tableLabel: string;
    printedAt: string;
    subtotal: number;
    vat: number;
    discount: number;
    deposit: number;
    totalPaid: number;
    method: PaymentMethodType;
    cashReceived: number;
    changeAmount: number;
    idempotencyKey: string;
    items: CashierTable['items'];
  } | null;

  // Navigation & Selection
  selectTable: (tableId: string | null) => void;
  clearToast: () => void;
  setToast: (message: string) => void;
  syncRealtimeClockSeed: () => void;

  // Realtime STOMP + REST Reconnect Sync (Rule 03)
  initializeWebSocket: () => void;
  syncWithBackend: () => Promise<void>;

  // UC1: Create Table Reservation + Check Table Availability + Collect Booking Deposit
  checkAvailableTables: (area: CashierTableArea | 'ALL', partySize: number) => CashierTable[];
  createReservation: (input: CreateReservationInput) => TableReservation | null;

  // UC2: Check-in Reserved Table
  checkInReservation: (reservationId: string, idempotencyKey?: string) => void;
  cancelReservation: (reservationId: string, idempotencyKey?: string) => void;

  // UC3: Merge 2+ tables (keeping merged tables active OCCUPIED) & Split/unmerge selected tables from merged group
  mergeTables: (sourceTableIds: string | string[], targetTableId: string, idempotencyKey?: string) => void;
  splitMergedTables: (masterTableId: string, memberTableIds: string[], idempotencyKey?: string) => void;

  // UC4: Process Counter Settlement & Payment (Lock Table, Apply Discount, ESC/POS, Cash Drawer)
  lockTableForSettlement: (tableId: string) => void;
  unlockTableState: (tableId: string) => void;
  applyDiscountRule: (tableId: string, rule: DiscountRule) => void;
  triggerCashDrawerOpening: (reason: string) => CashDrawerLog;
  closeCashDrawer: (reason?: string) => CashDrawerLog;
  toggleCashDrawer: (openReason?: string) => CashDrawerLog;
  printReceiptEscPos: (
    tableId: string,
    method: PaymentMethodType,
    cashReceived?: number
  ) => void;
  processCounterSettlement: (params: {
    tableId: string;
    method: PaymentMethodType;
    cashReceived: number;
    printEscPos: boolean;
    openCashDrawer: boolean;
    idempotencyKey?: string;
    managerApprovalToken?: string;
  }) => Promise<boolean>;
  markTableCleanDone: (tableId: string) => void;

  // UC5: Settle Cash & Balance Shift & Internal Payout Note
  recordInternalPayout: (amount: number, note: string) => CashPayoutEntry | null;
  settleShiftAndBalance: (actualCountedCash: number, discrepancyReason: string) => void;
  reopenShiftDemo: () => void;

  // UC6: Cashier Timekeeping (Chấm công vào ca / nghỉ ca / tan ca)
  clockInAttendance: (method: AttendanceMethod, pinCode?: string, note?: string) => boolean;
  toggleBreakAttendance: () => void;
  clockOutAttendance: (note?: string) => void;
}

const initialShiftSeed = createInitialShift(SSR_FALLBACK_DATE);
const initialAttendanceSeed = createInitialAttendance(initialShiftSeed, SSR_FALLBACK_DATE);

export const usePosStore = create<PosStoreState>((set, get) => ({
  tables: INITIAL_TABLES,
  reservations: [],
  shift: initialShiftSeed,
  currentAttendance: initialAttendanceSeed.current,
  attendanceLogs: initialAttendanceSeed.logs,
  selectedTableId: null,
  hasHydratedClock: false,
  isCashDrawerOpen: false,
  isConnected: false,
  isLoading: false,
  hasBackendTableUuids: false,
  syncError: null,
  lastSyncedAt: null,
  lastActionToast: null,
  lastPrintedReceipt: null,

  selectTable: (tableId) => set({ selectedTableId: tableId }),
  clearToast: () => set({ lastActionToast: null }),
  setToast: (message) => set({ lastActionToast: message }),
  syncRealtimeClockSeed: () => {
    if (get().hasHydratedClock) return;
    const now = new Date();
    const liveShift = createInitialShift(now);
    const liveAttendance = createInitialAttendance(liveShift, now);
    set({
      shift: liveShift,
      currentAttendance: liveAttendance.current,
      attendanceLogs: liveAttendance.logs,
      hasHydratedClock: true,
    });
    void get().syncWithBackend();
  },

  syncWithBackend: async () => {
    set({ isLoading: true });
    try {
      const now = new Date();
      const nowMs = now.getTime();
      const todayIso = formatIsoDate(now);
      const todayShortVN = formatShortDateVN(now);
      const futureCheckTime = new Date(nowMs + 30 * 60 * 1000).toISOString();

      const [
        tablesResult,
        activeOrdersResult,
        remoteReservationsResult,
        availableTablesResult,
        currentShiftResult,
      ] = await Promise.allSettled([
        fetchApi<BackendTableResponse[]>('/tables'),
        fetchApi<BackendOrderResponse[]>('/orders/active'),
        fetchApi<BackendReservationResponse[]>(
          `/reservations?date=${encodeURIComponent(todayIso)}`
        ),
        fetchApi<BackendAvailableTableResponse[]>(
          `/reservations/available-tables?time=${encodeURIComponent(futureCheckTime)}&guestCount=1`
        ),
        fetchApi<BackendCashShiftResponse>('/pos/shifts/current'),
      ]);

      if (
        tablesResult.status === 'rejected' &&
        activeOrdersResult.status === 'rejected' &&
        remoteReservationsResult.status === 'rejected' &&
        availableTablesResult.status === 'rejected' &&
        currentShiftResult.status === 'rejected'
      ) {
        const reason =
          tablesResult.reason instanceof Error
            ? tablesResult.reason.message
            : remoteReservationsResult.reason instanceof Error
            ? remoteReservationsResult.reason.message
            : 'Không thể kết nối máy chủ POS';
        set({
          isLoading: false,
          syncError: `Chưa đồng bộ được với máy chủ (${reason}). Vui lòng kiểm tra kết nối Backend.`,
          lastActionToast: `Chưa đồng bộ được dữ liệu POS: ${reason}`,
        });
        return;
      }

      const nextReservations =
        remoteReservationsResult.status === 'fulfilled' &&
        Array.isArray(remoteReservationsResult.value)
          ? remoteReservationsResult.value.map(mapBackendReservationToFrontend)
          : get().reservations;

      const existingTablesById = new Map(get().tables.map((t) => [t.id, t]));
      const existingTablesByLabel = new Map(
        get().tables.map((t) => [t.label.trim().toLowerCase(), t])
      );

      // Map zoneName bổ trợ từ /reservations/available-tables nếu có
      const availZoneByLabel = new Map<string, { id: string; capacity: number; zoneName: string | null }>();
      if (
        availableTablesResult.status === 'fulfilled' &&
        Array.isArray(availableTablesResult.value)
      ) {
        for (const tb of availableTablesResult.value) {
          availZoneByLabel.set(tb.tableNumber.trim().toLowerCase(), {
            id: tb.id,
            capacity: tb.capacity,
            zoneName: tb.zoneName,
          });
        }
      }

      // Map active orders theo tableId
      const activeOrderByTableId = new Map<string, BackendOrderResponse>();
      if (
        activeOrdersResult.status === 'fulfilled' &&
        Array.isArray(activeOrdersResult.value)
      ) {
        for (const ord of activeOrdersResult.value) {
          if (ord.tableId && !activeOrderByTableId.has(ord.tableId)) {
            activeOrderByTableId.set(ord.tableId, ord);
          }
        }
      }

      let nextTables: CashierTable[] = [...get().tables];

      // 1. Xây dựng danh sách bàn thật từ GET /api/v1/tables (hoặc fallback từ available-tables)
      if (
        tablesResult.status === 'fulfilled' &&
        Array.isArray(tablesResult.value) &&
        tablesResult.value.length > 0
      ) {
        const sortedBackendTables = [...tablesResult.value].sort((a, b) =>
          a.tableNumber.localeCompare(b.tableNumber, 'vi', { numeric: true })
        );

        nextTables = sortedBackendTables.map((bt) => {
          const normalizedLabel = bt.tableNumber.trim().toLowerCase();
          const prev =
            existingTablesById.get(bt.id) ?? existingTablesByLabel.get(normalizedLabel);
          const availMeta = availZoneByLabel.get(normalizedLabel);
          const resolvedZoneName = bt.zoneName ?? availMeta?.zoneName ?? null;
          const area: CashierTableArea = resolvedZoneName
            ? mapZoneNameToArea(resolvedZoneName)
            : prev?.area ?? 'Sảnh Tầng 1';

          let mappedStatus = mapBackendTableStatus(bt.status);
          const activeOrder = activeOrderByTableId.get(bt.id);

          const orderItems = activeOrder
            ? (activeOrder.items ?? []).map((it) => {
                const noteParts = [
                  it.notes?.trim(),
                  it.allergyNote ? `Dị ứng: ${it.allergyNote.trim()}` : '',
                ].filter(Boolean);
                return {
                  id: it.id,
                  name: it.dishNameSnapshot || 'Món ăn',
                  qty: Math.max(1, Math.round(Number(it.quantity) || 1)),
                  unitPrice: Math.max(0, Math.round(Number(it.unitPrice) || 0)),
                  status: mapBackendItemStatus(it.status),
                  note: noteParts.length > 0 ? noteParts.join(' • ') : undefined,
                };
              })
            : prev?.items ?? [];

          const allergyNotes = activeOrder
            ? Array.from(
                new Set(
                  (activeOrder.items ?? [])
                    .map((it) => it.allergyNote?.trim())
                    .filter((n): n is string => Boolean(n))
                )
              )
            : [];

          const seatedMin = activeOrder
            ? computeSeatedMinutes(activeOrder.openedAt ?? activeOrder.createdAt ?? bt.occupiedAt, nowMs)
            : mappedStatus === 'OCCUPIED' || mappedStatus === 'LOCKED'
            ? computeSeatedMinutes(bt.occupiedAt, nowMs) || prev?.seatedMin || 1
            : 0;

          if (activeOrder && mappedStatus === 'IDLE') {
            mappedStatus = 'OCCUPIED';
          }
          if (mappedStatus === 'OCCUPIED' && seatedMin >= 45) {
            mappedStatus = 'OVERDUE';
          }

          return {
            id: bt.id,
            label: bt.tableNumber,
            seats: bt.capacity || prev?.seats || 4,
            area,
            status: prev?.status === 'LOCKED' ? 'LOCKED' : mappedStatus,
            guests:
              mappedStatus === 'IDLE' || mappedStatus === 'CLEANING'
                ? 0
                : prev?.guests && prev.guests > 0
                ? prev.guests
                : 0,
            seatedMin,
            staff:
              mappedStatus === 'IDLE'
                ? ''
                : prev?.staff || (activeOrder ? 'Phục vụ' : ''),
            depositAmount:
              remoteReservationsResult.status === 'fulfilled'
                ? 0
                : prev?.depositAmount ?? 0,
            discountAmount: prev?.discountAmount ?? 0,
            discountLabel: prev?.discountLabel,
            reservationId: prev?.reservationId,
            lockedBy: prev?.lockedBy,
            allergyAlert:
              allergyNotes.length > 0
                ? allergyNotes.join(' | ')
                : activeOrder
                ? undefined
                : prev?.allergyAlert,
            mergedIntoTableId:
              bt.mergedIntoTableId !== undefined
                ? bt.mergedIntoTableId ?? undefined
                : prev?.mergedIntoTableId,
            mergedIntoTableLabel:
              bt.mergedIntoTableNumber !== undefined
                ? bt.mergedIntoTableNumber ?? undefined
                : prev?.mergedIntoTableLabel,
            mergedMemberTables: prev?.mergedMemberTables,
            items: mappedStatus === 'IDLE' || mappedStatus === 'CLEANING' ? [] : orderItems,
          };
        });

        // Đồng bộ nhóm bàn đang gộp từ Backend (mergedIntoTableId / mergedMemberTables)
        const backendTablesById = new Map(sortedBackendTables.map((bt) => [bt.id, bt]));
        const unmergedTablesById = new Map(nextTables.map((t) => [t.id, t]));

        // Map các món đã được gộp thật trên Backend (có sourceTableId) theo (masterTableId -> sourceTableId -> items)
        const mergedItemsByMasterAndSource = new Map<string, Map<string, CashierTable['items']>>();
        for (const bt of sortedBackendTables) {
          const activeOrder = activeOrderByTableId.get(bt.id);
          if (!activeOrder?.items?.length) continue;
          const bySource = new Map<string, CashierTable['items']>();
          for (const it of activeOrder.items) {
            if (!it.sourceTableId) continue;
            const noteParts = [
              it.notes?.trim(),
              it.allergyNote ? `Dị ứng: ${it.allergyNote.trim()}` : '',
            ].filter(Boolean);
            const mappedItem = {
              id: it.id,
              name: it.dishNameSnapshot || 'Món ăn',
              qty: Math.max(1, Math.round(Number(it.quantity) || 1)),
              unitPrice: Math.max(0, Math.round(Number(it.unitPrice) || 0)),
              status: mapBackendItemStatus(it.status),
              note: noteParts.length > 0 ? noteParts.join(' • ') : undefined,
            };
            const list = bySource.get(it.sourceTableId) ?? [];
            list.push(mappedItem);
            bySource.set(it.sourceTableId, list);
          }
          if (bySource.size > 0) {
            mergedItemsByMasterAndSource.set(bt.id, bySource);
          }
        }

        nextTables = nextTables.map((t) => {
          const bt = backendTablesById.get(t.id);
          if (!bt) return t;

          // Nếu bàn này là bàn thành viên đang gộp vào bàn chính khác
          if (bt.mergedIntoTableId) {
            return {
              ...t,
              status: 'OCCUPIED',
              items: [],
              mergedIntoTableId: bt.mergedIntoTableId,
              mergedIntoTableLabel: bt.mergedIntoTableNumber ?? t.mergedIntoTableLabel,
              mergedMemberTables: undefined,
            };
          }

          // Nếu bàn này là bàn chính đang gộp các bàn thành viên từ Backend
          if (Array.isArray(bt.mergedMemberTables) && bt.mergedMemberTables.length > 0) {
            const combinedItems = t.items.map((it) => ({ ...it }));
            const memberSnapshots: MergedTableSnapshot[] = [];
            const masterSourceMap = mergedItemsByMasterAndSource.get(t.id);
            let extraGuests = 0;
            let extraDeposit = 0;

            for (const memberInfo of bt.mergedMemberTables) {
              const memberTable = unmergedTablesById.get(memberInfo.tableId);
              const prevSnap = (t.mergedMemberTables ?? []).find(
                (s) => s.tableId === memberInfo.tableId
              );
              const itemsFromBackendMaster = masterSourceMap?.get(memberInfo.tableId) ?? [];
              const hasRealBackendMergedItems = itemsFromBackendMaster.length > 0;

              const memberItems = hasRealBackendMergedItems
                ? itemsFromBackendMaster.map((it) => ({ ...it }))
                : memberTable?.items.length
                ? memberTable.items.map((it) => ({ ...it }))
                : prevSnap?.items.map((it) => ({ ...it })) ?? [];

              const origStatus = memberInfo.originalStatus
                ? mapBackendTableStatus(memberInfo.originalStatus)
                : prevSnap?.originalStatus ?? (memberItems.length > 0 ? 'OCCUPIED' : 'IDLE');

              const snap: MergedTableSnapshot = {
                tableId: memberInfo.tableId,
                label: memberInfo.tableNumber || memberTable?.label || 'Bàn gộp',
                originalStatus: origStatus,
                guests: memberTable?.guests || prevSnap?.guests || 0,
                seatedMin: memberTable?.seatedMin || prevSnap?.seatedMin || 0,
                staff: memberTable?.staff || prevSnap?.staff || '',
                depositAmount: memberTable?.depositAmount || prevSnap?.depositAmount || 0,
                discountAmount: memberTable?.discountAmount || prevSnap?.discountAmount || 0,
                discountLabel: memberTable?.discountLabel || prevSnap?.discountLabel,
                reservationId: memberTable?.reservationId || prevSnap?.reservationId,
                allergyAlert: memberTable?.allergyAlert || prevSnap?.allergyAlert,
                items: memberItems,
              };
              memberSnapshots.push(snap);
              extraGuests += snap.guests;
              extraDeposit += snap.depositAmount;

              // Nếu Backend đã chuyển món thành viên vào masterOrder (hasRealBackendMergedItems),
              // t.items đã chứa đủ món -> KHÔNG cộng trùng lần 2. Chỉ gộp thêm khi còn dữ liệu đơn lẻ cũ.
              if (!hasRealBackendMergedItems && memberTable?.items.length) {
                for (const srcItem of memberTable.items) {
                  const existingIdx = combinedItems.findIndex(
                    (it) =>
                      it.name === srcItem.name &&
                      it.unitPrice === srcItem.unitPrice &&
                      it.status === srcItem.status &&
                      (it.note ?? '') === (srcItem.note ?? '')
                  );
                  if (existingIdx >= 0) {
                    combinedItems[existingIdx] = {
                      ...combinedItems[existingIdx],
                      qty: combinedItems[existingIdx].qty + srcItem.qty,
                    };
                  } else {
                    combinedItems.push({ ...srcItem, id: `${srcItem.id}_m_${snap.tableId}` });
                  }
                }
              }
            }

            return {
              ...t,
              status: t.status === 'IDLE' ? 'OCCUPIED' : t.status,
              guests: t.guests + extraGuests,
              depositAmount: t.depositAmount + extraDeposit,
              items: combinedItems,
              mergedIntoTableId: undefined,
              mergedIntoTableLabel: undefined,
              mergedMemberTables: memberSnapshots,
            };
          }

          // Nếu Backend báo rõ bàn này không thuộc nhóm gộp nào (mergedIntoTableId == null và mergedMemberTables == null)
          if (bt.mergedIntoTableId === null && bt.mergedMemberTables === null) {
            return {
              ...t,
              mergedIntoTableId: undefined,
              mergedIntoTableLabel: undefined,
              mergedMemberTables: undefined,
            };
          }

          return t;
        });
      } else if (
        availableTablesResult.status === 'fulfilled' &&
        Array.isArray(availableTablesResult.value) &&
        availableTablesResult.value.length > 0
      ) {
        nextTables = availableTablesResult.value.map((tb) => {
          const prev =
            existingTablesById.get(tb.id) ??
            existingTablesByLabel.get(tb.tableNumber.trim().toLowerCase());
          return {
            id: tb.id,
            label: tb.tableNumber,
            seats: tb.capacity || 4,
            area: mapZoneNameToArea(tb.zoneName),
            status: mapBackendTableStatus(tb.status),
            guests: prev?.guests ?? 0,
            seatedMin: prev?.seatedMin ?? 0,
            staff: prev?.staff ?? '',
            depositAmount:
              remoteReservationsResult.status === 'fulfilled'
                ? 0
                : prev?.depositAmount ?? 0,
            discountAmount: prev?.discountAmount ?? 0,
            items: prev?.items ?? [],
          };
        });
      }

      // 2. Đồng bộ trạng thái các bàn đã đặt trước / đã check-in TRONG NGÀY HÔM NAY từ DB
      if (
        remoteReservationsResult.status === 'fulfilled' &&
        Array.isArray(remoteReservationsResult.value)
      ) {
        for (const rawRes of remoteReservationsResult.value) {
          const mappedRes = mapBackendReservationToFrontend(rawRes);
          if (mappedRes.reservedDate !== todayShortVN) {
            continue;
          }

          const existsInList = nextTables.some(
            (t) =>
              (rawRes.tableId && t.id === rawRes.tableId) ||
              (rawRes.tableNumber &&
                t.label.trim().toLowerCase() === rawRes.tableNumber.trim().toLowerCase())
          );

          if (!existsInList && rawRes.tableId && rawRes.tableNumber) {
            nextTables.push({
              id: rawRes.tableId,
              label: rawRes.tableNumber,
              seats: rawRes.tableCapacity ?? 4,
              area: mapZoneNameToArea(rawRes.zoneName),
              status: mappedRes.status === 'CONFIRMED' ? 'RESERVED' : 'OCCUPIED',
              guests: mappedRes.partySize,
              seatedMin: mappedRes.status === 'CHECKED_IN' ? 1 : 0,
              staff: 'Lễ tân / Thu ngân',
              depositAmount: mappedRes.depositAmount,
              discountAmount: 0,
              reservationId: mappedRes.id,
              items: [],
            });
            continue;
          }

          nextTables = nextTables.map((t) => {
            const isSameTable =
              (rawRes.tableId && t.id === rawRes.tableId) ||
              (rawRes.tableNumber &&
                t.label.trim().toLowerCase() === rawRes.tableNumber.trim().toLowerCase());
            if (!isSameTable) return t;

            const updatedTable: CashierTable = {
              ...t,
              id: rawRes.tableId ?? t.id,
              seats: rawRes.tableCapacity ?? t.seats,
              area: rawRes.zoneName ? mapZoneNameToArea(rawRes.zoneName) : t.area,
            };

            if (mappedRes.status === 'CONFIRMED') {
              // SF-4: Chỉ gắn cọc reservation CONFIRMED cho bàn đang RESERVED/IDLE chưa có đơn active
              // (tránh lệch số với BE vì PosSettlementService chỉ khấu trừ cọc của reservation SEATED)
              const hasActiveOrderOnTable =
                updatedTable.items.length > 0 ||
                updatedTable.status === 'OCCUPIED' ||
                updatedTable.status === 'OVERDUE' ||
                updatedTable.status === 'LOCKED';
              if (hasActiveOrderOnTable) {
                return updatedTable;
              }
              return {
                ...updatedTable,
                status: 'RESERVED',
                guests: mappedRes.partySize,
                depositAmount: mappedRes.depositAmount,
                reservationId: mappedRes.id,
                staff: updatedTable.staff || 'Lễ tân / Thu ngân',
              };
            }
            if (
              mappedRes.status === 'CHECKED_IN' &&
              !rawRes.depositAppliedBillId &&
              (rawRes.tableStatus === 'SERVING' || rawRes.tableStatus === 'BILLING')
            ) {
              return {
                ...updatedTable,
                status:
                  updatedTable.status === 'LOCKED'
                    ? 'LOCKED'
                    : updatedTable.status === 'OVERDUE'
                    ? 'OVERDUE'
                    : 'OCCUPIED',
                guests: mappedRes.partySize,
                depositAmount: mappedRes.depositAmount,
                reservationId: mappedRes.id,
              };
            }
            return updatedTable;
          });
        }
      }

      const nextShift =
        currentShiftResult.status === 'fulfilled' &&
        currentShiftResult.value &&
        typeof currentShiftResult.value === 'object' &&
        'id' in currentShiftResult.value &&
        currentShiftResult.value.id
          ? mapBackendShiftToFrontend(currentShiftResult.value, get().shift)
          : get().shift;

      const hasUuids = nextTables.some((t) => UUID_V4_REGEX.test(t.id));
      const partialError =
        tablesResult.status === 'rejected' && availableTablesResult.status === 'rejected'
          ? 'Chưa đồng bộ được danh sách bàn từ máy chủ.'
          : remoteReservationsResult.status === 'rejected'
          ? 'Chưa tải được danh sách đơn đặt bàn từ máy chủ.'
          : null;

      set({
        reservations: nextReservations,
        tables: nextTables,
        shift: nextShift,
        hasBackendTableUuids: hasUuids,
        syncError: partialError,
        isLoading: false,
        lastSyncedAt: Date.now(),
      });
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Lỗi kết nối máy chủ';
      set({
        isLoading: false,
        syncError: `Chưa đồng bộ được với máy chủ (${msg}).`,
        lastActionToast: `Chưa đồng bộ được với máy chủ: ${msg}`,
      });
    }
  },

  initializeWebSocket: () => {
    try {
      const client = getStompClient();

      client.onConnect = () => {
        set({ isConnected: true });
        // Luật thép Rule 03: Gọi REST API đồng bộ dữ liệu mới nhất khi kết nối / kết nối lại
        void get().syncWithBackend();

        client.subscribe('/topic/pos/tables', (message: { body: string }) => {
          try {
            const event = JSON.parse(message.body);
            const eventType = String(event.type ?? event.eventType ?? '').toUpperCase();

            if (eventType === 'TABLE_UPDATED' && event.table) {
              set((state) => ({
                tables: state.tables.map((t) =>
                  t.id === event.table.id ? { ...t, ...event.table } : t
                ),
                lastSyncedAt: Date.now(),
              }));
              return;
            }

            if (eventType === 'ORDER_ITEM_SERVED' && event.itemId) {
              set((state) => ({
                tables: state.tables.map((t) => ({
                  ...t,
                  items: t.items.map((it) =>
                    it.id === event.itemId ? { ...it, status: 'SERVED' } : it
                  ),
                })),
                lastSyncedAt: Date.now(),
              }));
              return;
            }

            // Xử lý PosTableEvent / TABLE_STATUS_UPDATED / ORDER_UPDATED / RESERVATION_*
            if (event.tableId || event.tableNumber) {
              const rawTableStatus = event.tableStatus ?? event.status;
              set((state) => ({
                tables: state.tables.map((t) => {
                  const match =
                    (event.tableId && t.id === event.tableId) ||
                    (event.tableNumber &&
                      t.label.trim().toLowerCase() === String(event.tableNumber).trim().toLowerCase());
                  if (!match) return t;
                  const mappedNextStatus = rawTableStatus
                    ? mapBackendTableStatus(rawTableStatus)
                    : t.status;
                  // Nếu chỉ là ORDER_UPDATED trên bàn đang LOCKED bởi thu ngân thì giữ nguyên LOCKED
                  const nextStatus =
                    eventType === 'ORDER_UPDATED' && t.status === 'LOCKED'
                      ? 'LOCKED'
                      : mappedNextStatus;
                  return {
                    ...t,
                    id: event.tableId ?? t.id,
                    status: nextStatus,
                    guests:
                      nextStatus === 'IDLE' || nextStatus === 'CLEANING'
                        ? 0
                        : typeof event.guestCount === 'number'
                        ? event.guestCount
                        : t.guests,
                    depositAmount:
                      nextStatus === 'IDLE' || nextStatus === 'CLEANING'
                        ? 0
                        : typeof event.depositAmount === 'number'
                        ? event.depositAmount
                        : t.depositAmount,
                    reservationId:
                      nextStatus === 'IDLE' || nextStatus === 'CLEANING'
                        ? undefined
                        : event.reservationId ?? t.reservationId,
                  };
                }),
                lastSyncedAt: Date.now(),
              }));

              // Chỉ gọi syncWithBackend khi có món mới (ORDER_UPDATED), gộp/tách bàn (TABLES_MERGED / TABLES_SPLIT),
              // chốt thanh toán bàn (TABLE_SETTLED) hoặc thay đổi danh sách đơn đặt bàn (RESERVATION_*)
              // Tránh refetch toàn bộ 4 endpoint mỗi khi lock/unlock/dọn bàn (TABLE_STATUS_CHANGED / TABLE_STATUS_UPDATED)
              if (
                eventType === 'ORDER_UPDATED' ||
                eventType === 'TABLES_MERGED' ||
                eventType === 'TABLES_SPLIT' ||
                eventType === 'TABLE_SETTLED' ||
                eventType.startsWith('RESERVATION_')
              ) {
                void get().syncWithBackend();
              }
            }
          } catch (err) {
            console.error('[POS STOMP] Lỗi đọc frame:', err);
          }
        });
      };

      client.onDisconnect = () => {
        set({ isConnected: false });
      };

      if (!client.active) {
        client.activate();
      }
    } catch {
      set({ isConnected: false });
    }
  },

  // UC1 <<include>> Check Table Availability
  checkAvailableTables: (area, partySize) => {
    const { tables } = get();
    return tables.filter((t) => {
      const matchArea = area === 'ALL' || t.area === area;
      const enoughSeats = t.seats >= partySize;
      const isFree = t.status === 'IDLE';
      return matchArea && enoughSeats && isFree;
    });
  },

  // UC1: Create Table Reservation + <<extend>> Collect Booking Deposit
  createReservation: (input) => {
    const idempotencyKey = input.idempotencyKey || generateIdempotencyKey();
    const { tables, reservations, shift } = get();
    const targetTable = tables.find((t) => t.id === input.tableId);
    const isUuidTable = UUID_V4_REGEX.test(input.tableId);

    if (!isUuidTable && !input.allowLocalOnly) {
      set({
        lastActionToast:
          'Chưa kết nối được máy chủ đặt bàn (chưa đồng bộ mã UUID của bàn) — chưa thể lưu đơn và chưa ghi tiền cọc.',
      });
      return null;
    }

    const depositInt = Math.max(0, Math.round(input.depositAmount));

    const now = new Date();
    const todayStr = formatShortDateVN(now);
    const resolvedDate =
      input.reservedDate === todayStr
        ? resolveReservationTargetDate(input.reservedTime, now).reservedDate
        : input.reservedDate;

    const tempId = isUuidTable ? generateIdempotencyKey() : `res_local_${Date.now()}`;
    const newReservation: TableReservation = {
      id: tempId,
      customerName: input.customerName.trim(),
      phone: input.phone.trim(),
      partySize: input.partySize,
      reservedTime: input.reservedTime,
      reservedDate: resolvedDate,
      area: input.area,
      tableId: input.tableId,
      tableLabel: targetTable?.label ?? 'Bàn đặt',
      depositAmount: depositInt,
      depositMethod: input.depositMethod,
      note: input.note?.trim(),
      status: 'CONFIRMED',
    };

    const prevTableSnapshot = targetTable ? { ...targetTable } : null;
    const prevShift: ShiftSettlementRecord = {
      ...shift,
      drawerOpenLogs: [...shift.drawerOpenLogs],
    };

    const nextDrawerLogs = [...shift.drawerOpenLogs];
    let nextDepositCash = shift.depositCashCollected;
    let nextQrSales = shift.qrAndCardSales;

    if (depositInt > 0) {
      if (input.depositMethod === 'CASH') {
        nextDepositCash += depositInt;
        nextDrawerLogs.unshift({
          id: `drw_${Date.now()}`,
          timestamp: new Date().toLocaleTimeString('vi-VN', { hour12: false }),
          reason: `Thu tiền cọc đặt bàn ${newReservation.tableLabel} (${newReservation.customerName})`,
          triggeredBy: shift.cashierName,
          idempotencyKey,
        });
      } else {
        nextQrSales += depositInt;
      }
    }

    set({
      reservations: [newReservation, ...reservations],
      tables: tables.map((t) =>
        t.id === input.tableId
          ? {
              ...t,
              status: 'RESERVED',
              guests: input.partySize,
              depositAmount: depositInt,
              reservationId: newReservation.id,
              staff: 'Lễ tân / Thu ngân',
            }
          : t
      ),
      shift: {
        ...shift,
        depositCashCollected: nextDepositCash,
        qrAndCardSales: nextQrSales,
        drawerOpenLogs: nextDrawerLogs,
      },
      selectedTableId: input.tableId,
      lastActionToast: isUuidTable
        ? `Đang gửi yêu cầu đặt bàn ${newReservation.tableLabel} lên máy chủ...`
        : `Đã tạo đặt bàn ${newReservation.tableLabel} lúc ${newReservation.reservedTime} (${newReservation.reservedDate}) cho ${newReservation.customerName}${
            depositInt > 0 ? ` (Đã thu cọc ${depositInt.toLocaleString('vi-VN')} ₫)` : ''
          }.`,
    });

    if (isUuidTable) {
      const payload = {
        tableId: input.tableId,
        customerName: newReservation.customerName,
        customerPhone: newReservation.phone,
        guestCount: newReservation.partySize,
        reservationTime: buildReservationInstantIso(resolvedDate, newReservation.reservedTime),
        depositAmount: depositInt,
        depositMethod: depositInt > 0 ? newReservation.depositMethod : null,
        notes: newReservation.note ?? null,
      };

      fetchApi<BackendReservationResponse>('/reservations', {
        method: 'POST',
        headers: { 'X-Idempotency-Key': idempotencyKey },
        body: JSON.stringify(payload),
      })
        .then((created) => {
          const synced = mapBackendReservationToFrontend(created);
          set((state) => ({
            reservations: state.reservations.map((r) => (r.id === tempId ? synced : r)),
            tables: state.tables.map((t) =>
              t.id === input.tableId ? { ...t, reservationId: synced.id } : t
            ),
            lastActionToast: `Đã tạo đặt bàn ${synced.tableLabel} lúc ${synced.reservedTime} (${synced.reservedDate}) cho ${synced.customerName}${
              depositInt > 0 ? ` (Đã thu cọc ${depositInt.toLocaleString('vi-VN')} ₫)` : ''
            }.`,
          }));
        })
        .catch((err) => {
          const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi tạo đặt bàn';
          set((state) => ({
            reservations: state.reservations.filter((r) => r.id !== tempId),
            tables: prevTableSnapshot
              ? state.tables.map((t) => (t.id === input.tableId ? prevTableSnapshot : t))
              : state.tables,
            shift: prevShift,
            lastActionToast: `Không thể tạo đặt bàn ${newReservation.tableLabel}: ${reason} (Đã hoàn tác tiền cọc & trạng thái bàn).`,
          }));
        });
    }

    return newReservation;
  },

  // UC2: Check-in Reserved Table
  checkInReservation: (reservationId, providedIdempotencyKey) => {
    const idempotencyKey = providedIdempotencyKey || generateIdempotencyKey();
    const { reservations, tables } = get();
    const res = reservations.find((r) => r.id === reservationId);
    if (!res) return;

    const prevReservation = { ...res };
    const prevTable = tables.find((t) => t.id === res.tableId);
    const prevTableSnapshot = prevTable ? { ...prevTable } : null;
    const isUuidReservation = UUID_V4_REGEX.test(reservationId) && UUID_V4_REGEX.test(res.tableId);

    set({
      reservations: reservations.map((r) =>
        r.id === reservationId ? { ...r, status: 'CHECKED_IN' } : r
      ),
      tables: tables.map((t) =>
        t.id === res.tableId
          ? {
              ...t,
              status: 'OCCUPIED',
              guests: res.partySize,
              seatedMin: 1,
              staff: t.staff || 'Lễ tân / Thu ngân',
              depositAmount: res.depositAmount,
            }
          : t
      ),
      selectedTableId: res.tableId,
      lastActionToast: isUuidReservation
        ? `Đang xác nhận Check-in ${res.tableLabel} với máy chủ...`
        : `Check-in thành công ${res.tableLabel} — Khách: ${res.customerName}. Tiền cọc đã gắn vào bill.`,
    });

    if (isUuidReservation) {
      fetchApi<BackendReservationResponse>(`/reservations/${reservationId}/check-in`, {
        method: 'POST',
        headers: { 'X-Idempotency-Key': idempotencyKey },
      })
        .then((checkedIn) => {
          const synced = mapBackendReservationToFrontend(checkedIn);
          set((state) => ({
            reservations: state.reservations.map((r) => (r.id === reservationId ? synced : r)),
            lastActionToast: `Check-in thành công ${res.tableLabel} — Khách: ${res.customerName}. Tiền cọc đã gắn vào bill.`,
          }));
        })
        .catch((err) => {
          const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi Check-in';
          set((state) => ({
            reservations: state.reservations.map((r) =>
              r.id === reservationId ? prevReservation : r
            ),
            tables: prevTableSnapshot
              ? state.tables.map((t) => (t.id === res.tableId ? prevTableSnapshot : t))
              : state.tables,
            lastActionToast: `Không thể Check-in ${res.tableLabel}: ${reason} (Đã hoàn tác trạng thái bàn).`,
          }));
        });
    }
  },

  cancelReservation: (reservationId, providedIdempotencyKey) => {
    const idempotencyKey = providedIdempotencyKey || generateIdempotencyKey();
    const { reservations, tables } = get();
    const res = reservations.find((r) => r.id === reservationId);
    if (!res) return;

    const prevReservation = { ...res };
    const prevTable = tables.find((t) => t.id === res.tableId);
    const prevTableSnapshot = prevTable ? { ...prevTable } : null;
    const isUuidReservation = UUID_V4_REGEX.test(reservationId) && UUID_V4_REGEX.test(res.tableId);

    set({
      reservations: reservations.map((r) =>
        r.id === reservationId ? { ...r, status: 'CANCELLED' } : r
      ),
      tables: tables.map((t) =>
        t.id === res.tableId
          ? {
              ...t,
              status: 'IDLE',
              guests: 0,
              depositAmount: 0,
              reservationId: undefined,
              staff: '',
            }
          : t
      ),
      lastActionToast: isUuidReservation
        ? `Đang gửi yêu cầu hủy đặt bàn ${res.tableLabel} lên máy chủ...`
        : `Đã hủy đặt bàn ${res.tableLabel} (${res.customerName}). Bàn đã mở trống trở lại.`,
    });

    if (isUuidReservation) {
      fetchApi<BackendReservationResponse>(`/reservations/${reservationId}/cancel`, {
        method: 'POST',
        headers: { 'X-Idempotency-Key': idempotencyKey },
      })
        .then((cancelled) => {
          const synced = mapBackendReservationToFrontend(cancelled);
          set((state) => ({
            reservations: state.reservations.map((r) => (r.id === reservationId ? synced : r)),
            lastActionToast: `Đã hủy đặt bàn ${res.tableLabel} (${res.customerName}). Bàn đã mở trống trở lại.`,
          }));
        })
        .catch((err) => {
          const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi hủy đặt bàn';
          set((state) => ({
            reservations: state.reservations.map((r) =>
              r.id === reservationId ? prevReservation : r
            ),
            tables: prevTableSnapshot
              ? state.tables.map((t) => (t.id === res.tableId ? prevTableSnapshot : t))
              : state.tables,
            lastActionToast: `Không thể hủy đặt bàn ${res.tableLabel}: ${reason} (Đã khôi phục trạng thái đặt bàn).`,
          }));
        });
    }
  },

  // UC3: Merge 2+ Tables (giữ trạng thái Đang phục vụ) & Split/Unmerge Tables from merged group
  mergeTables: (sourceTableIds, targetTableId, explicitIdempotencyKey) => {
    const { tables } = get();
    const normalizedIds = Array.from(
      new Set((Array.isArray(sourceTableIds) ? sourceTableIds : [sourceTableIds]).filter((id) => id !== targetTableId))
    );
    if (normalizedIds.length === 0) return;

    const target = tables.find((t) => t.id === targetTableId);
    if (
      !target ||
      target.mergedIntoTableId ||
      target.status === 'LOCKED' ||
      target.status === 'CLEANING' ||
      target.status === 'RESERVED'
    ) {
      return;
    }

    const sources = normalizedIds
      .map((id) => tables.find((t) => t.id === id))
      .filter(
        (src): src is CashierTable =>
          Boolean(src) &&
          !src!.mergedIntoTableId &&
          !(src!.mergedMemberTables && src!.mergedMemberTables.length > 0) &&
          (src!.status === 'OCCUPIED' || src!.status === 'OVERDUE' || src!.status === 'IDLE')
      );

    if (sources.length === 0) return;

    // MF-5: Không lặng lẽ bỏ qua API khi ID chưa phải UUID hợp lệ từ máy chủ
    const isUuidMerge =
      UUID_V4_REGEX.test(targetTableId) && sources.every((s) => UUID_V4_REGEX.test(s.id));
    if (!isUuidMerge) {
      set({
        lastActionToast: `Không thể gộp bàn vào ${target.label}: Mã bàn chưa được đồng bộ UUID hợp lệ từ máy chủ.`,
      });
      return;
    }

    // MF-6: Yêu cầu ít nhất 1 bàn trong nhóm có món hợp lệ (chống gộp bàn trống tạo đơn ma 0đ)
    const hasAnyBillableItem =
      target.items.some((it) => it.status !== 'REJECTED') ||
      sources.some((src) => src.items.some((it) => it.status !== 'REJECTED'));
    if (!hasAnyBillableItem) {
      set({
        lastActionToast:
          'Cần ít nhất 1 bàn có món đang phục vụ để thực hiện gộp bàn. Không thể gộp các bàn trống.',
      });
      return;
    }

    const opSignature = buildMergeSplitSignature(
      'MERGE',
      targetTableId,
      sources.map((s) => s.id)
    );
    const idempotencyKey = resolveStableOpKey(opSignature, explicitIdempotencyKey);

    const sourceIdSet = new Set(sources.map((s) => s.id));
    const mergedItems = target.items.map((it) => ({ ...it }));
    const newSnapshots: MergedTableSnapshot[] = [];
    let addedGuests = 0;
    let addedDeposit = 0;
    let addedDiscount = 0;

    for (const src of sources) {
      newSnapshots.push({
        tableId: src.id,
        label: src.label,
        originalStatus: src.status,
        guests: src.guests,
        seatedMin: src.seatedMin,
        staff: src.staff,
        depositAmount: src.depositAmount,
        discountAmount: src.discountAmount,
        discountLabel: src.discountLabel,
        reservationId: src.reservationId,
        allergyAlert: src.allergyAlert,
        items: src.items.map((it) => ({ ...it })),
      });

      addedGuests += src.guests;
      addedDeposit += src.depositAmount;
      addedDiscount += src.discountAmount;

      // Hợp nhất các món trùng tên, đơn giá, trạng thái & ghi chú; bảo toàn số nguyên VND
      for (const srcItem of src.items) {
        const existingIdx = mergedItems.findIndex(
          (it) =>
            it.name === srcItem.name &&
            it.unitPrice === srcItem.unitPrice &&
            it.status === srcItem.status &&
            (it.note ?? '') === (srcItem.note ?? '')
        );
        if (existingIdx >= 0) {
          mergedItems[existingIdx] = {
            ...mergedItems[existingIdx],
            qty: mergedItems[existingIdx].qty + srcItem.qty,
          };
        } else {
          mergedItems.push({ ...srcItem, id: `${srcItem.id}_m_${src.id}` });
        }
      }
    }

    const allMergedSnapshots = [...(target.mergedMemberTables ?? []), ...newSnapshots];
    const mergedLabels = sources.map((s) => s.label).join(', ');

    // Lưu snapshot riêng các bàn bị ảnh hưởng để rollback an toàn nếu Backend từ chối
    const prevAffectedById = new Map<string, CashierTable>();
    prevAffectedById.set(target.id, {
      ...target,
      items: target.items.map((it) => ({ ...it })),
      mergedMemberTables: target.mergedMemberTables
        ? target.mergedMemberTables.map((m) => ({ ...m, items: m.items.map((it) => ({ ...it })) }))
        : undefined,
    });
    for (const src of sources) {
      prevAffectedById.set(src.id, {
        ...src,
        items: src.items.map((it) => ({ ...it })),
      });
    }

    set({
      tables: tables.map((t) => {
        if (t.id === targetTableId) {
          return {
            ...t,
            status: t.status === 'IDLE' ? 'OCCUPIED' : t.status,
            guests: t.guests + addedGuests,
            depositAmount: t.depositAmount + addedDeposit,
            discountAmount: t.discountAmount + addedDiscount,
            items: mergedItems,
            splits: undefined,
            mergedMemberTables: allMergedSnapshots,
          };
        }
        if (sourceIdSet.has(t.id)) {
          return {
            ...t,
            status: 'OCCUPIED',
            seatedMin: t.seatedMin || target.seatedMin || 1,
            staff: t.staff || target.staff,
            depositAmount: 0,
            discountAmount: 0,
            discountLabel: undefined,
            lockedBy: undefined,
            items: [],
            splits: undefined,
            mergedIntoTableId: targetTableId,
            mergedIntoTableLabel: target.label,
          };
        }
        return t;
      }),
      selectedTableId: targetTableId,
      lastActionToast: `Đã gộp ${mergedLabels} vào ${target.label}. Các bàn gộp vẫn giữ trạng thái Đang phục vụ.`,
    });

    fetchApi('/pos/invoices/merge', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        sourceTableIds: sources.map((s) => s.id),
        targetTableId,
        idempotencyKey,
      }),
    })
      .then(() => {
        pendingMergeSplitKeys.delete(opSignature);
      })
      .catch((err) => {
        const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi gộp bàn';
        set((state) => ({
          tables: state.tables.map((t) => prevAffectedById.get(t.id) ?? t),
          lastActionToast: `Không thể gộp bàn vào ${target.label}: ${reason} (Đã hoàn tác trạng thái các bàn).`,
        }));
      });
  },

  splitMergedTables: (masterTableId, memberTableIds, explicitIdempotencyKey) => {
    const { tables } = get();
    const directTable = tables.find((t) => t.id === masterTableId);
    if (!directTable) return;

    const resolvedMasterId = directTable.mergedIntoTableId ?? directTable.id;
    const master = tables.find((t) => t.id === resolvedMasterId);
    if (!master || !master.mergedMemberTables || master.mergedMemberTables.length === 0) return;

    const splitIdSet = new Set(memberTableIds);
    const toDetach = master.mergedMemberTables.filter((snap) => splitIdSet.has(snap.tableId));
    const remainingSnapshots = master.mergedMemberTables.filter(
      (snap) => !splitIdSet.has(snap.tableId)
    );
    if (toDetach.length === 0) return;

    // MF-5: Không lặng lẽ bỏ qua API khi ID chưa phải UUID hợp lệ từ máy chủ
    const isUuidSplit =
      UUID_V4_REGEX.test(master.id) && toDetach.every((s) => UUID_V4_REGEX.test(s.tableId));
    if (!isUuidSplit) {
      set({
        lastActionToast: `Không thể tách bàn khỏi ${master.label}: Mã bàn chưa được đồng bộ UUID hợp lệ từ máy chủ.`,
      });
      return;
    }

    const opSignature = buildMergeSplitSignature(
      'SPLIT',
      master.id,
      toDetach.map((s) => s.tableId)
    );
    const idempotencyKey = resolveStableOpKey(opSignature, explicitIdempotencyKey);

    // Lưu snapshot các bàn bị ảnh hưởng để rollback nếu Backend báo lỗi
    const prevAffectedById = new Map<string, CashierTable>();
    prevAffectedById.set(master.id, {
      ...master,
      items: master.items.map((it) => ({ ...it })),
      mergedMemberTables: master.mergedMemberTables.map((m) => ({
        ...m,
        items: m.items.map((it) => ({ ...it })),
      })),
    });
    for (const snap of toDetach) {
      const memberTable = tables.find((t) => t.id === snap.tableId);
      if (memberTable) {
        prevAffectedById.set(memberTable.id, {
          ...memberTable,
          items: memberTable.items.map((it) => ({ ...it })),
        });
      }
    }

    const snapshotByTableId = new Map(toDetach.map((snap) => [snap.tableId, snap]));
    const remainingMasterItems = master.items.map((it) => ({ ...it }));
    let detachedGuests = 0;
    let detachedDeposit = 0;
    let detachedDiscount = 0;

    for (const snap of toDetach) {
      detachedGuests += snap.guests;
      detachedDeposit += snap.depositAmount;
      detachedDiscount += snap.discountAmount;

      for (const origItem of snap.items) {
        let qtyLeftToSubtract = origItem.qty;
        for (let idx = remainingMasterItems.length - 1; idx >= 0 && qtyLeftToSubtract > 0; idx--) {
          const cur = remainingMasterItems[idx];
          if (
            cur.name === origItem.name &&
            cur.unitPrice === origItem.unitPrice &&
            cur.status === origItem.status &&
            (cur.note ?? '') === (origItem.note ?? '')
          ) {
            const take = Math.min(cur.qty, qtyLeftToSubtract);
            cur.qty -= take;
            qtyLeftToSubtract -= take;
            if (cur.qty <= 0) {
              remainingMasterItems.splice(idx, 1);
            }
          }
        }
      }
    }

    const detachedLabels = toDetach.map((s) => s.label).join(', ');
    const nextMasterDiscount = Math.max(0, master.discountAmount - detachedDiscount);

    set({
      tables: tables.map((t) => {
        if (t.id === master.id) {
          return {
            ...t,
            guests: Math.max(0, master.guests - detachedGuests),
            depositAmount: Math.max(0, master.depositAmount - detachedDeposit),
            discountAmount: nextMasterDiscount,
            discountLabel: nextMasterDiscount > 0 ? master.discountLabel : undefined,
            items: remainingMasterItems,
            splits: undefined,
            mergedMemberTables: remainingSnapshots.length > 0 ? remainingSnapshots : undefined,
          };
        }
        const snap = snapshotByTableId.get(t.id);
        if (snap) {
          return {
            ...t,
            status: snap.originalStatus,
            guests: snap.guests,
            seatedMin: snap.seatedMin,
            staff: snap.staff,
            depositAmount: snap.depositAmount,
            discountAmount: snap.discountAmount,
            discountLabel: snap.discountLabel,
            reservationId: snap.reservationId,
            allergyAlert: snap.allergyAlert,
            items: snap.items.map((it) => ({ ...it })),
            splits: undefined,
            mergedIntoTableId: undefined,
            mergedIntoTableLabel: undefined,
          };
        }
        return t;
      }),
      selectedTableId: toDetach.length === 1 ? toDetach[0].tableId : master.id,
      lastActionToast: `Đã tách ${detachedLabels} ra khỏi nhóm ${master.label}.`,
    });

    fetchApi('/pos/tables/split', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        masterTableId: master.id,
        memberTableIds: toDetach.map((s) => s.tableId),
        idempotencyKey,
      }),
    })
      .then(() => {
        pendingMergeSplitKeys.delete(opSignature);
      })
      .catch((err) => {
        const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi tách bàn';
        set((state) => ({
          tables: state.tables.map((t) => prevAffectedById.get(t.id) ?? t),
          lastActionToast: `Không thể tách bàn khỏi ${master.label}: ${reason} (Đã hoàn tác nhóm bàn gộp).`,
        }));
      });
  },

  // UC4 <<include>> Lock Table State
  lockTableForSettlement: (tableId) => {
    const idempotencyKey = generateIdempotencyKey();
    const { tables, shift } = get();
    const target = tables.find((t) => t.id === tableId);
    if (!target || target.status === 'IDLE' || target.status === 'CLEANING') return;

    const prevTableSnapshot = { ...target };
    const isUuidTable = UUID_V4_REGEX.test(tableId);

    set({
      tables: tables.map((t) =>
        t.id === tableId
          ? {
              ...t,
              status: 'LOCKED',
              lockedBy: shift.cashierName,
            }
          : t
      ),
      lastActionToast: isUuidTable
        ? `Đang khóa trạng thái ${target.label} trên máy chủ...`
        : `Đã khóa trạng thái ${target.label} (Lock Table State) để quyết toán an toàn.`,
    });

    if (isUuidTable) {
      fetchApi(`/tables/${tableId}/status`, {
        method: 'PATCH',
        headers: { 'X-Idempotency-Key': idempotencyKey },
        body: JSON.stringify({ status: 'BILLING' }),
      })
        .then(() => {
          set({
            lastActionToast: `Đã khóa trạng thái ${target.label} (Lock Table State) để quyết toán an toàn.`,
          });
        })
        .catch((err) => {
          const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi khóa bàn';
          set((state) => ({
            tables: state.tables.map((t) => (t.id === tableId ? prevTableSnapshot : t)),
            lastActionToast: `Không thể khóa trạng thái ${target.label}: ${reason}. Vui lòng thử lại.`,
          }));
        });
    }
  },

  unlockTableState: (tableId) => {
    const idempotencyKey = generateIdempotencyKey();
    const { tables } = get();
    const target = tables.find((t) => t.id === tableId);
    if (!target || target.status !== 'LOCKED') return;

    const prevTableSnapshot = { ...target };
    const isUuidTable = UUID_V4_REGEX.test(tableId);

    set({
      tables: tables.map((t) =>
        t.id === tableId && t.status === 'LOCKED'
          ? {
              ...t,
              status: t.seatedMin >= 45 ? 'OVERDUE' : 'OCCUPIED',
              lockedBy: undefined,
            }
          : t
      ),
      lastActionToast: isUuidTable
        ? `Đang mở khóa trạng thái ${target.label} trên máy chủ...`
        : 'Đã mở khóa trạng thái bàn.',
    });

    if (isUuidTable) {
      fetchApi(`/tables/${tableId}/status`, {
        method: 'PATCH',
        headers: { 'X-Idempotency-Key': idempotencyKey },
        body: JSON.stringify({ status: 'SERVING' }),
      })
        .then(() => {
          set({
            lastActionToast: 'Đã mở khóa trạng thái bàn.',
          });
        })
        .catch((err) => {
          const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi mở khóa bàn';
          set((state) => ({
            tables: state.tables.map((t) => (t.id === tableId ? prevTableSnapshot : t)),
            lastActionToast: `Không thể mở khóa ${target.label}: ${reason}. Vui lòng thử lại.`,
          }));
        });
    }
  },

  // UC4 <<extend>> Apply Discount
  applyDiscountRule: (tableId, rule) => {
    const { tables } = get();
    const table = tables.find((t) => t.id === tableId);
    if (!table) return;

    const subtotal = computeTableSubtotal(table);
    let discountInt = 0;
    if (rule.type === 'PERCENT') {
      discountInt = Math.round((subtotal * rule.value) / 100);
    } else {
      discountInt = Math.min(subtotal, Math.round(rule.value));
    }

    set({
      tables: tables.map((t) =>
        t.id === tableId
          ? {
              ...t,
              discountAmount: discountInt,
              discountLabel: discountInt > 0 ? rule.label : undefined,
            }
          : t
      ),
      lastActionToast:
        discountInt > 0
          ? `Đã áp dụng "${rule.label}" (-${discountInt.toLocaleString('vi-VN')} ₫) cho ${table.label}.`
          : `Đã gỡ chiết khấu cho ${table.label}.`,
    });
  },

  // UC4 <<extend>> Trigger Cash Drawer Opening
  triggerCashDrawerOpening: (reason) => {
    const idempotencyKey = generateIdempotencyKey();
    const { shift } = get();
    const newLog: CashDrawerLog = {
      id: `drw_${Date.now()}`,
      timestamp: new Date().toLocaleTimeString('vi-VN', { hour12: false }),
      reason: reason.trim() || 'Mở ngăn kéo tiền tại quầy thu ngân',
      triggeredBy: shift.cashierName,
      idempotencyKey,
    };

    set({
      isCashDrawerOpen: true,
      shift: {
        ...shift,
        drawerOpenLogs: [newLog, ...shift.drawerOpenLogs],
      },
      lastActionToast: `Đã ghi nhận lệnh mở két tiền (mô phỏng/nhật ký quầy): "${newLog.reason}"`,
    });

    fetchApi('/pos/hardware/cash-drawer/open', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify(newLog),
    }).catch(() => {});

    return newLog;
  },

  closeCashDrawer: (reason = 'Đóng két tiền tại quầy thu ngân') => {
    const idempotencyKey = generateIdempotencyKey();
    const { shift } = get();
    const newLog: CashDrawerLog = {
      id: `drw_${Date.now()}`,
      timestamp: formatTimeHHMMSS(new Date()),
      reason: reason.trim() || 'Đóng két tiền tại quầy thu ngân',
      triggeredBy: shift.cashierName,
      idempotencyKey,
    };

    set({
      isCashDrawerOpen: false,
      shift: {
        ...shift,
        drawerOpenLogs: [newLog, ...shift.drawerOpenLogs],
      },
      lastActionToast: 'Đã xác nhận đóng két tiền thu ngân.',
    });

    fetchApi('/pos/hardware/cash-drawer/close', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify(newLog),
    }).catch(() => {});

    return newLog;
  },

  toggleCashDrawer: (openReason = 'Mở ngăn kéo tiền tại quầy thu ngân') => {
    if (get().isCashDrawerOpen) {
      return get().closeCashDrawer('Đóng két tiền tại quầy thu ngân');
    }
    return get().triggerCashDrawerOpening(openReason);
  },

  // UC4 <<extend>> Print Receipt via ESC/POS
  printReceiptEscPos: (tableId, method, cashReceived = 0) => {
    const idempotencyKey = generateIdempotencyKey();
    const { tables } = get();
    const table = tables.find((t) => t.id === tableId);
    if (!table) return;

    const subtotal = computeTableSubtotal(table);
    const vat = computeTableVat(table);
    const payable = computeTablePayable(table);
    const actualReceived = method === 'CASH' && cashReceived >= payable ? cashReceived : payable;
    const changeAmount = Math.max(0, actualReceived - payable);

    const receipt = {
      receiptNo: `HD-${new Date().getHours()}${new Date().getMinutes()}-${table.label.replace(/\s+/g, '')}`,
      tableLabel: table.label,
      printedAt: new Date().toLocaleString('vi-VN', { hour12: false }),
      subtotal,
      vat,
      discount: table.discountAmount,
      deposit: table.depositAmount,
      totalPaid: payable,
      method,
      cashReceived: actualReceived,
      changeAmount,
      idempotencyKey,
      items: [...table.items],
    };

    set({
      lastPrintedReceipt: receipt,
      lastActionToast: `Đã ghi nhận lệnh in phiếu ESC/POS 80mm (mô phỏng/nhật ký quầy) cho ${table.label} — Mã phiếu ${receipt.receiptNo}.`,
    });

    if (UUID_V4_REGEX.test(tableId)) {
      fetchApi('/pos/hardware/escpos/print', {
        method: 'POST',
        headers: { 'X-Idempotency-Key': idempotencyKey },
        body: JSON.stringify({
          receiptNo: receipt.receiptNo,
          tableLabel: receipt.tableLabel,
          idempotencyKey,
        }),
      }).catch(() => {});
    }
  },

  // UC4: Process Counter Settlement & Payment
  // MF-4 & MF-7: Giữ ổn định idempotencyKey theo bàn khi retry, chặn bấm đúp khi đang gửi request,
  // và CHỈ in hóa đơn / mở két tiền / chuyển bàn sang CLEANING SAU KHI máy chủ xác nhận PAID!
  processCounterSettlement: async ({
    tableId,
    method,
    cashReceived,
    printEscPos,
    openCashDrawer,
    idempotencyKey: explicitKey,
    managerApprovalToken,
  }) => {
    const { tables } = get();
    const table = tables.find((t) => t.id === tableId);
    if (!table) return false;

    const isUuidTable = UUID_V4_REGEX.test(tableId);
    if (!isUuidTable) {
      set({
        lastActionToast: `Không thể quyết toán ${table.label}: Mã bàn chưa được đồng bộ UUID hợp lệ từ máy chủ.`,
      });
      return false;
    }

    if (inFlightSettlementTables.has(tableId)) {
      return false;
    }

    const payable = computeTablePayable(table);
    const mergedMemberIdSet = new Set((table.mergedMemberTables ?? []).map((m) => m.tableId));
    const isCash = method === 'CASH';
    const isCard = method === 'CARD';
    const isQr = method === 'VIETQR';

    const resolvedKey =
      explicitKey?.trim() ||
      pendingSettlementKeys.get(tableId) ||
      generateIdempotencyKey();
    pendingSettlementKeys.set(tableId, resolvedKey);
    inFlightSettlementTables.add(tableId);

    set({
      lastActionToast: `Đang gửi yêu cầu quyết toán ${table.label} (${payable.toLocaleString('vi-VN')} ₫) lên máy chủ...`,
    });

    const normalizedCashReceived = isCash
      ? Math.max(0, Math.round(Number(cashReceived) || payable))
      : payable;

    const headers: Record<string, string> = {
      'X-Idempotency-Key': resolvedKey,
    };
    if (managerApprovalToken?.trim()) {
      headers['X-Manager-Approval-Token'] = managerApprovalToken.trim();
    }

    try {
      const settled = await fetchApi<BackendSettlementResponse>(`/pos/tables/${tableId}/settle`, {
        method: 'POST',
        headers,
        body: JSON.stringify({
          method,
          cashReceived: normalizedCashReceived,
          discountAmount: table.discountAmount,
          discountReason: table.discountLabel ?? null,
          managerApprovalToken: managerApprovalToken?.trim() || null,
          printEscPos,
          openCashDrawer,
          idempotencyKey: resolvedKey,
        }),
      });

      pendingSettlementKeys.delete(tableId);

      const settledAmountPaid = Number.isFinite(settled.amountPaid) ? settled.amountPaid : payable;
      const settledTableIdSet = new Set<string>([
        tableId,
        ...Array.from(mergedMemberIdSet),
        ...(Array.isArray(settled.settledTableIds) ? settled.settledTableIds : []),
      ]);

      const authoritativeReceipt = printEscPos
        ? {
            receiptNo: settled.billCode || `HD-${Date.now()}`,
            tableLabel: settled.tableNumber || table.label,
            printedAt: new Date(settled.paidAt || Date.now()).toLocaleString('vi-VN', {
              hour12: false,
            }),
            subtotal: settled.subtotal,
            vat: settled.taxAmount,
            discount: settled.discountAmount,
            deposit: settled.depositDeducted,
            totalPaid: settledAmountPaid,
            method,
            cashReceived: settled.tenderedAmount,
            changeAmount: settled.changeAmount,
            idempotencyKey: resolvedKey,
            items:
              Array.isArray(settled.items) && settled.items.length > 0
                ? settled.items.map((it) => ({
                    id: it.orderItemId,
                    name: it.dishName,
                    qty: it.quantity,
                    unitPrice: it.unitPrice,
                    status: 'SERVED' as const,
                  }))
                : [...table.items],
          }
        : null;

      set((state) => ({
        tables: state.tables.map((t) =>
          settledTableIdSet.has(t.id)
            ? {
                ...t,
                status: 'CLEANING',
                guests: 0,
                seatedMin: 0,
                depositAmount: 0,
                discountAmount: 0,
                discountLabel: undefined,
                lockedBy: undefined,
                splits: undefined,
                allergyAlert: undefined,
                mergedIntoTableId: undefined,
                mergedIntoTableLabel: undefined,
                mergedMemberTables: undefined,
                items: [],
              }
            : t
        ),
        shift: {
          ...state.shift,
          cashSales: isCash ? state.shift.cashSales + settledAmountPaid : state.shift.cashSales,
          qrAndCardSales: !isCash
            ? state.shift.qrAndCardSales + settledAmountPaid
            : state.shift.qrAndCardSales,
          bankTransferSales: isQr
            ? state.shift.bankTransferSales + settledAmountPaid
            : state.shift.bankTransferSales,
          cardSales: isCard ? state.shift.cardSales + settledAmountPaid : state.shift.cardSales,
          totalOrdersSettled: state.shift.totalOrdersSettled + 1,
          totalRevenue: state.shift.totalRevenue + settledAmountPaid,
        },
        lastPrintedReceipt: authoritativeReceipt ?? state.lastPrintedReceipt,
        lastActionToast: `Quyết toán thành công ${table.label} — Mã HĐ ${settled.billCode} (${settledAmountPaid.toLocaleString(
          'vi-VN'
        )} ₫). Bàn đã chuyển sang Cần dọn.`,
      }));

      // MF-7: CHỈ ghi nhận lệnh in hóa đơn / mở két SAU KHI thanh toán đã được BE xác nhận thành công
      if (authoritativeReceipt) {
        fetchApi('/pos/hardware/escpos/print', {
          method: 'POST',
          headers: { 'X-Idempotency-Key': generateIdempotencyKey() },
          body: JSON.stringify({
            receiptNo: authoritativeReceipt.receiptNo,
            tableLabel: authoritativeReceipt.tableLabel,
            idempotencyKey: resolvedKey,
          }),
        }).catch(() => {});
      }

      if (openCashDrawer || isCash) {
        get().triggerCashDrawerOpening(`Thanh toán hóa đơn ${table.label} (${method})`);
      }

      return true;
    } catch (err) {
      const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi quyết toán';
      set({
        lastActionToast: `Không thể quyết toán ${table.label}: ${reason} (Chưa in hóa đơn & chưa mở két).`,
      });
      return false;
    } finally {
      inFlightSettlementTables.delete(tableId);
    }
  },

  markTableCleanDone: (tableId) => {
    const idempotencyKey = generateIdempotencyKey();
    const { tables } = get();
    const table = tables.find((t) => t.id === tableId);
    if (!table) return;

    const prevTableSnapshot = { ...table };
    const isUuidTable = UUID_V4_REGEX.test(tableId);

    set({
      tables: tables.map((t) =>
        t.id === tableId
          ? { ...t, status: 'IDLE', staff: '', guests: 0, seatedMin: 0, items: [] }
          : t
      ),
      lastActionToast: isUuidTable
        ? `Đang xác nhận dọn xong ${table.label} với máy chủ...`
        : `${table.label} đã dọn xong và sẵn sàng đón khách mới.`,
    });

    if (isUuidTable) {
      fetchApi(`/tables/${tableId}/status`, {
        method: 'PATCH',
        headers: { 'X-Idempotency-Key': idempotencyKey },
        body: JSON.stringify({ status: 'VACANT' }),
      })
        .then(() => {
          set({
            lastActionToast: `${table.label} đã dọn xong và sẵn sàng đón khách mới.`,
          });
        })
        .catch((err) => {
          const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi cập nhật dọn bàn';
          set((state) => ({
            tables: state.tables.map((t) => (t.id === tableId ? prevTableSnapshot : t)),
            lastActionToast: `Không thể xác nhận dọn bàn ${table.label}: ${reason}. Vui lòng thử lại.`,
          }));
        });
    }
  },

  // UC5: Ghi nhận phiếu chi nội bộ có ghi chú & Settle Cash
  // SF-16: Chặn thao tác tiền tệ khi ca chưa đồng bộ được UUID thật từ máy chủ (không giả lập local-only)
  recordInternalPayout: (amount, note) => {
    const amountInt = Math.max(0, Math.round(amount));
    const trimmedNote = note.trim();
    if (amountInt <= 0 || !trimmedNote) {
      set({
        lastActionToast: 'Vui lòng nhập số tiền chi hợp lệ và ghi chú lý do chi nội bộ.',
      });
      return null;
    }

    const { shift } = get();
    const isUuidShift = UUID_V4_REGEX.test(shift.shiftId);
    if (!isUuidShift) {
      set({
        lastActionToast:
          'Không thể ghi nhận chi nội bộ: Ca thu ngân chưa được đồng bộ UUID từ máy chủ. Vui lòng mở ca mới hoặc tải lại.',
      });
      return null;
    }

    const idempotencyKey = generateIdempotencyKey();
    const prevShiftSnapshot: ShiftSettlementRecord = {
      ...shift,
      payoutLogs: [...shift.payoutLogs],
      drawerOpenLogs: [...shift.drawerOpenLogs],
    };
    const timestamp = formatTimeHHMMSS(new Date());

    const newPayout: CashPayoutEntry = {
      id: `pay_${Date.now()}`,
      timestamp,
      amount: amountInt,
      note: trimmedNote,
      createdBy: shift.cashierName,
      idempotencyKey,
    };

    const newDrawerLog: CashDrawerLog = {
      id: `drw_${Date.now()}`,
      timestamp,
      reason: `Chi nội bộ -${amountInt.toLocaleString('vi-VN')} ₫ (${trimmedNote})`,
      triggeredBy: shift.cashierName,
      idempotencyKey,
    };

    set({
      shift: {
        ...shift,
        cashRefundsOrPayouts: shift.cashRefundsOrPayouts + amountInt,
        payoutLogs: [newPayout, ...shift.payoutLogs],
        drawerOpenLogs: [newDrawerLog, ...shift.drawerOpenLogs],
      },
      lastActionToast: `Đang lưu phiếu chi nội bộ -${amountInt.toLocaleString('vi-VN')} ₫ lên máy chủ...`,
    });

    fetchApi<BackendCashShiftResponse>('/pos/shifts/payouts', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        shiftId: shift.shiftId,
        amount: amountInt,
        note: trimmedNote,
        idempotencyKey,
      }),
    })
      .then((updatedShift) => {
        set((state) => ({
          shift: mapBackendShiftToFrontend(updatedShift, state.shift),
          lastActionToast: `Đã ghi nhận chi nội bộ -${amountInt.toLocaleString(
            'vi-VN'
          )} ₫: "${trimmedNote}"`,
        }));
      })
      .catch((err) => {
        const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi lưu phiếu chi';
        set({
          shift: prevShiftSnapshot,
          lastActionToast: `Không thể ghi nhận phiếu chi nội bộ: ${reason} (Đã hoàn tác số liệu két).`,
        });
      });

    return newPayout;
  },

  // UC5: Settle Cash & Balance Shift
  // SF-16: Bắt buộc ca đã đồng bộ UUID từ máy chủ mới cho phép chốt ca
  settleShiftAndBalance: (actualCountedCash, discrepancyReason) => {
    const { shift } = get();
    const isUuidShift = UUID_V4_REGEX.test(shift.shiftId);
    if (!isUuidShift) {
      set({
        lastActionToast:
          'Không thể chốt ca thu ngân: Ca hiện tại chưa được đồng bộ UUID từ máy chủ. Vui lòng mở ca mới hoặc tải lại.',
      });
      return;
    }

    const idempotencyKey = generateIdempotencyKey();
    const prevShiftSnapshot: ShiftSettlementRecord = { ...shift };
    const countedInt = Math.max(0, Math.round(actualCountedCash));

    set({
      shift: {
        ...shift,
        actualCountedCash: countedInt,
        discrepancyReason: discrepancyReason.trim(),
        status: 'SETTLED',
        settledAt: new Date().toLocaleTimeString('vi-VN', { hour12: false }),
      },
      lastActionToast: `Đang gửi biên bản đối soát & chốt ca (${shift.shiftName}) lên máy chủ...`,
    });

    fetchApi<BackendCashShiftResponse>('/pos/shifts/settle', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        shiftId: shift.shiftId,
        actualCountedCash: countedInt,
        discrepancyReason: discrepancyReason.trim(),
        idempotencyKey,
      }),
    })
      .then((settledShift) => {
        const mapped = mapBackendShiftToFrontend(settledShift, prevShiftSnapshot);
        set({
          shift: mapped,
          lastActionToast:
            mapped.status === 'PENDING_APPROVAL'
              ? `Đã gửi biên bản chốt ca (${shift.shiftName}) — chờ Quản lý phê duyệt chênh lệch két.`
              : `Đã đối soát tiền mặt & chốt kết ca (${shift.shiftName}) thành công!`,
        });
      })
      .catch((err) => {
        const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi chốt ca';
        set({
          shift: prevShiftSnapshot,
          lastActionToast: `Không thể chốt ca thu ngân: ${reason} (Vui lòng kiểm tra lại và thử lại).`,
        });
      });
  },

  reopenShiftDemo: () => {
    const idempotencyKey = generateIdempotencyKey();
    const { shift } = get();
    const prevShiftSnapshot: ShiftSettlementRecord = { ...shift };

    set({
      lastActionToast: 'Đang mở ca thu ngân mới trên máy chủ...',
    });

    fetchApi<BackendCashShiftResponse>('/pos/shifts/open', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        openingCash: prevShiftSnapshot.actualCountedCash ?? 0,
        notes: 'Mở ca làm việc mới từ màn hình chốt ca POS',
        idempotencyKey,
      }),
    })
      .then((openedShift) => {
        set((state) => ({
          shift: mapBackendShiftToFrontend(openedShift, state.shift),
          lastActionToast: 'Đã mở ca thu ngân mới thành công!',
        }));
      })
      .catch((err) => {
        const reason = err instanceof Error ? err.message : 'Lỗi máy chủ khi mở ca mới';
        set({
          shift: prevShiftSnapshot,
          lastActionToast: `Không thể mở ca thu ngân mới: ${reason}.`,
        });
      });
  },

  // UC6: Cashier Timekeeping (Chấm công Thu ngân)
  clockInAttendance: (method, pinCode, note) => {
    if (method === 'PIN' && (!pinCode || pinCode.trim().length < 4)) {
      set({
        lastActionToast: 'Vui lòng nhập đủ mã PIN gồm ít nhất 4 chữ số để chấm công vào ca.',
      });
      return false;
    }

    const now = new Date();
    const idempotencyKey = generateIdempotencyKey();
    const checkInTime = formatTimeHHMM(now);
    const { shift, attendanceLogs } = get();
    const lateDiff = Math.max(
      0,
      parseMinutesOfDay(checkInTime) - parseMinutesOfDay(shift.startTime)
    );
    const isLate = lateDiff > 5 && lateDiff < 240;
    const lateMinutes = isLate ? lateDiff : 0;

    const entry: CashierAttendanceEntry = {
      id: `att_${Date.now()}`,
      staffId: 'cashier_minh_anh',
      staffName: shift.cashierName,
      shiftId: shift.shiftId,
      shiftName: shift.shiftName,
      date: formatShortDateVN(now),
      checkInTime,
      method,
      isLate,
      lateMinutes,
      status: 'WORKING',
      breakMinutes: 0,
      note: note?.trim() || undefined,
      idempotencyKey,
    };

    const filteredLogs = attendanceLogs.filter((l) => l.id !== entry.id);

    set({
      currentAttendance: entry,
      attendanceLogs: [entry, ...filteredLogs],
      shift: {
        ...shift,
        checkedInAt: checkInTime,
      },
      lastActionToast: `Chấm công vào ca thành công lúc ${checkInTime} (${
        method === 'FACE_SCAN' ? 'Quét khuôn mặt' : 'Mã PIN'
      }).`,
    });

    fetchApi('/pos/attendance/clock-in', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        staffId: entry.staffId,
        shiftId: entry.shiftId,
        method,
        checkInTime,
        note: entry.note,
        idempotencyKey,
      }),
    }).catch(() => {});

    return true;
  },

  toggleBreakAttendance: () => {
    const now = new Date();
    const { currentAttendance, attendanceLogs } = get();
    if (
      currentAttendance.status === 'NOT_CHECKED_IN' ||
      currentAttendance.status === 'CHECKED_OUT'
    ) {
      return;
    }

    const nowHHMM = formatTimeHHMM(now);
    const isResuming = currentAttendance.status === 'ON_BREAK';
    let addedBreakMin = 0;

    if (isResuming && currentAttendance.breakStartedAt) {
      const diff =
        parseMinutesOfDay(nowHHMM) - parseMinutesOfDay(currentAttendance.breakStartedAt);
      addedBreakMin = Math.max(1, diff);
    }

    const updated: CashierAttendanceEntry = {
      ...currentAttendance,
      status: isResuming ? 'WORKING' : 'ON_BREAK',
      breakStartedAt: isResuming ? undefined : nowHHMM,
      breakMinutes: currentAttendance.breakMinutes + addedBreakMin,
    };

    set({
      currentAttendance: updated,
      attendanceLogs: attendanceLogs.map((l) => (l.id === updated.id ? updated : l)),
      lastActionToast: isResuming
        ? `Đã chấm công quay lại làm việc lúc ${nowHHMM}.`
        : `Đã bắt đầu nghỉ giữa ca lúc ${nowHHMM}.`,
    });
  },

  clockOutAttendance: (note) => {
    const now = new Date();
    const idempotencyKey = generateIdempotencyKey();
    const checkOutTime = formatTimeHHMM(now);
    const { currentAttendance, attendanceLogs } = get();

    let extraBreak = 0;
    if (currentAttendance.status === 'ON_BREAK' && currentAttendance.breakStartedAt) {
      extraBreak = Math.max(
        1,
        parseMinutesOfDay(checkOutTime) - parseMinutesOfDay(currentAttendance.breakStartedAt)
      );
    }

    const updated: CashierAttendanceEntry = {
      ...currentAttendance,
      checkOutTime,
      status: 'CHECKED_OUT',
      breakStartedAt: undefined,
      breakMinutes: currentAttendance.breakMinutes + extraBreak,
      note: note?.trim() ? note.trim() : currentAttendance.note,
      idempotencyKey,
    };

    set({
      currentAttendance: updated,
      attendanceLogs: attendanceLogs.map((l) => (l.id === updated.id ? updated : l)),
      lastActionToast: `Đã chấm công tan ca (Check-out) lúc ${checkOutTime}.`,
    });

    fetchApi('/pos/attendance/clock-out', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        attendanceId: updated.id,
        shiftId: updated.shiftId,
        checkOutTime,
        breakMinutes: updated.breakMinutes,
        note: updated.note,
        idempotencyKey,
      }),
    }).catch(() => {});
  },
}));

