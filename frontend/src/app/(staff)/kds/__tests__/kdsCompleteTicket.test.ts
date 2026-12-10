import * as React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { Ticket } from '../../../../types';
import { KdsTicketCard } from '../../../../components/kds/KdsTicketCard';
import {
  PendingTicketRef,
  TicketUndoToast,
  buildKdsBatches,
  scheduleItemCompletion,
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

function makeMultiItemTickets(): Ticket[] {
  return [
    {
      id: 't-04',
      tableId: 'tbl-04',
      tableNo: 'Bàn 04',
      status: 'WAITING',
      createdAt: '2026-12-10T01:00:00Z',
      slaDeadline: '2026-12-10T01:10:00Z',
      items: [
        {
          id: 'item-04-nem',
          orderId: 't-04',
          dishId: 'dish-nem',
          dishName: 'Nem Rán Phố Cổ',
          quantity: 2,
          unitPrice: 55000,
          modifiers: [],
          status: 'WAITING',
          tableNo: 'Bàn 04',
          createdAt: '2026-12-10T01:00:00Z',
          slaDeadline: '2026-12-10T01:10:00Z',
        },
        {
          id: 'item-04-goi',
          orderId: 't-04',
          dishId: 'dish-goi',
          dishName: 'Gỏi Ngó Sen Tôm Thịt',
          quantity: 1,
          unitPrice: 65000,
          modifiers: [],
          status: 'WAITING',
          tableNo: 'Bàn 04',
          createdAt: '2026-12-10T01:00:00Z',
          slaDeadline: '2026-12-10T01:10:00Z',
        },
      ],
    },
    {
      id: 't-07',
      tableId: 'tbl-07',
      tableNo: 'Bàn 07',
      status: 'WAITING',
      createdAt: '2026-12-10T01:05:00Z',
      slaDeadline: '2026-12-10T01:20:00Z',
      items: [
        {
          id: 'item-07-nem',
          orderId: 't-07',
          dishId: 'dish-nem',
          dishName: 'Nem Rán Phố Cổ',
          quantity: 3,
          unitPrice: 55000,
          modifiers: [],
          status: 'WAITING',
          tableNo: 'Bàn 07',
          createdAt: '2026-12-10T01:05:00Z',
          slaDeadline: '2026-12-10T01:20:00Z',
        },
      ],
    },
  ];
}

describe('KDS per-dish completion & batch synchronization', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('marks only the targeted dish READY, keeps other dishes WAITING, and syncs batch quantity + SLA', async () => {
    let tickets = makeMultiItemTickets();
    let pending: PendingTicketRef | null = null;
    let toast: TicketUndoToast | null = null;

    const setTickets = (updater: Ticket[] | ((prev: Ticket[]) => Ticket[])) => {
      tickets = typeof updater === 'function' ? updater(tickets) : updater;
    };
    const updateItemStatus = vi.fn().mockImplementation(async () => ({
      ...tickets[0],
      items: tickets[0].items.map((i) =>
        i.id === 'item-04-nem' ? { ...i, status: 'READY' as const } : i
      ),
    }));

    // Trước khi xong món: mẻ Nem Rán có 5× (Bàn 04: 2, Bàn 07: 3), SLA gấp nhất là 01:10 của Bàn 04
    const initialBatches = buildKdsBatches(tickets);
    const initialNem = initialBatches.find((b) => b.dishId === 'dish-nem')!;
    expect(initialNem.totalQuantity).toBe(5);
    expect(initialNem.itemIds).toEqual(['item-04-nem', 'item-07-nem']);
    expect(initialNem.slaDeadline).toBe('2026-12-10T01:10:00Z');

    // Bấm "Xong món" cho 2× Nem Rán của Bàn 04
    const { completesTicket } = scheduleItemCompletion({
      ticketId: 't-04',
      itemId: 'item-04-nem',
      dishName: 'Nem Rán Phố Cổ',
      requestId: 'req-item-1',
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
      updateItemStatus,
      onSyncError: vi.fn(),
    });

    expect(completesTicket).toBe(false);
    expect((toast as TicketUndoToast | null)?.message).toContain('Đã xong Nem Rán Phố Cổ');

    // Bàn 04: Nem Rán READY, Gỏi vẫn WAITING; Bàn 07 không đổi
    const t04 = tickets.find((t) => t.id === 't-04')!;
    expect(t04.items.find((i) => i.id === 'item-04-nem')?.status).toBe('READY');
    expect(t04.items.find((i) => i.id === 'item-04-goi')?.status).toBe('WAITING');
    expect(t04.status).toBe('WAITING');
    expect(tickets.find((t) => t.id === 't-07')?.items[0].status).toBe('WAITING');

    // Mẻ Nem Rán giảm 5× -> 3× (chỉ còn Bàn 07 trong itemIds), Bàn 04 vẫn hiện trong items với status READY, SLA cập nhật sang 01:20 của Bàn 07
    const syncedBatches = buildKdsBatches(tickets);
    const syncedNem = syncedBatches.find((b) => b.dishId === 'dish-nem')!;
    expect(syncedNem.totalQuantity).toBe(3);
    expect(syncedNem.itemIds).toEqual(['item-07-nem']);
    expect(syncedNem.items.find((i) => i.id === 'item-04-nem')?.status).toBe('READY');
    expect(syncedNem.items.find((i) => i.id === 'item-07-nem')?.status).toBe('WAITING');
    expect(syncedNem.slaDeadline).toBe('2026-12-10T01:20:00Z');

    // Sau 5s gọi API updateItemStatus cho riêng item-04-nem, ticket Bàn 04 vẫn còn trên bảng vì còn Gỏi WAITING
    await vi.advanceTimersByTimeAsync(5000);
    expect(updateItemStatus).toHaveBeenCalledWith('t-04', 'item-04-nem', 'READY', 'req-item-1');
    expect(tickets.some((t) => t.id === 't-04')).toBe(true);
  });

  it('auto-completes and removes ticket after 5s when the last remaining dish is marked READY', async () => {
    let tickets = makeMultiItemTickets();
    // Đánh dấu Nem Rán Bàn 04 đã xong trước
    tickets[0].items[0].status = 'READY';
    let pending: PendingTicketRef | null = null;
    let toast: TicketUndoToast | null = null;

    const setTickets = (updater: Ticket[] | ((prev: Ticket[]) => Ticket[])) => {
      tickets = typeof updater === 'function' ? updater(tickets) : updater;
    };
    const updateItemStatus = vi.fn().mockResolvedValue({
      ...tickets[0],
      status: 'READY',
      items: tickets[0].items.map((i) => ({ ...i, status: 'READY' as const })),
    });
    const onTicketAutoCompleted = vi.fn();

    const { completesTicket } = scheduleItemCompletion({
      ticketId: 't-04',
      itemId: 'item-04-goi',
      dishName: 'Gỏi Ngó Sen Tôm Thịt',
      requestId: 'req-item-last',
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
      updateItemStatus,
      onTicketAutoCompleted,
      onSyncError: vi.fn(),
    });

    expect(completesTicket).toBe(true);
    expect((toast as TicketUndoToast | null)?.message).toContain('Gỏi Ngó Sen Tôm Thịt');
    // Trong 5s Hoàn tác, ticket t-04 chuyển sang READY và mẻ Gỏi tự hoàn tất (biến mất khỏi batches)
    expect(tickets.find((t) => t.id === 't-04')?.status).toBe('READY');
    expect(buildKdsBatches(tickets).some((b) => b.dishId === 'dish-goi')).toBe(false);

    // Sau 5s ticket t-04 biến mất khỏi danh sách
    await vi.advanceTimersByTimeAsync(5000);
    expect(updateItemStatus).toHaveBeenCalledWith('t-04', 'item-04-goi', 'READY', 'req-item-last');
    expect(onTicketAutoCompleted).toHaveBeenCalledWith('t-04');
    expect(tickets.map((t) => t.id)).toEqual(['t-07']);
  });

  it('restores dish WAITING status and batch totalQuantity when Undo is clicked within 5s', async () => {
    let tickets = makeMultiItemTickets();
    let pending: PendingTicketRef | null = null;
    let toast: TicketUndoToast | null = null;

    const setTickets = (updater: Ticket[] | ((prev: Ticket[]) => Ticket[])) => {
      tickets = typeof updater === 'function' ? updater(tickets) : updater;
    };
    const updateItemStatus = vi.fn();

    const { timeoutId } = scheduleItemCompletion({
      ticketId: 't-04',
      itemId: 'item-04-nem',
      dishName: 'Nem Rán Phố Cổ',
      requestId: 'req-undo-item',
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
      updateItemStatus,
      onSyncError: vi.fn(),
    });

    expect(buildKdsBatches(tickets).find((b) => b.dishId === 'dish-nem')?.totalQuantity).toBe(3);

    // Bấm Hoàn tác sau 2s
    await vi.advanceTimersByTimeAsync(2000);
    clearTimeout(timeoutId);
    pending = null;
    if (toast) {
      setTickets((toast as TicketUndoToast).snapshot);
      toast = null;
    }

    await vi.advanceTimersByTimeAsync(5000);
    expect(updateItemStatus).not.toHaveBeenCalled();
    expect(tickets.find((t) => t.id === 't-04')?.items[0].status).toBe('WAITING');
    expect(buildKdsBatches(tickets).find((b) => b.dishId === 'dish-nem')?.totalQuantity).toBe(5);
  });

  it('disables per-dish "Xong món" button when ticket is locked (hasPendingAlert=true)', () => {
    const ticket = makeMultiItemTickets()[0];
    const lockedHtml = renderToStaticMarkup(
      React.createElement(KdsTicketCard, {
        ticket,
        hasPendingAlert: true,
        onComplete: () => {},
        onCompleteItem: () => {},
      })
    );
    expect(lockedHtml).toContain('Đang khóa (có thay đổi)');
    expect(lockedHtml).toContain('aria-label="Xong món Nem Rán Phố Cổ"');
    expect(lockedHtml).toMatch(/disabled=""[^>]*aria-label="Xong món Nem Rán Phố Cổ"/);

    const unlockedHtml = renderToStaticMarkup(
      React.createElement(KdsTicketCard, {
        ticket,
        hasPendingAlert: false,
        onComplete: () => {},
        onCompleteItem: () => {},
      })
    );
    expect(unlockedHtml).toContain('aria-label="Xong món Nem Rán Phố Cổ"');
    expect(unlockedHtml).not.toMatch(/disabled=""[^>]*aria-label="Xong món Nem Rán Phố Cổ"/);
    expect(unlockedHtml).toContain('min-h-[48px]');
  });

  it('keeps ticket visible if a new WAITING dish arrives during the 5s undo window', async () => {
    let tickets = makeMultiItemTickets();
    tickets[0].items[0].status = 'READY';
    let pending: PendingTicketRef | null = null;
    let toast: TicketUndoToast | null = null;
    const onTicketAutoCompleted = vi.fn();

    const setTickets = (updater: Ticket[] | ((prev: Ticket[]) => Ticket[])) => {
      tickets = typeof updater === 'function' ? updater(tickets) : updater;
    };
    const updateItemStatus = vi.fn().mockImplementation(async () => ({
      ...tickets[0],
      status: 'WAITING' as const,
      items: [
        ...tickets[0].items.map((i) => ({ ...i, status: 'READY' as const })),
        {
          id: 'item-04-new',
          orderId: 't-04',
          dishId: 'dish-pho',
          dishName: 'Phở Bò Đặc Biệt',
          quantity: 1,
          unitPrice: 75000,
          modifiers: [],
          status: 'WAITING' as const,
          tableNo: 'Bàn 04',
          createdAt: '2026-12-10T01:06:00Z',
          slaDeadline: '2026-12-10T01:21:00Z',
        },
      ],
    }));

    const { completesTicket } = scheduleItemCompletion({
      ticketId: 't-04',
      itemId: 'item-04-goi',
      dishName: 'Gỏi Ngó Sen Tôm Thịt',
      requestId: 'req-item-race',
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
      updateItemStatus,
      onTicketAutoCompleted,
      onSyncError: vi.fn(),
    });

    // Tại thời điểm bấm nút, snapshot thấy hết món chờ
    expect(completesTicket).toBe(true);
    expect(toast).not.toBeNull();

    // Sau 5s, BE trả serverTicket có thêm món WAITING mới -> KHÔNG xóa ticket
    await vi.advanceTimersByTimeAsync(5000);
    expect(onTicketAutoCompleted).not.toHaveBeenCalled();
    const updatedT04 = tickets.find((t) => t.id === 't-04');
    expect(updatedT04).toBeDefined();
    expect(updatedT04?.items.some((i) => i.id === 'item-04-new' && i.status === 'WAITING')).toBe(
      true
    );
  });
});
