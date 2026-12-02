import { describe, it, expect, beforeEach, vi } from 'vitest';
import {
  PRESET_DISCOUNTS,
  computeTablePayable,
  computeTableSubtotal,
  computeTableVat,
  usePosStore,
} from '../usePosStore';
import { CashierTable } from '../../types';
import { resolveReservationTargetDate } from '../../lib/utils';
import * as apiClient from '../../lib/api-client';

const TEST_SEED_TABLES: CashierTable[] = [
  {
    id: 't1',
    label: 'Bàn 01',
    seats: 4,
    area: 'Sảnh Tầng 1',
    status: 'IDLE',
    guests: 0,
    seatedMin: 0,
    staff: '',
    depositAmount: 0,
    discountAmount: 0,
    items: [],
  },
  {
    id: 't2',
    label: 'Bàn 02',
    seats: 4,
    area: 'Sảnh Tầng 1',
    status: 'OCCUPIED',
    guests: 3,
    seatedMin: 34,
    staff: 'Lan',
    depositAmount: 0,
    discountAmount: 0,
    items: [
      { id: 'i_201', name: 'Phở Bò Tái Lăn Hà Nội', qty: 2, unitPrice: 95000, status: 'SERVED' },
      { id: 'i_202', name: 'Chả Cá Lã Vọng', qty: 1, unitPrice: 185000, status: 'SERVED' },
      { id: 'i_203', name: 'Trà Sen Tây Hồ', qty: 3, unitPrice: 45000, status: 'SERVED' },
    ],
  },
  {
    id: 't4',
    label: 'Bàn 04',
    seats: 6,
    area: 'Sảnh Tầng 1',
    status: 'OVERDUE',
    guests: 5,
    seatedMin: 52,
    staff: 'Lan',
    depositAmount: 200000,
    discountAmount: 0,
    allergyAlert: 'Khách dị ứng đậu phộng — ưu tiên kiểm tra bill & đối soát cọc',
    items: [
      { id: 'i_401', name: 'Nem Rán Phố Cổ', qty: 2, unitPrice: 85000, status: 'SERVED', note: 'Không đậu phộng' },
      { id: 'i_402', name: 'Gỏi Ngó Sen Tôm Thịt', qty: 1, unitPrice: 115000, status: 'SERVED', note: 'Không hành phi' },
      { id: 'i_403', name: 'Lẩu Riêu Cua Bắp Bò', qty: 1, unitPrice: 320000, status: 'SERVED' },
      { id: 'i_404', name: 'Bún Tươi & Rau Đồng Nội', qty: 2, unitPrice: 35000, status: 'SERVED' },
      { id: 'i_405', name: 'Nước Mơ Ngâm Lâu Năm', qty: 5, unitPrice: 45000, status: 'SERVED' },
    ],
  },
  {
    id: 't5',
    label: 'Bàn 05',
    seats: 6,
    area: 'Sảnh Tầng 1',
    status: 'IDLE',
    guests: 0,
    seatedMin: 0,
    staff: '',
    depositAmount: 0,
    discountAmount: 0,
    items: [],
  },
  {
    id: 't6',
    label: 'Bàn 06',
    seats: 4,
    area: 'Sảnh Tầng 1',
    status: 'OCCUPIED',
    guests: 4,
    seatedMin: 25,
    staff: 'Mai',
    depositAmount: 0,
    discountAmount: 0,
    items: [
      { id: 'i_601', name: 'Bún Chả Hàng Mành', qty: 2, unitPrice: 95000, status: 'SERVED' },
      { id: 'i_602', name: 'Bò Lúc Lắc Khoai Tây', qty: 1, unitPrice: 175000, status: 'READY' },
      { id: 'i_603', name: 'Chè Khúc Bạch Nhãn Lồng', qty: 4, unitPrice: 45000, status: 'WAITING' },
    ],
  },
  {
    id: 't8',
    label: 'Bàn 08',
    seats: 8,
    area: 'Tầng 2 VIP',
    status: 'IDLE',
    guests: 0,
    seatedMin: 0,
    staff: '',
    depositAmount: 0,
    discountAmount: 0,
    items: [],
  },
];

