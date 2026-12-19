import {
  OpenShift,
  Shift,
  ShiftRegistration,
  ShiftRegistrationStatus,
  ShiftSwapRequest,
  SwapPeerCandidate,
  RegisterShiftRequest,
  CancelRegistrationRequest,
  CreateShiftSwapRequest,
  WeekSchedule,
  ScheduleSummary,
} from '../types';
import { fetchApi, ApiError } from '../lib/api-client';
import { generateIdempotencyKey } from '../lib/utils';
import { useAuthStore } from '../stores/useAuthStore';
import { staffService as mockStaffService } from './mock/mockStaffService';

const DEFAULT_LOCAL_STAFF_UUID = '00000000-0000-4000-8000-000000000001';
const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

export type ApiFetcher = <T>(endpoint: string, options?: RequestInit) => Promise<T>;

function resolveCurrentStaffUuid(): string {
  const userId = useAuthStore.getState().staffUser?.id;
  if (userId && UUID_REGEX.test(userId)) {
    return userId;
  }
  return DEFAULT_LOCAL_STAFF_UUID;
}

function normalizeOpenShift(raw: Partial<OpenShift> & { id: string; dateKey: string }): OpenShift {
  return {
    id: String(raw.id),
    dateKey: String(raw.dateKey),
    startTime: raw.startTime ? String(raw.startTime).slice(0, 5) : '08:00',
    endTime: raw.endTime ? String(raw.endTime).slice(0, 5) : '14:00',
    role: raw.role || 'WAITER',
    title: raw.title || 'Ca mở',
    zone: raw.zone || 'Sảnh chính',
    slotsTotal: Number(raw.slotsTotal ?? 1),
    slotsTaken: Number(raw.slotsTaken ?? 0),
    postedById: String(raw.postedById || DEFAULT_LOCAL_STAFF_UUID),
    postedAt: raw.postedAt || new Date().toISOString(),
    note: raw.note,
  };
}

function normalizeRegistration(
  raw: Partial<ShiftRegistration> & { id: string; openShiftId: string; dateKey: string },
  fallbackIdempotencyKey: string
): ShiftRegistration {
  const rawStatus = String(raw.status || 'PENDING').toUpperCase();
  const normalizedStatus: ShiftRegistrationStatus =
    rawStatus === 'REGISTERED' || rawStatus === 'PENDING'
      ? 'PENDING'
      : rawStatus === 'APPROVED'
        ? 'APPROVED'
        : rawStatus === 'REJECTED'
          ? 'REJECTED'
          : 'CANCELLED';

  return {
    id: String(raw.id),
    staffId: String(raw.staffId || resolveCurrentStaffUuid()),
    openShiftId: String(raw.openShiftId),
    dateKey: String(raw.dateKey),
    status: normalizedStatus,
    createdAt: raw.createdAt || new Date().toISOString(),
    idempotencyKey: raw.idempotencyKey || fallbackIdempotencyKey,
    note: raw.note,
  };
}

interface BackendStaffShiftDto {
  id: string;
  dateKey: string;
  startTime: string;
  endTime: string;
  role: string;
  shiftType: string;
  title: string;
  zone: string;
  status: string;
  isPublished: boolean;
}

interface BackendStaffWeekDayDto {
  dateKey: string;
  myShifts: BackendStaffShiftDto[];
  openShifts: (Partial<OpenShift> & { id: string; dateKey: string })[];
  registrations: (Partial<ShiftRegistration> & {
    id: string;
    openShiftId: string;
    dateKey: string;
  })[];
}

interface BackendStaffWeekScheduleDto {
  weekStart: string;
  weekEnd: string;
  days: BackendStaffWeekDayDto[];
  summary: {
    totalShifts: number;
    totalHours: number;
    openShiftsAvailable: number;
    pendingRegistrations: number;
  };
}

interface BackendSwapPeerDto {
  peerId: string;
  peerName: string;
  role: string;
  shifts: BackendStaffShiftDto[];
}

interface BackendShiftSwapResponse {
  id: string;
  requesterId: string;
  requesterShiftId: string;
  targetUserId: string;
  targetShiftId: string;
  reason?: string;
  status: string;
  createdAt: string;
}

const WEEKDAY_SHORT = ['CN', 'T2', 'T3', 'T4', 'T5', 'T6', 'T7'];
const WEEKDAY_FULL = [
  'Chủ Nhật',
  'Thứ 2',
  'Thứ 3',
  'Thứ 4',
  'Thứ 5',
  'Thứ 6',
  'Thứ 7',
];

