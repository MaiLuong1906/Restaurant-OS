import type { OrderItemStatus } from '@/types';

/** Ngưỡng SLA mặc định (15 phút = 900 giây) khi món không có slaDeadline riêng (AC-07) */
export const NUDGE_SLA_THRESHOLD_SECONDS = 900;

/** Thời gian khóa chống spam (5 phút = 300 giây) sau mỗi lần nhắc bếp (AC-08) */
export const NUDGE_COOLDOWN_SECONDS = 300;

export type NudgeEligibilityReason = 'NOT_WAITING' | 'BEFORE_SLA' | 'COOLDOWN' | 'READY';

export interface NudgeEligibilityResult {
  canNudge: boolean;
  reason: NudgeEligibilityReason;
  waitingSeconds: number;
  waitingMinutes: number;
  secondsUntilSla: number;
  cooldownSecondsLeft: number;
  label: string;
}

export interface NudgeableItemInput {
  status: OrderItemStatus | string;
  createdAt?: string | null;
  slaDeadline?: string | null;
  lastNudgedAt?: string | null;
  nudgeCount?: number | null;
}

/**
 * Định dạng số giây đếm ngược thành chuỗi mm:ss (ví dụ: 295 -> "04:55").
 */
export function formatCooldownTimer(totalSeconds: number): string {
  const safeSeconds = Math.max(0, Math.ceil(totalSeconds));
  const mins = Math.floor(safeSeconds / 60);
  const secs = safeSeconds % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

/**
 * Tính toán điều kiện được phép bấm "Nhắc bếp" (Customer Nudge) bám sát AC-07 & AC-08:
 * - Chỉ áp dụng cho món ở trạng thái WAITING.
 * - Ưu tiên mốc SLA theo nhóm DishCategory của món (item.slaDeadline: DRINK/DESSERT 5p, APPETIZER/SIDE_DISH 10p, MAIN/COMBO 15p).
 * - Fallback về createdAt + 15 phút nếu không có slaDeadline.
 * - Cách lần nhắc gần nhất (lastNudgedAt) >= 5 phút (300s).
 */
export function getNudgeEligibility(
  item: NudgeableItemInput,
  nowMs: number = Date.now()
): NudgeEligibilityResult {
  const normalizedStatus = (item.status || '').toUpperCase().trim();
  if (normalizedStatus !== 'WAITING') {
    return {
      canNudge: false,
      reason: 'NOT_WAITING',
      waitingSeconds: 0,
      waitingMinutes: 0,
      secondsUntilSla: 0,
      cooldownSecondsLeft: 0,
      label: '',
    };
  }

  const createdMs = item.createdAt ? new Date(item.createdAt).getTime() : NaN;
  const waitingSeconds = Number.isFinite(createdMs)
    ? Math.max(0, Math.floor((nowMs - createdMs) / 1000))
    : 0;
  const waitingMinutes = Math.floor(waitingSeconds / 60);

  const explicitDeadlineMs = item.slaDeadline
    ? new Date(item.slaDeadline).getTime()
    : NaN;
  const hasExplicitSla = Number.isFinite(explicitDeadlineMs);
  const effectiveDeadlineMs = hasExplicitSla
    ? explicitDeadlineMs
    : Number.isFinite(createdMs)
    ? createdMs + NUDGE_SLA_THRESHOLD_SECONDS * 1000
    : nowMs + NUDGE_SLA_THRESHOLD_SECONDS * 1000;

  // AC-07: Chưa đạt mốc SLA chế biến của món -> mờ nút
  if (nowMs < effectiveDeadlineMs) {
    const secondsUntilSla = Math.max(1, Math.ceil((effectiveDeadlineMs - nowMs) / 1000));
    const expectedPrepMin =
      hasExplicitSla && Number.isFinite(createdMs)
        ? Math.max(1, Math.round((effectiveDeadlineMs - createdMs) / 60_000))
        : null;
    const label = expectedPrepMin
      ? `Bếp đang chế biến đúng giờ (~${expectedPrepMin}p)`
      : 'Bếp đang chế biến đúng giờ (~10-15p)';

    return {
      canNudge: false,
      reason: 'BEFORE_SLA',
      waitingSeconds,
      waitingMinutes,
      secondsUntilSla,
      cooldownSecondsLeft: 0,
      label,
    };
  }

  // AC-08: Đang trong thời gian Cooldown 5 phút
  if (item.lastNudgedAt) {
    const lastNudgedMs = new Date(item.lastNudgedAt).getTime();
    if (Number.isFinite(lastNudgedMs)) {
      const elapsedSinceNudge = Math.max(0, Math.floor((nowMs - lastNudgedMs) / 1000));
      if (elapsedSinceNudge < NUDGE_COOLDOWN_SECONDS) {
        const cooldownSecondsLeft = NUDGE_COOLDOWN_SECONDS - elapsedSinceNudge;
        const nudgeNum = Math.max(1, item.nudgeCount ?? 1);
        return {
          canNudge: false,
          reason: 'COOLDOWN',
          waitingSeconds,
          waitingMinutes,
          secondsUntilSla: 0,
          cooldownSecondsLeft,
          label: `Đã nhắc lần ${nudgeNum} · Chờ ${formatCooldownTimer(cooldownSecondsLeft)}`,
        };
      }
    }
  }

  const currentCount = item.nudgeCount ?? 0;
  return {
    canNudge: true,
    reason: 'READY',
    waitingSeconds,
    waitingMinutes,
    secondsUntilSla: 0,
    cooldownSecondsLeft: 0,
    label: currentCount > 0 ? `Nhắc bếp lại (lần ${currentCount + 1})` : 'Nhắc bếp',
  };
}
