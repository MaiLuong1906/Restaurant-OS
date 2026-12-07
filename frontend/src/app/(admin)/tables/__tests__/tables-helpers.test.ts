import { describe, expect, it } from 'vitest';
import type { AdminOrderItemDto, AdminTableDto } from '@/services/adminFloorPlanService';
import {
  buildCustomerQrUrl,
  computeBillableOrderSubtotal,
  computeStatusCounts,
  filterAdminTables,
  getElapsedMinutes,
  getMergedGroupCapacity,
  getMergedGroupLabel,
  groupOrderItemsBySourceTable,
  isTableOverdue,
} from '../tables-helpers';

const NOW = Date.parse('2026-12-07T14:00:00.000Z');

const SAMPLE_TABLES: AdminTableDto[] = [
  {
    id: 't1',
    tableNumber: 'Bàn 01',
    capacity: 4,
    status: 'VACANT',
    zoneId: 'z1',
    zoneName: 'Tầng 1',
    qrCodeToken: 'TBL-AAA111',
  },
  {
    id: 't2',
    tableNumber: 'Bàn 02',
    capacity: 6,
    status: 'SERVING',
    zoneId: 'z1',
    zoneName: 'Tầng 1',
    occupiedAt: '2026-12-07T12:15:00.000Z', // 105 phút -> quá 90p
    qrCodeToken: 'TBL-BBB222',
  },
  {
    id: 't3',
    tableNumber: 'VIP 01',
    capacity: 8,
    status: 'BILLING',
    zoneId: 'z2',
    zoneName: 'Tầng 2 VIP',
    occupiedAt: '2026-12-07T13:30:00.000Z', // 30 phút
    qrCodeToken: 'TBL-CCC333',
  },
  {
    id: 't4',
    tableNumber: 'Bàn 10',
    capacity: 2,
    status: 'CLEANING',
    zoneId: 'z1',
    zoneName: 'Tầng 1',
  },
];

describe('tables-helpers', () => {
  it('computes elapsed minutes safely and detects overdue tables >= 90m', () => {
    expect(getElapsedMinutes('2026-12-07T12:15:00.000Z', NOW)).toBe(105);
    expect(getElapsedMinutes(null, NOW)).toBe(0);
    expect(isTableOverdue(SAMPLE_TABLES[1], NOW)).toBe(true);
    expect(isTableOverdue(SAMPLE_TABLES[2], NOW)).toBe(false);
    expect(isTableOverdue(SAMPLE_TABLES[0], NOW)).toBe(false);
  });

  it('computes status counts including OVERDUE bucket', () => {
    const counts = computeStatusCounts(SAMPLE_TABLES, NOW);
    expect(counts.VACANT).toBe(1);
    expect(counts.SERVING).toBe(1);
    expect(counts.BILLING).toBe(1);
    expect(counts.CLEANING).toBe(1);
    expect(counts.RESERVED).toBe(0);
    expect(counts.OVERDUE).toBe(1);
  });

  it('filters by zone, status/overdue, and search query with numeric sorting', () => {
    const byZone = filterAdminTables(SAMPLE_TABLES, 'z1', 'ALL', '', NOW);
    expect(byZone.map((t) => t.tableNumber)).toEqual(['Bàn 01', 'Bàn 02', 'Bàn 10']);

    const overdueOnly = filterAdminTables(SAMPLE_TABLES, 'ALL', 'OVERDUE', '', NOW);
    expect(overdueOnly.map((t) => t.id)).toEqual(['t2']);

    const bySearch = filterAdminTables(SAMPLE_TABLES, 'ALL', 'ALL', 'vip', NOW);
    expect(bySearch.map((t) => t.id)).toEqual(['t3']);
  });

  it('computes integer VND billable subtotal excluding REJECTED and CANCELLED items', () => {
    const items: AdminOrderItemDto[] = [
      { id: '1', dishId: 'd1', dishNameSnapshot: 'Phở', quantity: 2, unitPrice: 65000, status: 'SERVED' },
      { id: '2', dishId: 'd2', dishNameSnapshot: 'Nem', quantity: 1, unitPrice: 45000, status: 'REJECTED' },
      { id: '3', dishId: 'd3', dishNameSnapshot: 'Trà đá', quantity: 3, unitPrice: 10000, status: 'WAITING' },
    ];
    expect(computeBillableOrderSubtotal(items)).toBe(160000);
  });

  it('builds customer QR entry URL with encoded token', () => {
    expect(buildCustomerQrUrl('http://localhost:3000/', 't1', 'TBL-AAA+1')).toBe(
      'http://localhost:3000/qr/t1?token=TBL-AAA%2B1'
    );
    expect(buildCustomerQrUrl('http://localhost:3000', 't1', null)).toBe(
      'http://localhost:3000/qr/t1'
    );
  });

  it('merges member tables into single master card and groups order items by source table', () => {
    const master: AdminTableDto = {
      id: 'm1',
      tableNumber: 'Bàn 03',
      capacity: 6,
      status: 'SERVING',
      zoneId: 'z1',
      zoneName: 'Tầng 1',
      mergedMemberTables: [{ tableId: 'm2', tableNumber: 'Bàn 04', capacity: 4 }],
    };
    const member: AdminTableDto = {
      id: 'm2',
      tableNumber: 'Bàn 04',
      capacity: 4,
      status: 'SERVING',
      zoneId: 'z1',
      zoneName: 'Tầng 1',
      mergedIntoTableId: 'm1',
      mergedIntoTableNumber: 'Bàn 03',
    };

    const filtered = filterAdminTables([master, member], 'ALL', 'ALL', 'Bàn 04', NOW);
    expect(filtered.map((t) => t.id)).toEqual(['m1']);
    expect(getMergedGroupLabel(master)).toBe('Bàn 03 + Bàn 04');
    expect(getMergedGroupCapacity(master)).toBe(10);

    const items: AdminOrderItemDto[] = [
      { id: 'i1', dishId: 'd1', dishNameSnapshot: 'Phở', quantity: 1, unitPrice: 65000, status: 'SERVED', sourceTableId: 'm1' },
      { id: 'i2', dishId: 'd2', dishNameSnapshot: 'Bún', quantity: 2, unitPrice: 50000, status: 'WAITING', sourceTableId: 'm2' },
    ];
    const groups = groupOrderItemsBySourceTable(master, items);
    expect(groups).toHaveLength(2);
    expect(groups[0]).toMatchObject({ tableId: 'm1', isMaster: true, subtotal: 65000 });
    expect(groups[1]).toMatchObject({ tableId: 'm2', isMaster: false, subtotal: 100000 });
  });
});
