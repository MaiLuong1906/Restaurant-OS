import { describe, expect, it } from 'vitest';
import { buildKdsAlerts } from '../kdsAlerts';
import type { Ticket } from '@/types';

const NOW = new Date('2026-12-21T03:00:00+07:00').getTime();

function ticket(partial: Partial<Ticket>): Ticket {
  return {
    id: 't1',
    tableId: 'table-1',
    tableNo: 'Bàn 06',
    createdAt: '2026-12-21T01:00:00+07:00',
    items: [],
    ...partial,
  };
}

describe('buildKdsAlerts', () => {
  it('nhận diện phiếu quá SLA, dị ứng và món hủy từ dữ liệu thật', () => {
    const alerts = buildKdsAlerts({
      now: NOW,
      tickets: [
        ticket({
          slaDeadline: '2026-12-21T01:15:00+07:00',
          items: [
            {
              id: 'i1',
              orderId: 'o1',
              dishId: 'd1',
              dishName: 'Phở sốt vang',
              quantity: 3,
              unitPrice: 65000,
              modifiers: [],
              allergy: 'Dị ứng đậu phộng, không lạc',
              status: 'WAITING',
              createdAt: '2026-12-21T01:00:00+07:00',
            },
            {
              id: 'i2',
              orderId: 'o1',
              dishId: 'd2',
              dishName: 'Cà Phê Muối Xứ Huế',
              quantity: 2,
              unitPrice: 45000,
              modifiers: [],
              status: 'REJECTED',
              createdAt: '2026-12-21T01:00:00+07:00',
            },
          ],
        }),
      ],
    });

    expect(alerts.map((a) => a.kind)).toEqual(['overdue', 'allergy', 'cancelled']);
    expect(alerts[0].title).toContain('Bàn 06 quá thời gian phục vụ 1 giờ 45 phút');
    expect(alerts[0].detail).toContain('3× Phở sốt vang');
    expect(alerts[1].detail).toContain('Dị ứng đậu phộng');
  });

  it('không cảnh báo phiếu trong hạn và món đã xong', () => {
    const alerts = buildKdsAlerts({
      now: NOW,
      tickets: [
        ticket({
          slaDeadline: '2026-12-21T03:30:00+07:00',
          items: [
            {
              id: 'i1',
              orderId: 'o1',
              dishId: 'd1',
              dishName: 'Bánh Cuốn Thanh Trì',
              quantity: 1,
              unitPrice: 50000,
              modifiers: [],
              status: 'WAITING',
              createdAt: '2026-12-21T02:50:00+07:00',
            },
          ],
        }),
      ],
    });
    expect(alerts).toEqual([]);
  });

  it('nhận diện món hết, món sắp hết và nguyên liệu chạm ngưỡng', () => {
    const alerts = buildKdsAlerts({
      now: NOW,
      tickets: [],
      stockItems: [
        { id: 'd-out', name: 'Nhân Trần Đá', portions: 0, manualOut: false, autoOut: true, bom: null, status: 'out' },
        { id: 'd-low', name: 'Trà Mãng Cầu Đắk Lắk', portions: 9, manualOut: false, autoOut: false, bom: null, status: 'low' },
        { id: 'd-ok', name: 'Bánh Cuốn Thanh Trì', portions: 30, manualOut: false, autoOut: false, bom: null, status: 'ok' },
      ],
      ingredients: [
        {
          id: 'ing-1',
          name: 'Mãng cầu xiêm',
          unit: 'kg',
          itemType: 'RAW',
          currentStock: 0.9,
          minimumThreshold: 1,
          openingStock: 2.25,
          importedToday: 0,
          consumedToday: 1.35,
          wastedToday: 0,
          adjustmentToday: 0,
          theoreticalStock: 0.9,
        },
      ],
    });

    expect(alerts.map((a) => a.kind)).toEqual(['dish-out', 'dish-low', 'ingredient-low']);
    expect(alerts[2].detail).toContain('Còn 0.9 kg');
  });
});
