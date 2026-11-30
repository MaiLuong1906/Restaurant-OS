import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { Ticket } from '../../../../types';
import {
  PendingTicketRef,
  TicketUndoToast,
  scheduleTicketCompletion,
} from '../kdsCompleteTicket';

function makeTicket(id: string, tableNo: string): Ticket {
  return {
    id,
    tableId: `tbl-${id}`,
    tableNo,
    status: 'WAITING',
    createdAt: '2026-11-30T01:00:00Z',
    items: [
      {
        id: `item-${id}`,
        orderId: id,
        dishId: 'dish-1',
        dishName: 'Phở Bò',
        quantity: 1,
        unitPrice: 75000,
        modifiers: [],
        status: 'WAITING',
        createdAt: '2026-11-30T01:00:00Z',
      },
    ],
  };
}

describe('KDS handleCompleteTicket 5s undo & removal behavior', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('removes ticket from list after 5s when updateTicketStatus succeeds', async () => {
    let tickets: Ticket[] = [makeTicket('t-1', 'Bàn 01'), makeTicket('t-2', 'Bàn 02')];
    let pending: PendingTicketRef | null = null;
    let toast: TicketUndoToast | null = null;

    const setTickets = (updater: Ticket[] | ((prev: Ticket[]) => Ticket[])) => {
      tickets = typeof updater === 'function' ? updater(tickets) : updater;
    };
    const updateTicketStatus = vi.fn().mockResolvedValue({
      ...tickets[0],
      status: 'READY',
    });

    scheduleTicketCompletion({
      ticketId: 't-1',
      requestId: 'req-1',
      currentTickets: tickets,
      pendingUndoTimeout: null,
      readPending: () => pending,
      writePending: (p) => {
        pending = p;
      },
      flushPending: vi.fn(),
      setTickets,
      setUndoToast: (next) => {
        toast = next;
      },
      updateTicketStatus,
      onSyncError: vi.fn(),
    });

    // Trong 5s Hoàn tác: ticket t-1 tạm chuyển READY và toast hiện
    expect(tickets.find((t) => t.id === 't-1')?.status).toBe('READY');
    expect(toast).not.toBeNull();
    expect(updateTicketStatus).not.toHaveBeenCalled();

    // Hết 5s: đồng bộ API thành công -> xóa ticket t-1 khỏi danh sách
    await vi.advanceTimersByTimeAsync(5000);

    expect(updateTicketStatus).toHaveBeenCalledTimes(1);
    expect(updateTicketStatus).toHaveBeenCalledWith('t-1', 'READY', 'req-1');
    expect(tickets.map((t) => t.id)).toEqual(['t-2']);
    expect(toast).toBeNull();
  });

  it('keeps ticket intact and skips API call when Undo is clicked within 5s', async () => {
    let tickets: Ticket[] = [makeTicket('t-1', 'Bàn 01'), makeTicket('t-2', 'Bàn 02')];
    let pending: PendingTicketRef | null = null;
    let toast: TicketUndoToast | null = null;

    const setTickets = (updater: Ticket[] | ((prev: Ticket[]) => Ticket[])) => {
      tickets = typeof updater === 'function' ? updater(tickets) : updater;
    };
    const updateTicketStatus = vi.fn();

    const { timeoutId } = scheduleTicketCompletion({
      ticketId: 't-1',
      requestId: 'req-undo',
      currentTickets: tickets,
      pendingUndoTimeout: null,
      readPending: () => pending,
      writePending: (p) => {
        pending = p;
      },
      flushPending: vi.fn(),
      setTickets,
      setUndoToast: (next) => {
        toast = next;
      },
      updateTicketStatus,
      onSyncError: vi.fn(),
    });

    // Sau 2 giây bấm Hoàn tác
    await vi.advanceTimersByTimeAsync(2000);
    clearTimeout(timeoutId);
    pending = null;
    if (toast) {
      setTickets((toast as TicketUndoToast).snapshot);
      toast = null;
    }

    // Chờ quá 5s để chắc chắn không gọi API
    await vi.advanceTimersByTimeAsync(5000);

    expect(updateTicketStatus).not.toHaveBeenCalled();
    expect(tickets.map((t) => t.id)).toEqual(['t-1', 't-2']);
    expect(tickets.find((t) => t.id === 't-1')?.status).toBe('WAITING');
  });

  it('flushes and removes previously pending ticket immediately when completing a second ticket', async () => {
    let tickets: Ticket[] = [makeTicket('t-1', 'Bàn 01'), makeTicket('t-2', 'Bàn 02')];
    let pending: PendingTicketRef | null = null;
    let toast: TicketUndoToast | null = null;

    const setTickets = (updater: Ticket[] | ((prev: Ticket[]) => Ticket[])) => {
      tickets = typeof updater === 'function' ? updater(tickets) : updater;
    };
    const flushPending = vi.fn(() => {
      pending = null;
    });
    const updateTicketStatus = vi.fn().mockResolvedValue({
      ...tickets[1],
      status: 'READY',
    });

    const first = scheduleTicketCompletion({
      ticketId: 't-1',
      requestId: 'req-1',
      currentTickets: tickets,
      pendingUndoTimeout: null,
      readPending: () => pending,
      writePending: (p) => {
        pending = p;
      },
      flushPending,
      setTickets,
      setUndoToast: (next) => {
        toast = next;
      },
      updateTicketStatus,
      onSyncError: vi.fn(),
    });

    // 1 giây sau hoàn tất luôn ticket t-2 -> flush t-1 và xóa t-1 ngay khỏi danh sách
    await vi.advanceTimersByTimeAsync(1000);
    scheduleTicketCompletion({
      ticketId: 't-2',
      requestId: 'req-2',
      currentTickets: tickets,
      pendingUndoTimeout: first.timeoutId,
      readPending: () => pending,
      writePending: (p) => {
        pending = p;
      },
      flushPending,
      setTickets,
      setUndoToast: (next) => {
        toast = next;
      },
      updateTicketStatus,
      onSyncError: vi.fn(),
    });

    expect(flushPending).toHaveBeenCalledTimes(1);
    expect(tickets.map((t) => t.id)).toEqual(['t-2']);
    expect(tickets[0].status).toBe('READY');
    expect((toast as TicketUndoToast | null)?.snapshot.map((t) => t.id)).toEqual(['t-2']);

    // Hết 5s cho t-2 -> xóa t-2 luôn
    await vi.advanceTimersByTimeAsync(5000);
    expect(updateTicketStatus).toHaveBeenCalledWith('t-2', 'READY', 'req-2');
    expect(tickets).toEqual([]);
  });
});
