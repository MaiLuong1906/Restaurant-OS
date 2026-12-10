import { Batch, OrderItem, OrderItemStatus, Ticket } from '../../../types';
import { deriveTicketStatus } from '../../../services/kds/kdsSorting';

export interface PendingTicketRef {
  targetType?: 'ticket' | 'batch' | 'item';
  ticketId?: string;
  itemId?: string;
  completesTicket?: boolean;
  requestId: string;
}

export interface TicketUndoToast {
  id: string;
  message: string;
  targetType: 'ticket' | 'batch' | 'item';
  targetId: string;
  snapshot: Ticket[];
}

export function optimisticallyMarkTicketReady(tickets: Ticket[], ticketId: string): Ticket[] {
  return tickets.map((t) =>
    t.id === ticketId
      ? {
          ...t,
          status: 'READY',
          items: t.items.map((i) => (i.status === 'WAITING' ? { ...i, status: 'READY' } : i)),
        }
      : t
  );
}

export function optimisticallyMarkItemReady(
  tickets: Ticket[],
  ticketId: string,
  itemId: string
): Ticket[] {
  return tickets.map((t) => {
    if (t.id !== ticketId) return t;
    const nextItems = t.items.map((i) =>
      i.id === itemId && i.status === 'WAITING' ? { ...i, status: 'READY' as const } : i
    );
    return {
      ...t,
      items: nextItems,
      status: deriveTicketStatus(nextItems),
    };
  });
}

export function isTicketAllItemsDone(ticket: Ticket | undefined): boolean {
  if (!ticket) return false;
  const actionable = ticket.items.filter((i) => i.status !== 'REJECTED');
  if (actionable.length === 0) return false;
  return actionable.every((i) => i.status === 'READY' || i.status === 'SERVED');
}

/**
 * Gom các món WAITING & READY theo (dishId, allergy, notes) để đồng bộ 2 view:
 * - Chỉ giữ mẻ còn ít nhất 1 món WAITING (mẻ tự hoàn tất khi mọi phần đều xong).
 * - totalQuantity & itemIds chỉ tính các phần WAITING còn lại.
 * - items giữ cả phần WAITING và phần đã READY để card mẻ hiển thị bàn đã xong.
 * - slaDeadline = SLA gấp nhất trong số các phần CÒN LẠI (WAITING).
 */
export function buildKdsBatches(tickets: Ticket[]): Batch[] {
  const map = new Map<
    string,
    {
      batch: Batch;
      waitingItems: OrderItem[];
    }
  >();

  tickets.forEach((ticket) => {
    ticket.items.forEach((item) => {
      if (item.status !== 'WAITING' && item.status !== 'READY') return;

      const allergyKey = item.allergy?.trim() || 'NO_ALLERGY';
      const noteKey = item.notes?.trim() || 'NO_NOTE';
      const key = `${item.dishId}_${allergyKey}_${noteKey}`;

      if (!map.has(key)) {
        map.set(key, {
          batch: {
            id: `batch-${key}`,
            dishId: item.dishId,
            dishName: item.dishName,
            totalQuantity: 0,
            notes: item.notes,
            allergy: item.allergy,
            status: 'WAITING',
            slaDeadline: undefined,
            itemIds: [],
            items: [],
          },
          waitingItems: [],
        });
      }

      const entry = map.get(key)!;
      const itemWithTable: OrderItem = {
        ...item,
        tableNo: item.tableNo || ticket.tableNo,
      };
      entry.batch.items.push(itemWithTable);

      if (item.status === 'WAITING') {
        entry.waitingItems.push(itemWithTable);
        entry.batch.totalQuantity += item.quantity;
        entry.batch.itemIds.push(item.id);
        if (
          item.slaDeadline &&
          (!entry.batch.slaDeadline || item.slaDeadline < entry.batch.slaDeadline)
        ) {
          entry.batch.slaDeadline = item.slaDeadline;
        }
      }
    });
  });

  const result: Batch[] = [];
  map.forEach(({ batch, waitingItems }) => {
    if (waitingItems.length === 0) return;
    result.push(batch);
  });
  return result;
}

export function removeTicketById(tickets: Ticket[], ticketId: string): Ticket[] {
  return tickets.filter((t) => t.id !== ticketId);
}

export interface ScheduleTicketCompletionParams {
  ticketId: string;
  requestId: string;
  currentTickets: Ticket[];
  pendingUndoTimeout: ReturnType<typeof setTimeout> | null;
  readPending: () => PendingTicketRef | null;
  writePending: (payload: { ticketId: string; requestId: string } | null) => void;
  flushPending: () => void;
  setTickets: (updater: Ticket[] | ((prev: Ticket[]) => Ticket[])) => void;
  setUndoToast: (toast: TicketUndoToast | null) => void;
  updateTicketStatus: (
    ticketId: string,
    status: OrderItemStatus,
    requestId: string
  ) => Promise<Ticket>;
  onSyncSuccess?: (ticketId: string) => void;
  onSyncError: (err: unknown, snapshot: Ticket[]) => void;
  delayMs?: number;
}