function formatLocalDateIso(date: Date = new Date()): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function formatDateLabels(dateKey: string): {
  weekdayLabel: string;
  fullDateLabel: string;
  dayNumber: number;
} {
  const parts = dateKey.split('-').map(Number);
  const dt = new Date(Date.UTC(parts[0] || 2026, (parts[1] || 1) - 1, parts[2] || 1));
  const dow = dt.getUTCDay();
  const dd = String(dt.getUTCDate()).padStart(2, '0');
  const mm = String(dt.getUTCMonth() + 1).padStart(2, '0');
  return {
    weekdayLabel: WEEKDAY_SHORT[dow] ?? 'T2',
    fullDateLabel: `${WEEKDAY_FULL[dow] ?? 'Thứ 2'}, ${dd}/${mm}`,
    dayNumber: dt.getUTCDate(),
  };
}

function formatWeekLabel(startKey: string, endKey: string): string {
  const s = startKey.split('-');
  const e = endKey.split('-');
  if (s.length !== 3 || e.length !== 3) return `${startKey} – ${endKey}`;
  return `Tuần ${s[2]}/${s[1]} – ${e[2]}/${e[1]}/${e[0]}`;
}

function mapBackendShiftToShift(raw: BackendStaffShiftDto, staffId: string, staffName: string): Shift {
  const upperStatus = String(raw.status || 'SCHEDULED').toUpperCase();
  const mappedStatus: Shift['status'] =
    upperStatus === 'COMPLETED'
      ? 'COMPLETED'
      : upperStatus === 'IN_PROGRESS'
      ? 'IN_PROGRESS'
      : upperStatus === 'ABSENT' || upperStatus === 'ON_LEAVE'
      ? 'ABSENT'
      : 'SCHEDULED';

  return {
    id: String(raw.id),
    staffId,
    staffName,
    role: (raw.role as Shift['role']) || 'WAITER',
    date: raw.dateKey,
    startTime: String(raw.startTime || '08:00').slice(0, 5),
    endTime: String(raw.endTime || '14:00').slice(0, 5),
    zone: raw.title || raw.zone || 'Phố Cổ',
    status: mappedStatus,
  };
}

export class StaffScheduleService {
  private localBackendRegistrations = new Map<string, ShiftRegistration>();
  private lastWeekSummaryByKey = new Map<string, ScheduleSummary>();
  private fetcher: ApiFetcher;

  constructor(fetcher: ApiFetcher = fetchApi) {
    this.fetcher = fetcher;
  }

  private async fetchBackendWeek(weekStartKey?: string): Promise<BackendStaffWeekScheduleDto | null> {
    const query = weekStartKey ? `?weekStart=${encodeURIComponent(weekStartKey)}` : '';
    try {
      const data = await this.fetcher<BackendStaffWeekScheduleDto>(`/staff/schedule/week${query}`);
      if (data && Array.isArray(data.days)) {
        return data;
      }
      return null;
    } catch (error) {
      if (error instanceof ApiError && error.code === 'NETWORK_ERROR') {
        return null;
      }
      throw error;
    }
  }

  async getWeekSchedule(weekStartKey?: string): Promise<WeekSchedule> {
    const backendWeek = await this.fetchBackendWeek(weekStartKey);
    if (backendWeek) {
      const staffUser = useAuthStore.getState().staffUser;
      const staffId = resolveCurrentStaffUuid();
      const staffName = staffUser?.fullName || 'Nhân viên';

      const cacheKey = weekStartKey || backendWeek.weekStart;
      this.lastWeekSummaryByKey.set(cacheKey, {
        shiftsThisWeek: backendWeek.summary?.totalShifts ?? 0,
        hoursThisWeek: backendWeek.summary?.totalHours ?? 0,
        pendingRegistrations: backendWeek.summary?.pendingRegistrations ?? 0,
        pendingSwaps: 0,
        openShiftsThisWeek: backendWeek.summary?.openShiftsAvailable ?? 0,
      });

      return {
        weekStartKey: backendWeek.weekStart,
        weekEndKey: backendWeek.weekEnd,
        weekLabel: formatWeekLabel(backendWeek.weekStart, backendWeek.weekEnd),
        days: backendWeek.days.map((day) => {
          const labels = formatDateLabels(day.dateKey);
          const backendRegs = (day.registrations ?? []).map((r) =>
            normalizeRegistration(r, r.idempotencyKey || r.id)
          );
          const extraRegs = Array.from(this.localBackendRegistrations.values()).filter(
            (r) =>
              r.dateKey === day.dateKey &&
              r.status !== 'CANCELLED' &&
              !backendRegs.some((existing) => existing.id === r.id)
          );
          return {
            dateKey: day.dateKey,
            weekdayLabel: labels.weekdayLabel,
            fullDateLabel: labels.fullDateLabel,
            dayNumber: labels.dayNumber,
            myShifts: (day.myShifts ?? []).map((s) =>
              mapBackendShiftToShift(s, staffId, staffName)
            ),
            openShifts: (day.openShifts ?? []).map((os) => normalizeOpenShift(os)),
            registrations: [...backendRegs, ...extraRegs],
            swaps: [],
          };
        }),
      };
    }

    const baseSchedule = await mockStaffService.getWeekSchedule(weekStartKey);

    if (this.localBackendRegistrations.size === 0) {
      return baseSchedule;
    }

    return {
      ...baseSchedule,
      days: baseSchedule.days.map((day) => {
        const extraRegs = Array.from(this.localBackendRegistrations.values()).filter(
          (r) =>
            r.dateKey === day.dateKey &&
            r.status !== 'CANCELLED' &&
            !day.registrations.some((existing) => existing.id === r.id)
        );
        return {
          ...day,
          registrations: [...day.registrations, ...extraRegs],
        };
      }),
    };
  }

