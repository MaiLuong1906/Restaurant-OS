import { fetchApi } from '@/lib/api-client';
import { generateIdempotencyKey } from '@/lib/utils';

export type BackendTableStatus = 'VACANT' | 'SERVING' | 'BILLING' | 'CLEANING' | 'RESERVED';

export interface TableLayoutCoordinatesDto {
  x: number;
  y: number;
  width: number;
  height: number;
  shape: 'RECTANGLE' | 'CIRCLE' | 'ROUND_VIP' | 'SQUARE' | string;
  rotation?: number;
}

export interface MergedMemberTableInfoDto {
  tableId: string;
  tableNumber: string;
  capacity?: number | null;
  originalStatus?: string | null;
}

export interface AdminTableDto {
  id: string;
  tableNumber: string;
  capacity: number;
  status: BackendTableStatus;
  currentOrderId?: string | null;
  zoneId?: string | null;
  zoneName?: string | null;
  occupiedAt?: string | null;
  mergedIntoTableId?: string | null;
  mergedIntoTableNumber?: string | null;
  mergedMemberTables?: MergedMemberTableInfoDto[] | null;
  qrCodeToken?: string | null;
  layoutCoordinates?: TableLayoutCoordinatesDto | null;
}

export interface AdminZoneDto {
  id: string;
  name: string;
  displayOrder: number;
  tableCount: number;
}

export interface AdminOrderItemDto {
  id: string;
  dishId: string;
  dishNameSnapshot: string;
  portionNameSnapshot?: string | null;
  quantity: number;
  unitPrice: number;
  status: string;
  notes?: string | null;
  sourceTableId?: string | null;
}

export interface AdminOrderDetailDto {
  id: string;
  tableId: string;
  orderCode?: string | null;
  status: string;
  totalAmount: number;
  customerNotes?: string | null;
  openedAt?: string | null;
  items: AdminOrderItemDto[];
}

export interface ZoneMutationPayload {
  name: string;
  displayOrder?: number;
}

export interface TableMutationPayload {
  tableNumber: string;
  zoneId: string;
  capacity: number;
  layoutCoordinates?: TableLayoutCoordinatesDto;
}

export interface CreateReservationPayload {
  customerName: string;
  customerPhone: string;
  guestCount: number;
  reservationTime: string;
  tableId: string;
  notes?: string;
}

export const adminFloorPlanService = {
  getZones(): Promise<AdminZoneDto[]> {
    return fetchApi<AdminZoneDto[]>('/admin/zones');
  },

  createZone(payload: ZoneMutationPayload): Promise<AdminZoneDto> {
    return fetchApi<AdminZoneDto>('/admin/zones', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  updateZone(zoneId: string, payload: ZoneMutationPayload): Promise<AdminZoneDto> {
    return fetchApi<AdminZoneDto>(`/admin/zones/${zoneId}`, {
      method: 'PUT',
      body: JSON.stringify(payload),
    });
  },

  deleteZone(zoneId: string): Promise<void> {
    return fetchApi<void>(`/admin/zones/${zoneId}`, {
      method: 'DELETE',
    });
  },

  getTables(includeAdminQr = false): Promise<AdminTableDto[]> {
    return fetchApi<AdminTableDto[]>(includeAdminQr ? '/admin/tables' : '/tables');
  },

  getOrderDetail(orderId: string): Promise<AdminOrderDetailDto> {
    return fetchApi<AdminOrderDetailDto>(`/orders/${orderId}`);
  },

  createTable(payload: TableMutationPayload): Promise<AdminTableDto> {
    return fetchApi<AdminTableDto>('/admin/tables', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  updateTable(tableId: string, payload: TableMutationPayload): Promise<AdminTableDto> {
    return fetchApi<AdminTableDto>(`/admin/tables/${tableId}`, {
      method: 'PUT',
      body: JSON.stringify(payload),
    });
  },

  deleteTable(tableId: string): Promise<void> {
    return fetchApi<void>(`/admin/tables/${tableId}`, {
      method: 'DELETE',
    });
  },

  regenerateQrToken(tableId: string): Promise<AdminTableDto> {
    return fetchApi<AdminTableDto>(`/admin/tables/${tableId}/regenerate-qr`, {
      method: 'POST',
    });
  },

  updateTableStatus(tableId: string, status: BackendTableStatus): Promise<AdminTableDto> {
    return fetchApi<AdminTableDto>(`/tables/${tableId}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status }),
    });
  },

  mergeTables(
    sourceTableIds: string[],
    targetTableId: string,
    idempotencyKey = generateIdempotencyKey()
  ): Promise<AdminTableDto[]> {
    return fetchApi<AdminTableDto[]>('/pos/invoices/merge', {
      method: 'POST',
      headers: {
        'X-Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify({
        sourceTableIds,
        targetTableId,
        idempotencyKey,
      }),
    });
  },

  splitMergedTables(
    masterTableId: string,
    memberTableIds: string[],
    idempotencyKey = generateIdempotencyKey()
  ): Promise<AdminTableDto[]> {
    return fetchApi<AdminTableDto[]>('/pos/tables/split', {
      method: 'POST',
      headers: {
        'X-Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify({
        masterTableId,
        memberTableIds,
        idempotencyKey,
      }),
    });
  },

  createReservation(
    payload: CreateReservationPayload,
    idempotencyKey = generateIdempotencyKey()
  ): Promise<unknown> {
    return fetchApi<unknown>('/reservations', {
      method: 'POST',
      headers: {
        'X-Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(payload),
    });
  },
};