export function scheduleTicketCompletion(params: ScheduleTicketCompletionParams): {
  timeoutId: ReturnType<typeof setTimeout>;
  snapshot: Ticket[];
} {
  const {
    ticketId,
    requestId,
    currentTickets,
    pendingUndoTimeout,
    readPending,
    writePending,
    flushPending,
    setTickets,
    setUndoToast,
    updateTicketStatus,
    onSyncSuccess,
    onSyncError,
    delayMs = 5000,
  } = params;

  let baseTickets = currentTickets;

  // Nếu trước đó có ticket khác đang chờ 5s thì flush ngay và loại bỏ khỏi danh sách trước khi ghi đè
  if (pendingUndoTimeout) {
    clearTimeout(pendingUndoTimeout);
    const prevPending = readPending();
    flushPending();
    if (
      prevPending &&
      prevPending.ticketId &&
      (prevPending.targetType === 'ticket' ||
        !prevPending.targetType ||
        (prevPending.targetType === 'item' && prevPending.completesTicket))
    ) {
      baseTickets = removeTicketById(baseTickets, prevPending.ticketId);
    }
  }

  const snapshot = structuredClone(baseTickets);

  // Optimistic Update trong cửa sổ 5s Hoàn tác
  setTickets(optimisticallyMarkTicketReady(baseTickets, ticketId));

  writePending({ ticketId, requestId });

  setUndoToast({
    id: requestId,
    message: `Đã hoàn tất ticket #${ticketId}`,
    targetType: 'ticket',
    targetId: ticketId,
    snapshot,
  });

  const timeoutId = setTimeout(async () => {
    const stillPending = readPending();
    setUndoToast(null);
    if (!stillPending || stillPending.requestId !== requestId) return;
    writePending(null);
    try {
      await updateTicketStatus(ticketId, 'READY', requestId);
      setTickets((prev) => removeTicketById(prev, ticketId));
      onSyncSuccess?.(ticketId);
    } catch (err) {
      onSyncError(err, snapshot);
    }
  }, delayMs);

  return { timeoutId, snapshot };
}

export interface ScheduleItemCompletionParams {
  ticketId: string;
  itemId: string;
  dishName: string;
  requestId: string;
  currentTickets: Ticket[];
  pendingUndoTimeout: ReturnType<typeof setTimeout> | null;
  readPending: () => PendingTicketRef | null;
  writePending: (
    payload: {
      targetType: 'item';
      ticketId: string;
      itemId: string;
      completesTicket: boolean;
      requestId: string;
    } | null
  ) => void;
  flushPending: () => void;
  setTickets: (updater: Ticket[] | ((prev: Ticket[]) => Ticket[])) => void;
  setUndoToast: (toast: TicketUndoToast | null) => void;
  updateItemStatus: (
    ticketId: string,
    itemId: string,
    status: OrderItemStatus,
    requestId: string
  ) => Promise<Ticket>;
  onTicketAutoCompleted?: (ticketId: string) => void;
  onSyncError: (err: unknown, snapshot: Ticket[]) => void;
  delayMs?: number;
}

export function scheduleItemCompletion(params: ScheduleItemCompletionParams): {
  timeoutId: ReturnType<typeof setTimeout>;
  snapshot: Ticket[];
  completesTicket: boolean;
} {
  const {
    ticketId,
    itemId,
    dishName,
    requestId,
    currentTickets,
    pendingUndoTimeout,
    readPending,
    writePending,
    flushPending,
    setTickets,
    setUndoToast,
    updateItemStatus,
    onTicketAutoCompleted,
    onSyncError,
    delayMs = 5000,
  } = params;

  let baseTickets = currentTickets;

  if (pendingUndoTimeout) {
    clearTimeout(pendingUndoTimeout);
    const prevPending = readPending();
    flushPending();
    if (
      prevPending &&
      prevPending.ticketId &&
      (prevPending.targetType === 'ticket' ||
        !prevPending.targetType ||
        (prevPending.targetType === 'item' && prevPending.completesTicket))
    ) {
      baseTickets = removeTicketById(baseTickets, prevPending.ticketId);
    }
  }

  const snapshot = structuredClone(baseTickets);
  const nextTickets = optimisticallyMarkItemReady(baseTickets, ticketId, itemId);
  const updatedTicket = nextTickets.find((t) => t.id === ticketId);
  const completesTicket = isTicketAllItemsDone(updatedTicket);

  setTickets(nextTickets);

  writePending({
    targetType: 'item',
    ticketId,
    itemId,
    completesTicket,
    requestId,
  });

  setUndoToast({
    id: requestId,
    message: completesTicket
      ? `Đã xong ${dishName} — Hoàn tất ticket #${ticketId}`
      : `Đã xong ${dishName}`,
    targetType: 'item',
    targetId: itemId,
    snapshot,
  });

  const timeoutId = setTimeout(async () => {
    const stillPending = readPending();
    setUndoToast(null);
    if (!stillPending || stillPending.requestId !== requestId) return;
    writePending(null);
    try {
      const serverTicket = await updateItemStatus(ticketId, itemId, 'READY', requestId);
      const shouldRemoveTicket = serverTicket
        ? isTicketAllItemsDone(serverTicket)
        : completesTicket;

      if (shouldRemoveTicket) {
        setTickets((prev) => removeTicketById(prev, ticketId));
        onTicketAutoCompleted?.(ticketId);
      } else {
        setTickets((prev) => prev.map((t) => (t.id === serverTicket.id ? serverTicket : t)));
      }
    } catch (err) {
      onSyncError(err, snapshot);
    }
  }, delayMs);

  return { timeoutId, snapshot, completesTicket };
}
