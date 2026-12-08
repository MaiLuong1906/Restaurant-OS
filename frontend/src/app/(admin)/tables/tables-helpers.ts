import type {
  AdminOrderItemDto,
  AdminTableDto,
  BackendTableStatus,
} from '@/services/adminFloorPlanService';

export type TableFilterStatus = 'ALL' | BackendTableStatus | 'OVERDUE';

export const OVERDUE_THRESHOLD_MINUTES = 90;

export const TABLE_STATUS_META: Record<
  BackendTableStatus,
  {
    label: string;
    shortLabel: string;
    dotClass: string;
    borderClass: string;
    badgeClass: string;
  }
> = {
  VACANT: {
    label: 'Trống',
    shortLabel: 'Trống',
    dotClass: 'bg-emerald-600',
    borderClass: 'border-l-4 border-l-emerald-600',
    badgeClass: 'bg-emerald-50 text-emerald-800 border-emerald-200',
  },
  RESERVED: {
    label: 'Đã đặt trước',
    shortLabel: 'Đã đặt',
    dotClass: 'bg-sky-600',
    borderClass: 'border-l-4 border-l-sky-600 bg-sky-50/20',
    badgeClass: 'bg-sky-50 text-sky-800 border-sky-200',
  },
  SERVING: {
    label: 'Đang phục vụ',
    shortLabel: 'Đang dùng',
    dotClass: 'bg-amber-500',
    borderClass: 'border-l-4 border-l-amber-500',
    badgeClass: 'bg-amber-50 text-amber-800 border-amber-200',
  },
  BILLING: {
    label: 'Chờ thanh toán',
    shortLabel: 'Chờ TT',
    dotClass: 'bg-ops-brand',
    borderClass: 'border-l-4 border-l-ops-brand bg-rose-50/20',
    badgeClass: 'bg-rose-50 text-ops-brand border-rose-200',
  },
  CLEANING: {
    label: 'Đang dọn',
    shortLabel: 'Đang dọn',
    dotClass: 'bg-stone-400',
    borderClass: 'border-l-4 border-l-stone-400 bg-stone-50',
    badgeClass: 'bg-stone-100 text-stone-700 border-stone-200',
  },
};

export function getElapsedMinutes(occupiedAt?: string | null, nowMs = Date.now()): number {
  if (!occupiedAt) return 0;
  const parsed = Date.parse(occupiedAt);
  if (Number.isNaN(parsed)) return 0;
  const diffMinutes = Math.floor((nowMs - parsed) / 60000);
  return diffMinutes > 0 ? diffMinutes : 0;
}

export function isTableOverdue(
  table: Pick<AdminTableDto, 'status' | 'occupiedAt'>,
  nowMs = Date.now(),
  thresholdMinutes = OVERDUE_THRESHOLD_MINUTES
): boolean {
  if (table.status !== 'SERVING' && table.status !== 'BILLING') {
    return false;
  }
  return getElapsedMinutes(table.occupiedAt, nowMs) >= thresholdMinutes;
}

export function computeStatusCounts(tables: AdminTableDto[], nowMs = Date.now()) {
  const counts: Record<BackendTableStatus | 'OVERDUE', number> = {
    VACANT: 0,
    RESERVED: 0,
    SERVING: 0,
    BILLING: 0,
    CLEANING: 0,
    OVERDUE: 0,
  };

  for (const t of tables) {
    if (t.status in counts) {
      counts[t.status] += 1;
    }
    if (isTableOverdue(t, nowMs)) {
      counts.OVERDUE += 1;
    }
  }

  return counts;
}

export function getMergedGroupLabel(table: AdminTableDto): string {
  const members = table.mergedMemberTables ?? [];
  if (members.length === 0) return table.tableNumber;
  return [table.tableNumber, ...members.map((m) => m.tableNumber)].join(' + ');
}

export function getMergedGroupCapacity(table: AdminTableDto): number {
  const members = table.mergedMemberTables ?? [];
  const memberCap = members.reduce((sum, m) => sum + (m.capacity ?? 0), 0);
  return table.capacity + memberCap;
}

export interface OrderItemTableGroup {
  tableId: string;
  tableNumber: string;
  isMaster: boolean;
  items: AdminOrderItemDto[];
  subtotal: number;
}

export function groupOrderItemsBySourceTable(
  table: AdminTableDto,
  items: AdminOrderItemDto[]
): OrderItemTableGroup[] {
  const members = table.mergedMemberTables ?? [];
  const nameById = new Map<string, string>();
  nameById.set(table.id, table.tableNumber);
  for (const m of members) {
    nameById.set(m.tableId, m.tableNumber);
  }

  const buckets = new Map<string, AdminOrderItemDto[]>();
  buckets.set(table.id, []);
  for (const m of members) {
    buckets.set(m.tableId, []);
  }

  for (const item of items) {
    const key = item.sourceTableId && nameById.has(item.sourceTableId) ? item.sourceTableId : table.id;
    const list = buckets.get(key) ?? [];
    list.push(item);
    buckets.set(key, list);
  }

  const groups: OrderItemTableGroup[] = [];
  for (const [tid, groupItems] of buckets.entries()) {
    if (groupItems.length === 0 && members.length === 0) continue;
    groups.push({
      tableId: tid,
      tableNumber: nameById.get(tid) ?? table.tableNumber,
      isMaster: tid === table.id,
      items: groupItems,
      subtotal: computeBillableOrderSubtotal(groupItems),
    });
  }

  return groups;
}

export function filterAdminTables(
  tables: AdminTableDto[],
  activeZoneId: string,
  statusFilter: TableFilterStatus,
  searchQuery: string,
  nowMs = Date.now()
): AdminTableDto[] {
  const normalizedQuery = searchQuery.trim().toLowerCase();
  const tableIds = new Set(tables.map((t) => t.id));

  return tables
    .filter((t) => {
      // Ẩn bàn thành viên đã gộp vào bàn chính để hiển thị thành 1 thẻ gộp duy nhất
      if (t.mergedIntoTableId && tableIds.has(t.mergedIntoTableId)) {
        return false;
      }
      if (activeZoneId !== 'ALL' && t.zoneId !== activeZoneId) {
        return false;
      }
      if (statusFilter === 'OVERDUE') {
        if (!isTableOverdue(t, nowMs)) return false;
      } else if (statusFilter !== 'ALL' && t.status !== statusFilter) {
        return false;
      }
      if (normalizedQuery) {
        const memberNames = (t.mergedMemberTables ?? []).map((m) => m.tableNumber).join(' ');
        const hay = `${t.tableNumber} ${memberNames} ${t.zoneName ?? ''}`.toLowerCase();
        if (!hay.includes(normalizedQuery)) return false;
      }
      return true;
    })
    .sort((a, b) => a.tableNumber.localeCompare(b.tableNumber, 'vi', { numeric: true }));
}

export function computeBillableOrderSubtotal(items: AdminOrderItemDto[]): number {
  return items
    .filter((item) => item.status !== 'REJECTED' && item.status !== 'CANCELLED')
    .reduce((sum, item) => sum + Math.round(item.unitPrice) * item.quantity, 0);
}

export function buildCustomerQrUrl(
  origin: string,
  tableId: string,
  qrCodeToken?: string | null
): string {
  const cleanOrigin = origin.replace(/\/+$/, '');
  if (!qrCodeToken) {
    return `${cleanOrigin}/qr/${tableId}`;
  }
  return `${cleanOrigin}/qr/${tableId}?token=${encodeURIComponent(qrCodeToken)}`;
}