  async getScheduleSummary(weekStartKey?: string): Promise<ScheduleSummary> {
    if (weekStartKey && this.lastWeekSummaryByKey.has(weekStartKey)) {
      return this.lastWeekSummaryByKey.get(weekStartKey)!;
    }

    const backendWeek = await this.fetchBackendWeek(weekStartKey);
    if (backendWeek) {
      const summary: ScheduleSummary = {
        shiftsThisWeek: backendWeek.summary?.totalShifts ?? 0,
        hoursThisWeek: backendWeek.summary?.totalHours ?? 0,
        pendingRegistrations: backendWeek.summary?.pendingRegistrations ?? 0,
        pendingSwaps: 0,
        openShiftsThisWeek: backendWeek.summary?.openShiftsAvailable ?? 0,
      };
      this.lastWeekSummaryByKey.set(weekStartKey || backendWeek.weekStart, summary);
      return summary;
    }

    const summary = await mockStaffService.getScheduleSummary(weekStartKey);
    const activeExtraCount = Array.from(this.localBackendRegistrations.values()).filter(
      (r) => r.status === 'PENDING'
    ).length;

    return {
      ...summary,
      pendingRegistrations: summary.pendingRegistrations + activeExtraCount,
    };
  }

  async getMySchedule(params?: { from?: string; to?: string }): Promise<Shift[]> {
    const todayDate = new Date();
    const todayIso = formatLocalDateIso(todayDate);
    const nextWeekDate = new Date(todayDate);
    nextWeekDate.setDate(nextWeekDate.getDate() + 7);
    const nextWeekIso = formatLocalDateIso(nextWeekDate);

    const [week1, week2] = await Promise.all([
      this.fetchBackendWeek(params?.from || todayIso),
      this.fetchBackendWeek(nextWeekIso),
    ]);

    if (week1 || week2) {
      const staffUser = useAuthStore.getState().staffUser;
      const staffId = resolveCurrentStaffUuid();
      const staffName = staffUser?.fullName || 'Nhân viên';
      const seen = new Set<string>();
      const shifts: Shift[] = [];

      for (const wk of [week1, week2]) {
        if (!wk) continue;
        for (const day of wk.days) {
          if (day.dateKey < todayIso) continue;
          for (const rawShift of day.myShifts ?? []) {
            if (seen.has(rawShift.id)) continue;
            if (String(rawShift.status || '').toUpperCase() === 'ON_LEAVE') continue;
            seen.add(rawShift.id);
            shifts.push(mapBackendShiftToShift(rawShift, staffId, staffName));
          }
        }
      }
      return shifts;
    }

    return mockStaffService.getMySchedule(params);
  }

  async listOpenShifts(dateKey?: string): Promise<OpenShift[]> {
    if (!dateKey) {
      return mockStaffService.listOpenShifts();
    }

    try {
      const data = await this.fetcher<OpenShift[]>(
        `/staff/schedule/open-shifts?dateKey=${encodeURIComponent(dateKey)}`
      );
      if (Array.isArray(data) && data.length > 0) {
        return data.map((item) => normalizeOpenShift(item));
      }
      // Fallback sang dữ liệu ca mẫu khi DB local chưa seed ca mở cho ngày này
      return mockStaffService.listOpenShifts(dateKey);
    } catch (error) {
      if (error instanceof ApiError && error.code === 'NETWORK_ERROR') {
        return mockStaffService.listOpenShifts(dateKey);
      }
      throw error;
    }
  }

