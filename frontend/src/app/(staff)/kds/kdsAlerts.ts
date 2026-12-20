import type {
  IngredientCountItem,
  OrderChangeAlertData,
  StockItemWithStatus,
  Ticket,
} from '@/types';

/**
 * Cảnh báo bếp tự nhận diện từ dữ liệu thật đang hiển thị trên KDS.
 * Chỉ đọc dữ liệu, không đổi trạng thái đơn hay món.
 */
export type KdsAlertKind =
  | 'overdue'
  | 'allergy'
  | 'cancelled'
  | 'order-change'
  | 'dish-out'
  | 'dish-low'
  | 'ingredient-low';

export interface KdsAlert {
  id: string;
  kind: KdsAlertKind;
  /** 1 = xử lý ngay, 2 = cần chú ý, 3 = theo dõi */
  priority: 1 | 2 | 3;
  title: string;
  detail: string;
  tableNo?: string;
  overdueMinutes?: number;
}

export interface BuildKdsAlertsInput {
  tickets: Ticket[];
  stockItems?: StockItemWithStatus[];
  ingredients?: IngredientCountItem[];
  orderChanges?: OrderChangeAlertData[];
  now?: number;
}

function formatMinutes(totalMinutes: number): string {
  if (totalMinutes < 60) return `${totalMinutes} phút`;
  const hours = Math.floor(totalMinutes / 60);
  const minutes = totalMinutes % 60;
  return minutes > 0 ? `${hours} giờ ${minutes} phút` : `${hours} giờ`;
}

function formatQuantity(value: number): string {
  return Number.isInteger(value) ? String(value) : String(Math.round(value * 100) / 100);
}

export function buildKdsAlerts({
  tickets,
  stockItems = [],
  ingredients = [],
  orderChanges = [],
  now = Date.now(),
}: BuildKdsAlertsInput): KdsAlert[] {
  const alerts: KdsAlert[] = [];
  const cancelledItemIds = new Set<string>();

  for (const ticket of tickets) {
    const waitingItems = ticket.items.filter((item) => item.status === 'WAITING');
    const activeItems = ticket.items.filter(
      (item) => item.status === 'WAITING' || item.status === 'READY'
    );

    // Phiếu quá thời gian phục vụ: còn món WAITING và đã qua hạn SLA của món/phiếu.
    if (waitingItems.length > 0) {
      const deadlines = [
        ticket.slaDeadline,
        ...waitingItems.map((item) => item.slaDeadline),
      ]
        .filter((value): value is string => Boolean(value))
        .map((value) => new Date(value).getTime())
        .filter((value) => Number.isFinite(value));
      const earliestDeadline = deadlines.length > 0 ? Math.min(...deadlines) : null;
      if (earliestDeadline !== null && earliestDeadline < now) {
        const overdueMinutes = Math.max(1, Math.floor((now - earliestDeadline) / 60000));
        alerts.push({
          id: `overdue-${ticket.id}`,
          kind: 'overdue',
          priority: 1,
          title: `${ticket.tableNo} quá thời gian phục vụ ${formatMinutes(overdueMinutes)}`,
          detail: `Món đang chờ: ${waitingItems
            .map((item) => `${item.quantity}× ${item.dishName}`)
            .join(', ')}`,
          tableNo: ticket.tableNo,
          overdueMinutes,
        });
      }
    }

    // Khách khai dị ứng trên món còn phải làm/phục vụ.
    const allergyItems = activeItems.filter((item) => item.allergy?.trim());
    if (allergyItems.length > 0) {
      const allergyNotes = [...new Set(allergyItems.map((item) => item.allergy!.trim()))];
      alerts.push({
        id: `allergy-${ticket.id}`,
        kind: 'allergy',
        priority: 1,
        title: `${ticket.tableNo} có cảnh báo dị ứng`,
        detail: `${allergyNotes.join('; ')} — món: ${allergyItems
          .map((item) => `${item.quantity}× ${item.dishName}`)
          .join(', ')}`,
        tableNo: ticket.tableNo,
      });
    }

    // Món đã bị hủy trong phiếu.
    for (const item of ticket.items.filter((i) => i.status === 'REJECTED')) {
      cancelledItemIds.add(item.id);
      alerts.push({
        id: `cancelled-${item.id}`,
        kind: 'cancelled',
        priority: 2,
        title: `${ticket.tableNo} đã hủy món ${item.dishName}`,
        detail: `Số lượng hủy: ${item.quantity}`,
        tableNo: ticket.tableNo,
      });
    }
  }

  // Thay đổi đơn chưa xác nhận (hủy món / sửa ghi chú) từ hệ thống.
  for (const change of orderChanges) {
    if (change.acknowledged) continue;
    if (change.variant === 'CANCEL_ITEM') {
      if (cancelledItemIds.has(change.itemId)) continue;
      alerts.push({
        id: `cancelled-change-${change.id}`,
        kind: 'cancelled',
        priority: 1,
        title: `${change.tableNo} yêu cầu hủy món ${change.dishName}`,
        detail: change.reason?.trim()
          ? `Số lượng: ${change.quantity} — lý do: ${change.reason.trim()}`
          : `Số lượng: ${change.quantity}`,
        tableNo: change.tableNo,
      });
    } else {
      alerts.push({
        id: `order-change-${change.id}`,
        kind: 'order-change',
        priority: 2,
        title: `${change.tableNo} thay đổi ghi chú món ${change.dishName}`,
        detail: change.reason?.trim() || 'Khách/nhân viên vừa sửa ghi chú món, cần kiểm tra lại phiếu.',
        tableNo: change.tableNo,
      });
    }
  }

  // Món hết / sắp hết khẩu phần.
  for (const item of stockItems) {
    if (item.status === 'out') {
      alerts.push({
        id: `dish-out-${item.id}`,
        kind: 'dish-out',
        priority: 1,
        title: `Món ${item.name} đã hết`,
        detail: 'Còn 0 phần, món đang bị khóa gọi thêm.',
      });
    } else if (item.status === 'low') {
      alerts.push({
        id: `dish-low-${item.id}`,
        kind: 'dish-low',
        priority: 2,
        title: `Món ${item.name} sắp hết`,
        detail: `Còn ${item.portions} phần.`,
      });
    }
  }

  // Nguyên liệu chạm ngưỡng tối thiểu.
  for (const ingredient of ingredients) {
    if (ingredient.minimumThreshold > 0 && ingredient.currentStock <= ingredient.minimumThreshold) {
      alerts.push({
        id: `ingredient-low-${ingredient.id}`,
        kind: 'ingredient-low',
        priority: 2,
        title: `Nguyên liệu ${ingredient.name} chạm ngưỡng tối thiểu`,
        detail: `Còn ${formatQuantity(ingredient.currentStock)} ${ingredient.unit}, ngưỡng tối thiểu ${formatQuantity(ingredient.minimumThreshold)} ${ingredient.unit}.`,
      });
    }
  }

  return alerts.sort((a, b) => {
    if (a.priority !== b.priority) return a.priority - b.priority;
    return (b.overdueMinutes ?? 0) - (a.overdueMinutes ?? 0);
  });
}

export const KDS_ALERT_PRIORITY_LABEL: Record<KdsAlert['priority'], string> = {
  1: 'Xử lý ngay',
  2: 'Cần chú ý',
  3: 'Theo dõi',
};
