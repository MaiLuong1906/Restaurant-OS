import { describe, it, expect } from 'vitest';
import {
  formatCooldownTimer,
  getNudgeEligibility,
  NUDGE_COOLDOWN_SECONDS,
  NUDGE_SLA_THRESHOLD_SECONDS,
} from '../nudgeHelpers';

describe('nudgeHelpers - SLA 15 phút & Cooldown 5 phút (AC-07, AC-08)', () => {
  const BASE_NOW = new Date('2026-12-01T12:00:00.000Z').getTime();

  it('formatCooldownTimer định dạng đúng mm:ss', () => {
    expect(formatCooldownTimer(0)).toBe('00:00');
    expect(formatCooldownTimer(5)).toBe('00:05');
    expect(formatCooldownTimer(65)).toBe('01:05');
    expect(formatCooldownTimer(300)).toBe('05:00');
    expect(formatCooldownTimer(-10)).toBe('00:00');
  });

  it('AC-07: Không cho phép nhắc bếp khi món WAITING chưa đủ 15 phút', () => {
    const created10MinAgo = new Date(BASE_NOW - 10 * 60 * 1000).toISOString();
    const res = getNudgeEligibility(
      { status: 'WAITING', createdAt: created10MinAgo },
      BASE_NOW
    );

    expect(res.canNudge).toBe(false);
    expect(res.reason).toBe('BEFORE_SLA');
    expect(res.waitingMinutes).toBe(10);
    expect(res.secondsUntilSla).toBe(NUDGE_SLA_THRESHOLD_SECONDS - 600);
    expect(res.label).toContain('Bếp đang chế biến đúng giờ');
  });

  it('AC-07: Cho phép bấm "Nhắc bếp" khi món WAITING >= 15 phút và chưa từng nhắc', () => {
    const created16MinAgo = new Date(BASE_NOW - 16 * 60 * 1000).toISOString();
    const res = getNudgeEligibility(
      { status: 'WAITING', createdAt: created16MinAgo, nudgeCount: 0 },
      BASE_NOW
    );

    expect(res.canNudge).toBe(true);
    expect(res.reason).toBe('READY');
    expect(res.waitingMinutes).toBe(16);
    expect(res.label).toBe('Nhắc bếp');
  });

  it('AC-08: Khóa đếm ngược 5 phút (300s) sau khi đã bấm nhắc bếp', () => {
    const created20MinAgo = new Date(BASE_NOW - 20 * 60 * 1000).toISOString();
    const nudged90SecAgo = new Date(BASE_NOW - 90 * 1000).toISOString();
    const res = getNudgeEligibility(
      {
        status: 'WAITING',
        createdAt: created20MinAgo,
        lastNudgedAt: nudged90SecAgo,
        nudgeCount: 1,
      },
      BASE_NOW
    );

    expect(res.canNudge).toBe(false);
    expect(res.reason).toBe('COOLDOWN');
    expect(res.cooldownSecondsLeft).toBe(NUDGE_COOLDOWN_SECONDS - 90);
    expect(res.label).toBe('Đã nhắc lần 1 · Chờ 03:30');
  });

  it('AC-08: Cho phép nhắc lại lần 2 sau khi hết thời gian Cooldown 5 phút', () => {
    const created25MinAgo = new Date(BASE_NOW - 25 * 60 * 1000).toISOString();
    const nudged6MinAgo = new Date(BASE_NOW - 6 * 60 * 1000).toISOString();
    const res = getNudgeEligibility(
      {
        status: 'WAITING',
        createdAt: created25MinAgo,
        lastNudgedAt: nudged6MinAgo,
        nudgeCount: 1,
      },
      BASE_NOW
    );

    expect(res.canNudge).toBe(true);
    expect(res.reason).toBe('READY');
    expect(res.label).toBe('Nhắc bếp lại (lần 2)');
  });

  it('SLA linh hoạt: Món đồ uống (slaDeadline 5p) hiện ~5p khi mới đặt và mở nút nhắc sau 6p', () => {
    const created3MinAgo = new Date(BASE_NOW - 3 * 60 * 1000).toISOString();
    const sla5Min = new Date(BASE_NOW + 2 * 60 * 1000).toISOString();
    const before = getNudgeEligibility(
      { status: 'WAITING', createdAt: created3MinAgo, slaDeadline: sla5Min },
      BASE_NOW
    );
    expect(before.canNudge).toBe(false);
    expect(before.reason).toBe('BEFORE_SLA');
    expect(before.label).toBe('Bếp đang chế biến đúng giờ (~5p)');

    const created6MinAgo = new Date(BASE_NOW - 6 * 60 * 1000).toISOString();
    const slaPassed = new Date(BASE_NOW - 1 * 60 * 1000).toISOString();
    const after = getNudgeEligibility(
      { status: 'WAITING', createdAt: created6MinAgo, slaDeadline: slaPassed },
      BASE_NOW
    );
    expect(after.canNudge).toBe(true);
    expect(after.reason).toBe('READY');
    expect(after.label).toBe('Nhắc bếp');
  });

  it('Trả về NOT_WAITING khi món đã READY, SERVED hoặc REJECTED', () => {
    const created30MinAgo = new Date(BASE_NOW - 30 * 60 * 1000).toISOString();
    for (const status of ['READY', 'SERVED', 'REJECTED'] as const) {
      const res = getNudgeEligibility(
        { status, createdAt: created30MinAgo },
        BASE_NOW
      );
      expect(res.canNudge).toBe(false);
      expect(res.reason).toBe('NOT_WAITING');
    }
  });
});