  async registerShift(req: RegisterShiftRequest): Promise<ShiftRegistration> {
    const idempotencyKey = req.idempotencyKey || generateIdempotencyKey();
    const staffId = resolveCurrentStaffUuid();

    try {
      const data = await this.fetcher<ShiftRegistration>('/staff/schedule/registrations', {
        method: 'POST',
        headers: {
          'Idempotency-Key': idempotencyKey,
        },
        body: JSON.stringify({
          staffId,
          openShiftId: req.openShiftId,
          dateKey: req.dateKey,
          status: 'PENDING',
          note: req.note,
          idempotencyKey,
        }),
      });

      const normalized = normalizeRegistration(data, idempotencyKey);
      this.localBackendRegistrations.set(normalized.id, normalized);
      this.lastWeekSummaryByKey.clear();
      return normalized;
    } catch (error) {
      if (error instanceof ApiError && error.code === 'NETWORK_ERROR') {
        return mockStaffService.registerShift({
          ...req,
          idempotencyKey,
        });
      }
      throw error;
    }
  }

  async cancelRegistration(req: CancelRegistrationRequest): Promise<{ ok: boolean }> {
    try {
      await this.fetcher<void>(
        `/staff/schedule/registrations/${encodeURIComponent(req.registrationId)}`,
        {
          method: 'DELETE',
        }
      );
      this.localBackendRegistrations.delete(req.registrationId);
      this.lastWeekSummaryByKey.clear();
      try {
        await mockStaffService.cancelRegistration(req);
      } catch {
        // Ignore if registration only existed on backend
      }
      return { ok: true };
    } catch (error) {
      if (error instanceof ApiError && error.code === 'NETWORK_ERROR') {
        this.localBackendRegistrations.delete(req.registrationId);
        return mockStaffService.cancelRegistration(req);
      }
      throw error;
    }
  }

  async listSwapPeers(): Promise<SwapPeerCandidate[]> {
    try {
      const data = await this.fetcher<BackendSwapPeerDto[]>('/staff/schedule/swap-peers');
      if (Array.isArray(data)) {
        const candidates: SwapPeerCandidate[] = [];
        for (const peer of data) {
          for (const shift of peer.shifts ?? []) {
            candidates.push({
              staffId: peer.peerId,
              staffName: peer.peerName,
              role: (peer.role as SwapPeerCandidate['role']) || 'WAITER',
              shiftId: shift.id,
              shiftTitle: shift.title || 'Ca làm việc',
              shiftTime: `${String(shift.startTime).slice(0, 5)} – ${String(shift.endTime).slice(0, 5)}`,
              shiftDate: shift.dateKey,
              zone: shift.zone || 'Phố Cổ',
            });
          }
        }
        return candidates;
      }
      return [];
    } catch (error) {
      if (error instanceof ApiError && error.code === 'NETWORK_ERROR') {
        return mockStaffService.listSwapPeers();
      }
      throw error;
    }
  }

  async createShiftSwap(req: CreateShiftSwapRequest): Promise<ShiftSwapRequest> {
    const idempotencyKey = req.idempotencyKey || generateIdempotencyKey();
    try {
      const data = await this.fetcher<BackendShiftSwapResponse>('/staff/schedule/swaps', {
        method: 'POST',
        headers: {
          'Idempotency-Key': idempotencyKey,
        },
        body: JSON.stringify({
          requesterShiftId: req.requesterShiftId,
          targetUserId: req.peerId,
          targetShiftId: req.peerShiftId,
          reason: req.reason,
          idempotencyKey,
        }),
      });
      if (data && data.id) {
        return {
          id: data.id,
          requesterId: data.requesterId,
          requesterShiftId: data.requesterShiftId,
          peerId: data.targetUserId,
          peerShiftId: data.targetShiftId,
          dateKey: formatLocalDateIso(),
          reason: data.reason,
          status: 'PENDING_MANAGER',
          createdAt: data.createdAt || new Date().toISOString(),
          idempotencyKey,
        };
      }
      throw new Error('Không nhận được phản hồi đổi ca từ máy chủ.');
    } catch (error) {
      if (error instanceof ApiError && error.code === 'NETWORK_ERROR') {
        return mockStaffService.createShiftSwap({
          ...req,
          idempotencyKey,
        });
      }
      throw error;
    }
  }
}

export const staffScheduleService = new StaffScheduleService();
