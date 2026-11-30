import { Ticket, OrderItemStatus } from '@/types';

export interface PendingTicketRef {
  targetType?: 'ticket' | 'batch';
  ticketId?: string;
  requestId: string;
}

export interface TicketUndoToast {
  id: string;
  message: string;
  targetType: 'ticket';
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
    if (prevPending && prevPending.targetType !== 'batch' && prevPending.ticketId) {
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