describe('usePosStore - Nghiệp vụ Thu ngân (5 Cashier Use Cases & Số nguyên VND)', () => {
  beforeEach(() => {
    usePosStore.setState({
      tables: TEST_SEED_TABLES.map((t) => ({
        ...t,
        items: t.items.map((it) => ({ ...it })),
      })),
      reservations: [],
      selectedTableId: null,
    });
  });
  it('quản lý selectedTableId khởi tạo là null, cho phép chọn bàn và gỡ chọn bàn', () => {
    // Khởi tạo ban đầu là null
    expect(usePosStore.getState().selectedTableId).toBeNull();

    // Chọn bàn t1
    usePosStore.getState().selectTable('t1');
    expect(usePosStore.getState().selectedTableId).toBe('t1');

    // Gỡ chọn bàn về null
    usePosStore.getState().selectTable(null);
    expect(usePosStore.getState().selectedTableId).toBeNull();
  });
  it('phải tính đúng tạm tính và tổng cần thu (kèm VAT 8% và trừ cọc VND số nguyên)', () => {
    const table4 = usePosStore.getState().tables.find((t) => t.id === 't4');
    expect(table4).toBeDefined();
    if (!table4) return;

    const subtotal = computeTableSubtotal(table4);
    const payable = computeTablePayable(table4);
    expect(Number.isInteger(subtotal)).toBe(true);
    expect(Number.isInteger(payable)).toBe(true);
    expect(subtotal).toBe(900000);
    // 900.000 + 8% VAT (72.000) - 200.000 cọc = 772.000 VND
    expect(payable).toBe(772000);
  });

  it('UC1 & UC2: phải khởi tạo không có đơn đặt bàn mock, chặn tạo đơn khi chưa đồng bộ UUID bàn, và tạo/check-in thành công', () => {
    const store = usePosStore.getState();
    expect(store.reservations).toHaveLength(0);
    const available = store.checkAvailableTables('Sảnh Tầng 1', 4);
    expect(available.some((t) => t.id === 't1')).toBe(true);
    expect(available.some((t) => t.id === 't5')).toBe(true);

    // Nếu bàn chưa có UUID (chưa sync với BE) và không bật allowLocalOnly thì phải từ chối, không ghi tiền cọc vào ca
    const initialDepositCash = store.shift.depositCashCollected;
    const blockedRes = store.createReservation({
      customerName: 'Phạm Hoàng Long',
      phone: '0912345678',
      partySize: 4,
      reservedTime: '19:00',
      reservedDate: '08/11/2026',
      area: 'Sảnh Tầng 1',
      tableId: 't1',
      depositAmount: 300000,
      depositMethod: 'CASH',
      note: 'Bàn gia đình',
    });
    expect(blockedRes).toBeNull();
    expect(usePosStore.getState().shift.depositCashCollected).toBe(initialDepositCash);
    expect(usePosStore.getState().tables.find((t) => t.id === 't1')?.status).toBe('IDLE');

    const newRes = store.createReservation({
      customerName: 'Phạm Hoàng Long',
      phone: '0912345678',
      partySize: 4,
      reservedTime: '19:00',
      reservedDate: '08/11/2026',
      area: 'Sảnh Tầng 1',
      tableId: 't1',
      depositAmount: 300000,
      depositMethod: 'CASH',
      note: 'Bàn gia đình',
      allowLocalOnly: true,
    });
    expect(newRes).not.toBeNull();
    if (!newRes) return;

    const table1Reserved = usePosStore.getState().tables.find((t) => t.id === 't1');
    expect(table1Reserved?.status).toBe('RESERVED');
    expect(table1Reserved?.depositAmount).toBe(300000);

    // Check-in bàn đặt (không tự chèn món mock vào bill)
    usePosStore.getState().checkInReservation(newRes.id);
    const table1Occupied = usePosStore.getState().tables.find((t) => t.id === 't1');
    expect(table1Occupied?.status).toBe('OCCUPIED');
    expect(table1Occupied?.depositAmount).toBe(300000);
    expect(table1Occupied?.items).toHaveLength(0);
  });

  it('UC3: phải gộp nhiều bàn qua API /pos/invoices/merge (giữ trạng thái Đang phục vụ) và tách qua /pos/tables/split chuẩn số nguyên VND', async () => {
    const t4Uuid = '44444444-4444-4444-8444-444444444444';
    const t6Uuid = '66666666-6666-4666-8666-666666666666';
    const t8Uuid = '88888888-8888-4888-8888-888888888888';

    usePosStore.setState({
      tables: [
        { ...TEST_SEED_TABLES.find((t) => t.id === 't4')!, id: t4Uuid, items: TEST_SEED_TABLES.find((t) => t.id === 't4')!.items.map((it) => ({ ...it })) },
        { ...TEST_SEED_TABLES.find((t) => t.id === 't6')!, id: t6Uuid, items: TEST_SEED_TABLES.find((t) => t.id === 't6')!.items.map((it) => ({ ...it })) },
        { ...TEST_SEED_TABLES.find((t) => t.id === 't8')!, id: t8Uuid, items: [] },
      ],
    });

    const spy = vi.spyOn(apiClient, 'fetchApi').mockResolvedValue([]);

    const store = usePosStore.getState();
    const t4Before = store.tables.find((t) => t.id === t4Uuid)!;
    const t6Before = store.tables.find((t) => t.id === t6Uuid)!;
    const t8Before = store.tables.find((t) => t.id === t8Uuid)!;
    const t4TotalBefore = computeTableSubtotal(t4Before);
    const t6TotalBefore = computeTableSubtotal(t6Before);
    const t4GuestsBefore = t4Before.guests;
    const t6GuestsBefore = t6Before.guests;

    // Gộp 3 bàn: t6 (OCCUPIED) + t8 (IDLE) vào t4 (OVERDUE)
    store.mergeTables([t6Uuid, t8Uuid], t4Uuid);
    await new Promise((r) => setTimeout(r, 15));

    expect(spy).toHaveBeenCalledWith(
      '/pos/invoices/merge',
      expect.objectContaining({
        method: 'POST',
        headers: expect.objectContaining({ 'X-Idempotency-Key': expect.any(String) }),
      })
    );

    const t4AfterMerge = usePosStore.getState().tables.find((t) => t.id === t4Uuid)!;
    const t6AfterMerge = usePosStore.getState().tables.find((t) => t.id === t6Uuid)!;
    const t8AfterMerge = usePosStore.getState().tables.find((t) => t.id === t8Uuid)!;

    // Các bàn được gộp vẫn giữ trạng thái Đang phục vụ (OCCUPIED)
    expect(t6AfterMerge.status).toBe('OCCUPIED');
    expect(t6AfterMerge.mergedIntoTableId).toBe(t4Uuid);
    expect(t8AfterMerge.status).toBe('OCCUPIED');
    expect(t8AfterMerge.mergedIntoTableId).toBe(t4Uuid);
    expect(t4AfterMerge.guests).toBe(t4GuestsBefore + t6GuestsBefore + t8Before.guests);
    expect(t4AfterMerge.mergedMemberTables).toHaveLength(2);
    expect(computeTableSubtotal(t4AfterMerge)).toBe(t4TotalBefore + t6TotalBefore);

    // Tách bàn t6 bị gộp nhầm ra khỏi nhóm t4
    usePosStore.getState().splitMergedTables(t4Uuid, [t6Uuid]);
    await new Promise((r) => setTimeout(r, 15));

    expect(spy).toHaveBeenCalledWith(
      '/pos/tables/split',
      expect.objectContaining({
        method: 'POST',
        headers: expect.objectContaining({ 'X-Idempotency-Key': expect.any(String) }),
      })
    );

    const t4AfterSplitOne = usePosStore.getState().tables.find((t) => t.id === t4Uuid)!;
    const t6AfterSplit = usePosStore.getState().tables.find((t) => t.id === t6Uuid)!;
    const t8StillMerged = usePosStore.getState().tables.find((t) => t.id === t8Uuid)!;

    expect(t6AfterSplit.status).toBe('OCCUPIED');
    expect(t6AfterSplit.guests).toBe(t6GuestsBefore);
    expect(t6AfterSplit.mergedIntoTableId).toBeUndefined();
    expect(computeTableSubtotal(t6AfterSplit)).toBe(t6TotalBefore);
    expect(computeTableSubtotal(t4AfterSplitOne)).toBe(t4TotalBefore);
    expect(t4AfterSplitOne.mergedMemberTables).toHaveLength(1);
    expect(t8StillMerged.status).toBe('OCCUPIED');

    // Tách nốt t8 ra khỏi nhóm (gọi từ id của chính t8)
    usePosStore.getState().splitMergedTables(t8Uuid, [t8Uuid]);
    await new Promise((r) => setTimeout(r, 15));

    const t4AfterSplitAll = usePosStore.getState().tables.find((t) => t.id === t4Uuid)!;
    const t8AfterSplit = usePosStore.getState().tables.find((t) => t.id === t8Uuid)!;
    expect(t8AfterSplit.status).toBe('IDLE');
    expect(t8AfterSplit.mergedIntoTableId).toBeUndefined();
    expect(t4AfterSplitAll.mergedMemberTables).toBeUndefined();
    expect(computeTableSubtotal(t4AfterSplitAll)).toBe(t4TotalBefore);

    spy.mockRestore();
  });

  it('UC_CASH_03: phải từ chối gộp/tách khi ID không phải UUID (không lặng lẽ bỏ qua API) và chặn gộp 2 bàn trống', () => {
    const spy = vi.spyOn(apiClient, 'fetchApi').mockResolvedValue([]);

    // 1. Non-UUID IDs -> từ chối với toast lỗi, không đột biến state local, không gọi API
    usePosStore.getState().mergeTables(['t6'], 't4');
    expect(spy).not.toHaveBeenCalled();
    expect(usePosStore.getState().tables.find((t) => t.id === 't4')?.mergedMemberTables).toBeUndefined();
    expect(usePosStore.getState().lastActionToast).toContain('chưa được đồng bộ UUID');

    // 2. Hai bàn trống đều có UUID hợp lệ nhưng 0 món -> chặn gộp (chống tạo order ma 0đ)
    const empty1 = '11111111-1111-4111-8111-111111111111';
    const empty2 = '22222222-2222-4222-8222-222222222222';
    usePosStore.setState({
      tables: [
        { ...TEST_SEED_TABLES[0], id: empty1, status: 'IDLE', items: [] },
        { ...TEST_SEED_TABLES[3], id: empty2, status: 'IDLE', items: [] },
      ],
    });
    usePosStore.getState().mergeTables([empty2], empty1);
    expect(spy).not.toHaveBeenCalled();
    expect(usePosStore.getState().tables.find((t) => t.id === empty1)?.mergedMemberTables).toBeUndefined();
    expect(usePosStore.getState().lastActionToast).toContain('Không thể gộp các bàn trống');

    spy.mockRestore();
  });

  it('UC4 & UC5: phải khóa bàn, áp dụng giảm giá, mở két và đối soát kết ca chuẩn xác qua API', async () => {
    const shiftUuid = '99999999-9999-4999-8999-999999999999';
    usePosStore.setState((state) => ({
      shift: { ...state.shift, shiftId: shiftUuid, status: 'OPEN', openingCash: 1000000, cashSales: 0, depositCashCollected: 0, cashRefundsOrPayouts: 0 },
    }));
    const spy = vi.spyOn(apiClient, 'fetchApi').mockImplementation(async (endpoint: string) => {
      if (endpoint === '/pos/shifts/settle') {
        return {
          id: shiftUuid,
          cashierId: '88888888-8888-4888-8888-888888888888',
          cashierName: 'Thu ngân',
          startTime: new Date().toISOString(),
          endTime: new Date().toISOString(),
          openingCash: 1000000,
          cashSales: 0,
          depositCashCollected: 0,
          cashRefundsOrPayouts: 0,
          expectedCashInDrawer: 1000000,
          bankTransferSales: 0,
          cardSales: 0,
          qrAndCardSales: 0,
          totalOrdersSettled: 0,
          totalRevenue: 0,
          actualCountedCash: 1000000,
          discrepancy: 0,
          discrepancyReason: 'Khớp két 100%',
          status: 'CLOSED',
          payoutLogs: [],
        };
      }
      return { acknowledged: true, simulated: true };
    });

    const store = usePosStore.getState();
    store.lockTableForSettlement('t2');
    expect(usePosStore.getState().tables.find((t) => t.id === 't2')?.status).toBe('LOCKED');

    // Áp dụng giảm giá VIP 10%
    store.applyDiscountRule('t2', PRESET_DISCOUNTS[1]);
    const t2Discounted = usePosStore.getState().tables.find((t) => t.id === 't2')!;
    expect(t2Discounted.discountAmount).toBe(Math.round(computeTableSubtotal(t2Discounted) * 0.1));

    // Mở két tiền
    const log = store.triggerCashDrawerOpening('Kiểm tra két ca tối');
    expect(log.idempotencyKey.length).toBeGreaterThan(8);

    // Đối soát kết ca
    const currentShift = usePosStore.getState().shift;
    const expectedCash =
      currentShift.openingCash +
      currentShift.cashSales +
      currentShift.depositCashCollected -
      currentShift.cashRefundsOrPayouts;
    store.settleShiftAndBalance(expectedCash, 'Khớp két 100%');
    await new Promise((r) => setTimeout(r, 15));

    expect(usePosStore.getState().shift.status).toBe('SETTLED');
    expect(usePosStore.getState().shift.actualCountedCash).toBe(expectedCash);
    spy.mockRestore();
  });

  it('UC6: phải chấm công nghỉ giữa ca, tan ca và chấm công vào ca mới bằng mã PIN', () => {
    const store = usePosStore.getState();

    // Bắt đầu nghỉ giữa ca và quay lại làm việc
    store.toggleBreakAttendance();
    expect(usePosStore.getState().currentAttendance.status).toBe('ON_BREAK');
    store.toggleBreakAttendance();
    expect(usePosStore.getState().currentAttendance.status).toBe('WORKING');

    // Tan ca
    store.clockOutAttendance('Hoàn tất bàn giao ca');
    expect(usePosStore.getState().currentAttendance.status).toBe('CHECKED_OUT');
    expect(usePosStore.getState().currentAttendance.checkOutTime).toBeDefined();

    // Mã PIN không đủ 4 chữ số bị từ chối
    const rejected = store.clockInAttendance('PIN', '12');
    expect(rejected).toBe(false);

    // Chấm công vào ca mới với PIN hợp lệ
    const accepted = store.clockInAttendance('PIN', '1234', 'Nhận ca mới');
    expect(accepted).toBe(true);
    expect(usePosStore.getState().currentAttendance.status).toBe('WORKING');
    expect(usePosStore.getState().attendanceLogs[0].note).toBe('Nhận ca mới');
  });

  it('Đặt bàn: nếu chọn giờ đã qua so với thời gian hiện tại thì tự động chuyển sang ngày hôm sau', () => {
    const baseNow = new Date(2026, 10, 13, 22, 40, 0); // 13/11/2026 22:40

    const pastSlot = resolveReservationTargetDate('19:00', baseNow);
    expect(pastSlot.isTomorrow).toBe(true);
    expect(pastSlot.reservedDate).toBe('14/11/2026');

    const midnightSlot = resolveReservationTargetDate('00:15', baseNow);
    expect(midnightSlot.isTomorrow).toBe(true);
    expect(midnightSlot.reservedDate).toBe('14/11/2026');

    const upcomingSlot = resolveReservationTargetDate('23:00', baseNow);
    expect(upcomingSlot.isTomorrow).toBe(false);
    expect(upcomingSlot.reservedDate).toBe('13/11/2026');
  });

  it('Chi nội bộ: phải chặn khi ca chưa có UUID (SF-16), bắt buộc có note, cộng dồn tiền chi số nguyên VND và lưu vào nhật ký', async () => {
    // 1. Khi shiftId chưa phải UUID -> phải từ chối, không cập nhật local giả lập (SF-16)
    usePosStore.setState((state) => ({
      shift: { ...state.shift, shiftId: 'shift_20261202', cashRefundsOrPayouts: 0, payoutLogs: [] },
    }));
    const spy = vi.spyOn(apiClient, 'fetchApi').mockResolvedValue({});
    const blockedNoUuid = usePosStore.getState().recordInternalPayout(50000, 'Mua đá');
    expect(blockedNoUuid).toBeNull();
    expect(spy).not.toHaveBeenCalled();
    expect(usePosStore.getState().lastActionToast).toContain('chưa được đồng bộ UUID');

    // 2. Gắn UUID thật -> kiểm tra bắt buộc có note và ghi nhận hợp lệ
    const shiftUuid = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';
    usePosStore.setState((state) => ({
      shift: { ...state.shift, shiftId: shiftUuid, status: 'OPEN', openingCash: 1000000, cashRefundsOrPayouts: 0, payoutLogs: [] },
    }));
    spy.mockResolvedValueOnce({
      id: shiftUuid,
      cashierId: '88888888-8888-4888-8888-888888888888',
      cashierName: 'Thu ngân',
      startTime: new Date().toISOString(),
      openingCash: 1000000,
      cashSales: 0,
      depositCashCollected: 0,
      cashRefundsOrPayouts: 75000,
      expectedCashInDrawer: 925000,
      bankTransferSales: 0,
      cardSales: 0,
      qrAndCardSales: 0,
      totalOrdersSettled: 0,
      totalRevenue: 0,
      status: 'OPEN',
      payoutLogs: [
        {
          id: 'p-75',
          shiftId: shiftUuid,
          amount: 75000,
          note: 'Mua đá viên & chanh tươi',
          createdByName: 'Thu ngân',
          createdAt: new Date().toISOString(),
        },
      ],
    });

    const store = usePosStore.getState();
    const prevPayouts = store.shift.cashRefundsOrPayouts;
    const prevCount = store.shift.payoutLogs.length;

    // Từ chối khi thiếu note
    const rejected = store.recordInternalPayout(50000, '   ');
    expect(rejected).toBeNull();

    // Ghi nhận hợp lệ
    const added = store.recordInternalPayout(75000, 'Mua đá viên & chanh tươi');
    expect(added).not.toBeNull();
    await new Promise((r) => setTimeout(r, 15));

    const updatedShift = usePosStore.getState().shift;
    expect(updatedShift.cashRefundsOrPayouts).toBe(prevPayouts + 75000);
    expect(updatedShift.payoutLogs.length).toBe(prevCount + 1);
    expect(updatedShift.payoutLogs[0].note).toBe('Mua đá viên & chanh tươi');
    expect(Number.isInteger(updatedShift.payoutLogs[0].amount)).toBe(true);
    spy.mockRestore();
  });

  it('két tiền chuyển trạng thái Mở két <-> Đóng két và mở ca mới qua /pos/shifts/open', async () => {
    const shiftUuid = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb';
    const nextShiftUuid = 'cccccccc-cccc-4ccc-8ccc-cccccccccccc';
    usePosStore.setState((state) => ({
      shift: { ...state.shift, shiftId: shiftUuid, status: 'OPEN', openingCash: 1000000 },
    }));

    const spy = vi.spyOn(apiClient, 'fetchApi').mockImplementation(async (endpoint: string) => {
      if (endpoint === '/pos/shifts/settle') {
        return {
          id: shiftUuid,
          cashierId: '88888888-8888-4888-8888-888888888888',
          cashierName: 'Thu ngân',
          startTime: new Date().toISOString(),
          endTime: new Date().toISOString(),
          openingCash: 1000000,
          cashSales: 0,
          depositCashCollected: 0,
          cashRefundsOrPayouts: 0,
          expectedCashInDrawer: 1000000,
          bankTransferSales: 0,
          cardSales: 0,
          qrAndCardSales: 0,
          totalOrdersSettled: 0,
          totalRevenue: 0,
          actualCountedCash: 1000000,
          discrepancy: 0,
          status: 'CLOSED',
          payoutLogs: [],
        };
      }
      if (endpoint === '/pos/shifts/open') {
        return {
          id: nextShiftUuid,
          cashierId: '88888888-8888-4888-8888-888888888888',
          cashierName: 'Thu ngân',
          startTime: new Date().toISOString(),
          openingCash: 1000000,
          cashSales: 0,
          depositCashCollected: 0,
          cashRefundsOrPayouts: 0,
          expectedCashInDrawer: 1000000,
          bankTransferSales: 0,
          cardSales: 0,
          qrAndCardSales: 0,
          totalOrdersSettled: 0,
          totalRevenue: 0,
          status: 'OPEN',
          payoutLogs: [],
        };
      }
      return { acknowledged: true, simulated: true };
    });

    const store = usePosStore.getState();
    if (usePosStore.getState().isCashDrawerOpen) {
      store.closeCashDrawer('Đóng két sau giao dịch trước đó');
    }
    const initialLogs = usePosStore.getState().shift.drawerOpenLogs.length;

    expect(usePosStore.getState().isCashDrawerOpen).toBe(false);
    store.toggleCashDrawer('Mở két kiểm tiền');
    expect(usePosStore.getState().isCashDrawerOpen).toBe(true);
    expect(usePosStore.getState().shift.drawerOpenLogs.length).toBe(initialLogs + 1);

    store.toggleCashDrawer('Mở két kiểm tiền');
    expect(usePosStore.getState().isCashDrawerOpen).toBe(false);
    expect(usePosStore.getState().shift.drawerOpenLogs.length).toBe(initialLogs + 2);

    store.settleShiftAndBalance(usePosStore.getState().shift.openingCash, 'Chốt ca');
    await new Promise((r) => setTimeout(r, 15));
    expect(usePosStore.getState().shift.status).toBe('SETTLED');

    store.reopenShiftDemo();
    await new Promise((r) => setTimeout(r, 15));
    expect(usePosStore.getState().shift.status).toBe('OPEN');
    expect(usePosStore.getState().shift.shiftId).toBe(nextShiftUuid);

    spy.mockRestore();
  });

  it('Sơ đồ bàn trực quan: syncWithBackend phải đồng bộ danh sách bàn thật từ /tables, gắn món từ /orders/active, giữ món REJECTED (không tính tiền), không suy đoán số khách/dị ứng sai', async () => {
    usePosStore.setState({ tables: [], reservations: [], hasBackendTableUuids: false });

    const table1Uuid = '11111111-1111-4111-8111-111111111111';
    const table4Uuid = '44444444-4444-4444-8444-444444444444';
    const opened50MinAgo = new Date(Date.now() - 50 * 60 * 1000).toISOString();

    const spy = vi.spyOn(apiClient, 'fetchApi').mockImplementation(async (endpoint: string) => {
      if (endpoint === '/tables') {
        return [
          {
            id: table1Uuid,
            tableNumber: 'Bàn 01',
            capacity: 4,
            status: 'VACANT',
            currentOrderId: null,
            zoneName: 'Tầng 1 - Sảnh Chính',
          },
          {
            id: table4Uuid,
            tableNumber: 'Bàn 04',
            capacity: 6,
            status: 'SERVING',
            currentOrderId: 'ord-04',
            zoneName: 'Tầng 2 - Phòng VIP',
            occupiedAt: opened50MinAgo,
          },
        ];
      }
      if (endpoint === '/orders/active') {
        return [
          {
            id: 'ord-04',
            tableId: table4Uuid,
            orderCode: 'ORD-004',
            status: 'PLACED',
            totalAmount: 275000,
            customerNotes: 'Không dị ứng',
            openedAt: opened50MinAgo,
            items: [
              {
                id: 'item-1',
                dishId: 'dish-1',
                dishNameSnapshot: 'Phở Bò Đặc Biệt',
                quantity: 2,
                unitPrice: 95000,
                status: 'SERVED',
                notes: 'Ít hành',
                allergyNote: 'Dị ứng đậu phộng nghiêm ngặt',
              },
              {
                id: 'item-2',
                dishId: 'dish-2',
                dishNameSnapshot: 'Nem Rán Phố Cổ',
                quantity: 1,
                unitPrice: 85000,
                status: 'REJECTED',
                notes: 'Hết nguyên liệu',
                allergyNote: null,
              },
            ],
          },
        ];
      }
      return [];
    });

    await usePosStore.getState().syncWithBackend();

    const syncedTables = usePosStore.getState().tables;
    expect(syncedTables).toHaveLength(2);
    expect(usePosStore.getState().hasBackendTableUuids).toBe(true);

    const t1 = syncedTables.find((t) => t.id === table1Uuid)!;
    expect(t1.status).toBe('IDLE');
    expect(t1.area).toBe('Sảnh Tầng 1');
    expect(t1.items).toHaveLength(0);

    const t4 = syncedTables.find((t) => t.id === table4Uuid)!;
    // Ngồi 50 phút >= 45 phút SLA -> OVERDUE
    expect(t4.status).toBe('OVERDUE');
    expect(t4.area).toBe('Tầng 2 VIP');
    // Không tự bịa số khách từ số lượng món khi khách vãng lai chưa có partySize
    expect(t4.guests).toBe(0);
    // Cả món SERVED và món REJECTED đều được giữ lại trên hóa đơn, nhưng REJECTED không tính vào subtotal
    expect(t4.items).toHaveLength(2);
    expect(t4.items[0].name).toBe('Phở Bò Đặc Biệt');
    expect(t4.items[0].status).toBe('SERVED');
    expect(t4.items[1].name).toBe('Nem Rán Phố Cổ');
    expect(t4.items[1].status).toBe('REJECTED');
    expect(t4.allergyAlert).toBe('Dị ứng đậu phộng nghiêm ngặt');
    expect(computeTableSubtotal(t4)).toBe(190000);

    spy.mockRestore();
  });

  it('lockTableForSettlement / unlockTableState / markTableCleanDone phải hoàn tác (revert) trạng thái khi PATCH lỗi', async () => {
    const table2Uuid = '22222222-2222-4222-8222-222222222222';
    usePosStore.setState({
      tables: [
        {
          id: table2Uuid,
          label: 'Bàn 02',
          seats: 4,
          area: 'Sảnh Tầng 1',
          status: 'OCCUPIED',
          guests: 2,
          seatedMin: 20,
          staff: 'Phục vụ',
          depositAmount: 0,
          discountAmount: 0,
          items: [{ id: 'i_1', name: 'Phở Bò', qty: 1, unitPrice: 95000, status: 'SERVED' }],
        },
      ],
    });

    const spy = vi.spyOn(apiClient, 'fetchApi').mockRejectedValue(new Error('403 Forbidden'));

    // 1. lockTableForSettlement thất bại -> revert về OCCUPIED
    usePosStore.getState().lockTableForSettlement(table2Uuid);
    await new Promise((r) => setTimeout(r, 15));
    expect(usePosStore.getState().tables.find((t) => t.id === table2Uuid)?.status).toBe('OCCUPIED');
    expect(usePosStore.getState().lastActionToast).toContain('Không thể khóa trạng thái');

    // 2. unlockTableState thất bại -> revert về LOCKED
    usePosStore.setState({
      tables: usePosStore.getState().tables.map((t) =>
        t.id === table2Uuid ? { ...t, status: 'LOCKED', lockedBy: 'Thu ngân Minh Anh' } : t
      ),
    });
    usePosStore.getState().unlockTableState(table2Uuid);
    await new Promise((r) => setTimeout(r, 15));
    expect(usePosStore.getState().tables.find((t) => t.id === table2Uuid)?.status).toBe('LOCKED');
    expect(usePosStore.getState().lastActionToast).toContain('Không thể mở khóa');

    // 3. markTableCleanDone thất bại -> revert về CLEANING
    usePosStore.setState({
      tables: usePosStore.getState().tables.map((t) =>
        t.id === table2Uuid ? { ...t, status: 'CLEANING', lockedBy: undefined } : t
      ),
    });
    usePosStore.getState().markTableCleanDone(table2Uuid);
    await new Promise((r) => setTimeout(r, 15));
    expect(usePosStore.getState().tables.find((t) => t.id === table2Uuid)?.status).toBe('CLEANING');
    expect(usePosStore.getState().lastActionToast).toContain('Không thể xác nhận dọn bàn');

    spy.mockRestore();
  });

  it('UC_CASH_03: syncWithBackend phải đồng bộ món đã gộp thật từ Backend (có sourceTableId, không cộng trùng) và rollback + giữ nguyên idempotencyKey khi retry lỗi', async () => {
    const masterUuid = '44444444-4444-4444-8444-444444444444';
    const memberUuid = '66666666-6666-4666-8666-666666666666';

    const spy = vi.spyOn(apiClient, 'fetchApi').mockImplementation(async (endpoint: string) => {
      if (endpoint === '/tables') {
        return [
          {
            id: masterUuid,
            tableNumber: 'Bàn 04',
            capacity: 6,
            status: 'SERVING',
            currentOrderId: 'ord-04',
            zoneName: 'Tầng 1 - Sảnh Chính',
            mergedIntoTableId: null,
            mergedIntoTableNumber: null,
            mergedMemberTables: [
              {
                tableId: memberUuid,
                tableNumber: 'Bàn 06',
                capacity: 4,
                originalStatus: 'SERVING',
              },
            ],
          },
          {
            id: memberUuid,
            tableNumber: 'Bàn 06',
            capacity: 4,
            status: 'SERVING',
            currentOrderId: null,
            zoneName: 'Tầng 1 - Sảnh Chính',
            mergedIntoTableId: masterUuid,
            mergedIntoTableNumber: 'Bàn 04',
            mergedMemberTables: null,
          },
        ];
      }
      if (endpoint === '/orders/active') {
        return [
          {
            id: 'ord-04',
            tableId: masterUuid,
            status: 'PLACED',
            totalAmount: 190000,
            items: [
              {
                id: 'it-4',
                dishId: 'd-1',
                dishNameSnapshot: 'Phở Bò',
                quantity: 1,
                unitPrice: 100000,
                status: 'SERVED',
                sourceTableId: null,
              },
              {
                id: 'it-6',
                dishId: 'd-2',
                dishNameSnapshot: 'Bún Chả',
                quantity: 1,
                unitPrice: 90000,
                status: 'SERVED',
                sourceTableId: memberUuid,
              },
            ],
          },
        ];
      }
      return [];
    });

    await usePosStore.getState().syncWithBackend();

    const master = usePosStore.getState().tables.find((t) => t.id === masterUuid)!;
    const member = usePosStore.getState().tables.find((t) => t.id === memberUuid)!;

    expect(master.mergedMemberTables).toHaveLength(1);
    expect(master.mergedMemberTables?.[0].tableId).toBe(memberUuid);
    expect(master.mergedMemberTables?.[0].items).toHaveLength(1);
    expect(master.mergedMemberTables?.[0].items[0].name).toBe('Bún Chả');
    expect(computeTableSubtotal(master)).toBe(190000);
    expect(member.mergedIntoTableId).toBe(masterUuid);
    expect(member.mergedIntoTableLabel).toBe('Bàn 04');
    expect(member.items).toHaveLength(0);

    // 1. Giả lập tách bàn lỗi lần đầu -> rollback về trạng thái đang gộp
    spy.mockRejectedValueOnce(new Error('500 Server Error'));
    usePosStore.getState().splitMergedTables(masterUuid, [memberUuid]);
    await new Promise((r) => setTimeout(r, 15));

    const firstSplitCall = spy.mock.calls.find(([ep]) => ep === '/pos/tables/split');
    const firstSplitKey = (firstSplitCall?.[1]?.headers as Record<string, string>)?.['X-Idempotency-Key'];
    expect(firstSplitKey).toBeTruthy();

    const masterAfterFailedSplit = usePosStore.getState().tables.find((t) => t.id === masterUuid)!;
    const memberAfterFailedSplit = usePosStore.getState().tables.find((t) => t.id === memberUuid)!;
    expect(masterAfterFailedSplit.mergedMemberTables).toHaveLength(1);
    expect(memberAfterFailedSplit.mergedIntoTableId).toBe(masterUuid);
    expect(usePosStore.getState().lastActionToast).toContain('Không thể tách bàn');

    // 2. Retry tách bàn cùng nhóm -> phải gửi lại ĐÚNG idempotencyKey cũ và tách thành công
    spy.mockResolvedValueOnce([]);
    usePosStore.getState().splitMergedTables(masterUuid, [memberUuid]);
    await new Promise((r) => setTimeout(r, 15));

    const splitCalls = spy.mock.calls.filter(([ep]) => ep === '/pos/tables/split');
    expect(splitCalls).toHaveLength(2);
    const secondSplitKey = (splitCalls[1]?.[1]?.headers as Record<string, string>)?.['X-Idempotency-Key'];
    expect(secondSplitKey).toBe(firstSplitKey);
    expect(usePosStore.getState().tables.find((t) => t.id === masterUuid)?.mergedMemberTables).toBeUndefined();

    // 3. Giả lập gộp bàn lỗi lần đầu -> rollback và retry gửi ĐÚNG idempotencyKey cũ
    spy.mockRejectedValueOnce(new Error('409 Conflict'));
    usePosStore.getState().mergeTables([memberUuid], masterUuid);
    await new Promise((r) => setTimeout(r, 15));

    expect(usePosStore.getState().tables.find((t) => t.id === masterUuid)?.mergedMemberTables).toBeUndefined();
    expect(usePosStore.getState().lastActionToast).toContain('Không thể gộp bàn');

    spy.mockResolvedValueOnce([]);
    usePosStore.getState().mergeTables([memberUuid], masterUuid);
    await new Promise((r) => setTimeout(r, 15));

    const mergeCalls = spy.mock.calls.filter(([ep]) => ep === '/pos/invoices/merge');
    expect(mergeCalls).toHaveLength(2);
    const firstMergeKey = (mergeCalls[0]?.[1]?.headers as Record<string, string>)?.['X-Idempotency-Key'];
    const secondMergeKey = (mergeCalls[1]?.[1]?.headers as Record<string, string>)?.['X-Idempotency-Key'];
    expect(firstMergeKey).toBeTruthy();
    expect(secondMergeKey).toBe(firstMergeKey);
    expect(usePosStore.getState().tables.find((t) => t.id === masterUuid)?.mergedMemberTables).toHaveLength(1);

    spy.mockRestore();
  });

  it('UC_CASH_04: phải tính VAT 8% SAU giảm giá, KHÔNG in/mở két khi API lỗi, giữ nguyên idempotencyKey khi retry, và chỉ in/mở két sau khi BE xác nhận', async () => {
    const tableUuid = '55555555-5555-4555-8555-555555555555';
    usePosStore.setState({
      lastPrintedReceipt: null,
      isCashDrawerOpen: false,
      tables: [
        {
          id: tableUuid,
          label: 'Bàn 05',
          seats: 4,
          area: 'Sảnh Tầng 1',
          status: 'LOCKED',
          guests: 2,
          seatedMin: 30,
          staff: 'Phục vụ',
          depositAmount: 50000,
          discountAmount: 20000,
          discountLabel: 'VIP (-10%)',
          items: [{ id: 'it-1', name: 'Phở Bò', qty: 2, unitPrice: 100000, status: 'SERVED' }],
        },
      ],
    });

    const table = usePosStore.getState().tables[0];
    // subtotal = 200,000; discount = 20,000 -> taxable = 180,000 -> VAT 8% = 14,400 -> final = 194,400 -> trừ cọc 50,000 = 144,400
    expect(computeTableSubtotal(table)).toBe(200000);
    expect(computeTableVat(table)).toBe(14400);
    expect(computeTablePayable(table)).toBe(144400);

    const prevCashSales = usePosStore.getState().shift.cashSales;
    const spy = vi.spyOn(apiClient, 'fetchApi').mockRejectedValueOnce(new Error('500 Settlement Failed'));

    // 1. Lần gọi đầu bị lỗi -> KHÔNG in hóa đơn, KHÔNG mở két tiền, KHÔNG đổi trạng thái bàn / doanh thu ca (MF-7)
    const ok1 = await usePosStore.getState().processCounterSettlement({
      tableId: tableUuid,
      method: 'CASH',
      cashReceived: 200000,
      printEscPos: true,
      openCashDrawer: true,
    });
    expect(ok1).toBe(false);

    const unchanged = usePosStore.getState().tables.find((t) => t.id === tableUuid)!;
    expect(unchanged.status).toBe('LOCKED');
    expect(unchanged.items).toHaveLength(1);
    expect(usePosStore.getState().shift.cashSales).toBe(prevCashSales);
    expect(usePosStore.getState().lastPrintedReceipt).toBeNull();
    expect(usePosStore.getState().isCashDrawerOpen).toBe(false);
    expect(usePosStore.getState().lastActionToast).toContain('Không thể quyết toán');

    const firstSettleKey = (spy.mock.calls[0]?.[1]?.headers as Record<string, string>)?.['X-Idempotency-Key'];
    expect(firstSettleKey).toBeTruthy();

    // 2. Retry sau lỗi -> gửi ĐÚNG idempotencyKey cũ (MF-4), và CHỈ in/mở két sau khi BE trả thành công (MF-7)
    spy.mockImplementation(async (endpoint: string) => {
      if (endpoint.endsWith('/settle')) {
        return {
          billId: 'bill-01',
          billCode: 'HD-20261202-ABCD1234',
          orderId: 'ord-01',
          tableId: tableUuid,
          tableNumber: 'Bàn 05',
          settledTableIds: [tableUuid],
          subtotal: 200000,
          discountAmount: 20000,
          discountReason: 'VIP (-10%)',
          taxAmount: 14400,
          serviceCharge: 0,
          finalAmount: 194400,
          depositDeducted: 50000,
          amountPaid: 144400,
          paymentMethod: 'CASH',
          tenderedAmount: 200000,
          changeAmount: 55600,
          idempotencyKey: firstSettleKey,
          paidAt: new Date().toISOString(),
          items: [
            {
              orderItemId: 'it-1',
              dishName: 'Phở Bò',
              quantity: 2,
              unitPrice: 100000,
              amount: 200000,
            },
          ],
        };
      }
      return { acknowledged: true, simulated: true };
    });

    const ok2 = await usePosStore.getState().processCounterSettlement({
      tableId: tableUuid,
      method: 'CASH',
      cashReceived: 200000,
      printEscPos: true,
      openCashDrawer: true,
    });
    expect(ok2).toBe(true);

    const settleCalls = spy.mock.calls.filter(([ep]) => ep.endsWith('/settle'));
    expect(settleCalls).toHaveLength(2);
    const secondSettleKey = (settleCalls[1]?.[1]?.headers as Record<string, string>)?.['X-Idempotency-Key'];
    expect(secondSettleKey).toBe(firstSettleKey);

    expect(usePosStore.getState().tables.find((t) => t.id === tableUuid)?.status).toBe('CLEANING');
    expect(usePosStore.getState().shift.cashSales).toBe(prevCashSales + 144400);
    expect(usePosStore.getState().lastPrintedReceipt?.receiptNo).toBe('HD-20261202-ABCD1234');
    expect(usePosStore.getState().lastPrintedReceipt?.totalPaid).toBe(144400);
    expect(usePosStore.getState().isCashDrawerOpen).toBe(true);

    spy.mockRestore();
  });

  it('SF-4: syncWithBackend không được gắn cọc của reservation CONFIRMED vào bàn đang có đơn phục vụ hoặc reservation đã khấu trừ cọc', async () => {
    const occupiedUuid = '77777777-7777-4777-8777-777777777777';
    const nowIso = new Date().toISOString();

    const spy = vi.spyOn(apiClient, 'fetchApi').mockImplementation(async (endpoint: string) => {
      if (endpoint === '/tables') {
        return [
          {
            id: occupiedUuid,
            tableNumber: 'Bàn 07',
            capacity: 4,
            status: 'SERVING',
            currentOrderId: 'ord-07',
            zoneName: 'Tầng 1 - Sảnh Chính',
          },
        ];
      }
      if (endpoint === '/orders/active') {
        return [
          {
            id: 'ord-07',
            tableId: occupiedUuid,
            status: 'SERVED',
            totalAmount: 100000,
            openedAt: nowIso,
            items: [
              {
                id: 'it-7',
                dishId: 'd-1',
                dishNameSnapshot: 'Phở Bò',
                quantity: 1,
                unitPrice: 100000,
                status: 'SERVED',
              },
            ],
          },
        ];
      }
      if (endpoint === '/reservations') {
        return [
          {
            id: 'res-confirmed-future',
            tableId: occupiedUuid,
            tableNumber: 'Bàn 07',
            tableCapacity: 4,
            tableStatus: 'SERVING',
            customerName: 'Khách tối',
            customerPhone: '0901112222',
            guestCount: 4,
            reservationTime: nowIso,
            depositAmount: 300000,
            depositMethod: 'VIETQR',
            status: 'CONFIRMED',
            notes: null,
            depositAppliedBillId: null,
          },
          {
            id: 'res-seated-already-used',
            tableId: occupiedUuid,
            tableNumber: 'Bàn 07',
            tableCapacity: 4,
            tableStatus: 'SERVING',
            customerName: 'Khách lượt trước',
            customerPhone: '0903334444',
            guestCount: 2,
            reservationTime: nowIso,
            depositAmount: 200000,
            depositMethod: 'CASH',
            status: 'SEATED',
            notes: null,
            depositAppliedBillId: 'bill-old-01',
          },
        ];
      }
      return [];
    });

    await usePosStore.getState().syncWithBackend();

    const table7 = usePosStore.getState().tables.find((t) => t.id === occupiedUuid)!;
    expect(table7.status).toBe('OCCUPIED');
    expect(table7.depositAmount).toBe(0);

    spy.mockRestore();
  });

  it('UC_CASH_05: syncWithBackend đồng bộ ca thật (bao gồm PENDING_APPROVAL), rollback khi payout/settle/reopen lỗi và chặn settle khi chưa có UUID', async () => {
    const shiftUuid = '77777777-7777-4777-8777-777777777777';
    const spy = vi.spyOn(apiClient, 'fetchApi').mockImplementation(async (endpoint: string) => {
      if (endpoint === '/pos/shifts/current') {
        return {
          id: shiftUuid,
          cashierId: '88888888-8888-4888-8888-888888888888',
          cashierName: 'Thu ngân Bảo',
          startTime: new Date().toISOString(),
          endTime: null,
          openingCash: 2000000,
          cashSales: 1500000,
          depositCashCollected: 200000,
          cashRefundsOrPayouts: 50000,
          expectedCashInDrawer: 3650000,
          bankTransferSales: 900000,
          cardSales: 400000,
          qrAndCardSales: 1300000,
          totalOrdersSettled: 12,
          totalRevenue: 2800000,
          actualCountedCash: null,
          discrepancy: 0,
          discrepancyReason: null,
          status: 'OPEN',
          verifiedBy: null,
          verifiedByName: null,
          notes: null,
          payoutLogs: [
            {
              id: 'p-1',
              shiftId: shiftUuid,
              amount: 50000,
              note: 'Mua đá viên',
              createdByName: 'Thu ngân Bảo',
              createdAt: new Date().toISOString(),
            },
          ],
        };
      }
      return [];
    });

    await usePosStore.getState().syncWithBackend();

    const syncedShift = usePosStore.getState().shift;
    expect(syncedShift.shiftId).toBe(shiftUuid);
    expect(syncedShift.cashierName).toBe('Thu ngân Bảo');
    expect(syncedShift.openingCash).toBe(2000000);
    expect(syncedShift.cashSales).toBe(1500000);
    expect(syncedShift.cashRefundsOrPayouts).toBe(50000);
    expect(syncedShift.totalOrdersSettled).toBe(12);
    expect(syncedShift.payoutLogs).toHaveLength(1);

    // 1. Giả lập phiếu chi nội bộ lỗi (chi vượt két) -> rollback hoàn toàn về 50,000 (SF-15)
    spy.mockRejectedValueOnce(new Error('400 Chi vượt số dư két'));
    usePosStore.getState().recordInternalPayout(5000000, 'Chi vượt số dư');
    await new Promise((r) => setTimeout(r, 15));
    expect(usePosStore.getState().shift.cashRefundsOrPayouts).toBe(50000);
    expect(usePosStore.getState().shift.payoutLogs).toHaveLength(1);
    expect(usePosStore.getState().lastActionToast).toContain('Không thể ghi nhận phiếu chi nội bộ');

    // 2. Giả lập chốt ca thất bại -> rollback về OPEN
    spy.mockRejectedValueOnce(new Error('400 Bắt buộc nhập lý do chênh lệch'));
    usePosStore.getState().settleShiftAndBalance(3600000, '');
    await new Promise((r) => setTimeout(r, 15));
    expect(usePosStore.getState().shift.status).toBe('OPEN');
    expect(usePosStore.getState().lastActionToast).toContain('Không thể chốt ca thu ngân');

    // 3. Chốt ca lệch két -> BE trả PENDING_APPROVAL -> FE map đúng PENDING_APPROVAL (SF-13)
    spy.mockResolvedValueOnce({
      id: shiftUuid,
      cashierId: '88888888-8888-4888-8888-888888888888',
      cashierName: 'Thu ngân Bảo',
      startTime: new Date().toISOString(),
      endTime: new Date().toISOString(),
      openingCash: 2000000,
      cashSales: 1500000,
      depositCashCollected: 200000,
      cashRefundsOrPayouts: 50000,
      expectedCashInDrawer: 3650000,
      bankTransferSales: 900000,
      cardSales: 400000,
      qrAndCardSales: 1300000,
      totalOrdersSettled: 12,
      totalRevenue: 2800000,
      actualCountedCash: 3640000,
      discrepancy: -10000,
      discrepancyReason: 'Lệch 10k tiền lẻ',
      status: 'PENDING_APPROVAL',
      payoutLogs: [],
    });
    usePosStore.getState().settleShiftAndBalance(3640000, 'Lệch 10k tiền lẻ');
    await new Promise((r) => setTimeout(r, 15));
    expect(usePosStore.getState().shift.status).toBe('PENDING_APPROVAL');

    // 4. Mở ca mới khi BE báo 409 CONFLICT -> giữ nguyên trạng thái trước đó và báo lỗi (SF-15)
    spy.mockRejectedValueOnce(new Error('409 Đã có ca đang mở'));
    usePosStore.getState().reopenShiftDemo();
    await new Promise((r) => setTimeout(r, 15));
    expect(usePosStore.getState().shift.status).toBe('PENDING_APPROVAL');
    expect(usePosStore.getState().lastActionToast).toContain('Không thể mở ca thu ngân mới');

    // 5. SF-16: settleShiftAndBalance khi shiftId chưa phải UUID -> chặn ngay, không gọi API
    usePosStore.setState((state) => ({
      shift: { ...state.shift, shiftId: 'shift_local_only', status: 'OPEN' },
    }));
    const callsBefore = spy.mock.calls.length;
    usePosStore.getState().settleShiftAndBalance(1000000, '');
    expect(spy.mock.calls.length).toBe(callsBefore);
    expect(usePosStore.getState().shift.status).toBe('OPEN');
    expect(usePosStore.getState().lastActionToast).toContain('chưa được đồng bộ UUID');

    spy.mockRestore();
  });
});

