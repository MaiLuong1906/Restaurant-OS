import {
  Ticket,
  OrderItem,
  OrderItemStatus,
  OrderChangeAlertData,
  DishAvailability,
  WasteDishOption,
  WasteTodayStats,
  WasteLogEntry,
  CreateWasteLogRequest,
} from '../../types';
import { fetchApi } from '../../lib/api-client';
import { generateIdempotencyKey } from '../../lib/utils';
import { KdsService } from './KdsService';

export class ApiKdsService implements KdsService {
  async getTickets(): Promise<Ticket[]> {
    return fetchApi<Ticket[]>('/kds/tickets');
  }

  async getTicketById(ticketId: string): Promise<Ticket> {
    return fetchApi<Ticket>(`/kds/tickets/${ticketId}`);
  }

  async updateTicketStatus(
    ticketId: string,
    _status: OrderItemStatus,
    idempotencyKey: string
  ): Promise<Ticket> {
    // K3 gửi body {}; field status là field chết trên BE, không gửi status khác READY
    return fetchApi<Ticket>(`/kds/tickets/${ticketId}/complete`, {
      method: 'PATCH',
      headers: idempotencyKey ? { 'X-Request-ID': idempotencyKey } : undefined,
      body: JSON.stringify({}),
    });
  }

  async updateItemStatus(
    ticketId: string,
    itemId: string,
    status: OrderItemStatus,
    idempotencyKey: string,
    reason?: string
  ): Promise<Ticket> {
    if (status !== 'READY' && status !== 'REJECTED') {
      throw new Error('Bếp chỉ được phép cập nhật trạng thái món sang READY hoặc REJECTED');
    }

    const trimmedReason = reason?.trim();
    if (status === 'REJECTED') {
      if (!trimmedReason || trimmedReason.length < 5 || trimmedReason.length > 200) {
        throw new Error('Lý do từ chối là bắt buộc và phải từ 5 đến 200 ký tự');
      }
    }

    await fetchApi<OrderItem>(`/kds/items/${itemId}/status`, {
      method: 'PATCH',
      headers: idempotencyKey ? { 'X-Request-ID': idempotencyKey } : undefined,
      body: JSON.stringify({
        status,
        ...(trimmedReason !== undefined ? { reason: trimmedReason } : {}),
      }),
    });

    return this.getTicketById(ticketId);
  }

  async completeBatch(itemIds: string[], idempotencyKey: string): Promise<Ticket[]> {
    return fetchApi<Ticket[]>('/kds/batches/complete', {
      method: 'POST',
      headers: idempotencyKey ? { 'X-Request-ID': idempotencyKey } : undefined,
      body: JSON.stringify({ itemIds }),
    });
  }

  async getPendingOrderChanges(): Promise<OrderChangeAlertData[]> {
    return [];
  }

  async acknowledgeOrderChange(
    _alertId: string,
    _idempotencyKey?: string
  ): Promise<{ alert: OrderChangeAlertData; ticket: Ticket }> {
    throw new Error('acknowledgeOrderChange chưa được hỗ trợ ở live mode');
  }

  async deferOrderChange(_alertId: string): Promise<void> {
    // No-op
  }

  async listDishAvailability(): Promise<DishAvailability[]> {
    return [];
  }

  async markSoldOut(_dishId: string, _idempotencyKey: string): Promise<DishAvailability> {
    throw new Error('markSoldOut chưa được hỗ trợ ở live mode');
  }

  async reopenDish(
    _dishId: string,
    _quantity: number,
    _idempotencyKey: string
  ): Promise<DishAvailability> {
    throw new Error('reopenDish chưa được hỗ trợ ở live mode');
  }

  async getWasteDishOptions(): Promise<WasteDishOption[]> {
    const data = await fetchApi<
      Array<{ dishId: string; dishName: string; stockQuantity?: number | null }>
    >('/kds/wastages/dish-options');

    return (data || []).map((d) => ({
      dishId: String(d.dishId),
      dishName: d.dishName,
      stockQuantity: typeof d.stockQuantity === 'number' ? d.stockQuantity : 99,
    }));
  }

  async getWasteTodayStats(): Promise<WasteTodayStats> {
    const res = await fetchApi<{
      items?: unknown[];
      totalQuantity?: number;
      logCount?: number;
      portionCount?: number;
    }>('/kds/wastages/today');

    return {
      logCount: typeof res?.logCount === 'number' ? res.logCount : (res?.items?.length ?? 0),
      portionCount:
        typeof res?.portionCount === 'number' ? res.portionCount : (res?.totalQuantity ?? 0),
    };
  }

  async createWasteLog(req: CreateWasteLogRequest): Promise<WasteLogEntry> {
    if (!Number.isInteger(req.quantity) || req.quantity < 1) {
      throw new Error('Số lượng hao hụt phải là số nguyên lớn hơn hoặc bằng 1');
    }

    const trimmedReason = (req.reason || '').trim();
    if (trimmedReason.length < 5 || trimmedReason.length > 200) {
      throw new Error('Lý do hao hụt là bắt buộc và phải từ 5 đến 200 ký tự');
    }

    const trimmedNote = req.note?.trim();
    if (trimmedReason === 'Lý do khác') {
      if (!trimmedNote || trimmedNote.length < 5 || trimmedNote.length > 200) {
        throw new Error('Ghi chú cho "Lý do khác" là bắt buộc và phải từ 5 đến 200 ký tự');
      }
    } else if (trimmedNote && trimmedNote.length > 200) {
      throw new Error('Ghi chú không được vượt quá 200 ký tự');
    }

    const idempotencyKey = req.idempotencyKey || generateIdempotencyKey();

    const res = await fetchApi<{
      id: string;
      dishId: string;
      dishName?: string;
      quantity: number;
      reason: string;
      note?: string | null;
      idempotencyKey?: string;
      recordedBy?: string;
      recordedAt?: string;
    }>('/kds/wastages', {
      method: 'POST',
      headers: {
        'X-Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify({
        dishId: req.dishId,
        quantity: req.quantity,
        reason: trimmedReason,
        ...(trimmedNote ? { note: trimmedNote } : {}),
      }),
    });

    return {
      id: String(res.id),
      dishId: String(res.dishId),
      dishName: res.dishName || '',
      quantity: res.quantity,
      reason: res.reason as WasteLogEntry['reason'],
      note: res.note ?? trimmedNote,
      recordedById: req.recordedById || res.recordedBy || '',
      recordedByName: req.recordedByName || res.recordedBy || '',
      recordedByRole: req.recordedByRole || 'CHEF',
      recordedAt: res.recordedAt || new Date().toISOString(),
      idempotencyKey: res.idempotencyKey || idempotencyKey,
    };
  }
}

