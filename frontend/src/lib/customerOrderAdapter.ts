import type { OrderItemStatus } from '../types';
import {
  FALLBACK_DISH_IMAGE,
  type PlacedBatch,
  type PlacedBatchItem,
} from './customer-menu-data';
import type {
  CustomerOrderResponse,
  CustomerOrderItemResponse,
} from '../services/customerMenuService';

/**
 * Ánh xạ trạng thái món từ Backend (WAITING, COOKING, READY, SERVED, CANCELLED)
 * sang OrderItemStatus của Frontend (WAITING, READY, SERVED, REJECTED).
 */
export function mapBackendStatusToItemStatus(backendStatus?: string | null): OrderItemStatus {
  const normalized = (backendStatus || '').toUpperCase().trim();
  switch (normalized) {
    case 'SERVED':
      return 'SERVED';
    case 'READY':
      return 'READY';
    case 'CANCELLED':
    case 'REJECTED':
      return 'REJECTED';
    case 'WAITING':
    case 'COOKING':
    default:
      return 'WAITING';
  }
}

/**
 * Trích xuất ETA Text thân thiện cho khách hàng
 */
export function getEtaText(status: OrderItemStatus, slaDeadline?: string | null): string {
  switch (status) {
    case 'SERVED':
      return 'Đã phục vụ tại bàn';
    case 'READY':
      return 'Bếp nấu xong · Đang mang ra';
    case 'REJECTED':
      return 'Món đã hủy';
    case 'WAITING':
    default: {
      if (slaDeadline) {
        const deadlineMs = new Date(slaDeadline).getTime();
        if (!isNaN(deadlineMs)) {
          const remainingMinutes = Math.round((deadlineMs - Date.now()) / 60_000);
          if (remainingMinutes > 0) {
            return `Dự kiến: ~${remainingMinutes} phút`;
          }
        }
      }
      return 'Bếp đang chế biến';
    }
  }
}

/**
 * Chuyển đổi và đồng bộ CustomerOrderResponse từ Backend thành PlacedBatch[]
 * phục vụ cả trang Theo dõi tiến độ (/orders) lẫn trang Hóa đơn (/checkout).
 */
export function syncOrderResponseToBatches(
  order?: CustomerOrderResponse | null,
  existingBatches?: PlacedBatch[],
  dishImageMap?: Map<string, string> | Record<string, string>
): PlacedBatch[] {
  if (!order || !Array.isArray(order.items) || order.items.length === 0) {
    return [];
  }

  // Tạo map tra cứu imageUrl từ existingBatches để giữ nguyên ảnh đẹp cho món đã tải trước đó
  const imageMap = new Map<string, string>();
  if (existingBatches && existingBatches.length > 0) {
    for (const batch of existingBatches) {
      for (const it of batch.items) {
        if (it.imageUrl && it.imageUrl !== FALLBACK_DISH_IMAGE) {
          imageMap.set(it.dishId, it.imageUrl);
          imageMap.set(it.id, it.imageUrl);
        }
      }
    }
  }

  // Sắp xếp items theo thời gian tạo tăng dần
  const sortedItems = [...order.items].sort((a, b) => {
    const timeA = a.createdAt ? new Date(a.createdAt).getTime() : 0;
    const timeB = b.createdAt ? new Date(b.createdAt).getTime() : 0;
    return timeA - timeB;
  });

  // Gom các items thành từng mẻ (Batch) dựa trên lượt gửi (trong vòng 3 giây cùng 1 request coi như cùng 1 mẻ)
  const itemGroups: CustomerOrderItemResponse[][] = [];
  let currentGroup: CustomerOrderItemResponse[] = [];
  let lastGroupTime = 0;

  for (const item of sortedItems) {
    const itemTime = item.createdAt ? new Date(item.createdAt).getTime() : 0;
    if (currentGroup.length === 0 || Math.abs(itemTime - lastGroupTime) <= 3_000) {
      currentGroup.push(item);
    } else {
      itemGroups.push(currentGroup);
      currentGroup = [item];
    }
    lastGroupTime = itemTime;
  }
  if (currentGroup.length > 0) {
    itemGroups.push(currentGroup);
  }

  const batches: PlacedBatch[] = itemGroups.map((group, groupIdx) => {
    const batchNumber = groupIdx + 1;
    const firstItem = group[0];
    const createdDate = firstItem.createdAt ? new Date(firstItem.createdAt) : new Date();
    const timeStr = !isNaN(createdDate.getTime())
      ? createdDate.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' })
      : '--:--';

    const title =
      itemGroups.length === 1
        ? `Đơn Gọi Món (${timeStr})`
        : `Đợt ${batchNumber} (${timeStr})`;

    const batchItems: PlacedBatchItem[] = group.map((item) => {
      const frontendStatus = mapBackendStatusToItemStatus(item.status);
      const fromDishCatalog = dishImageMap instanceof Map
        ? dishImageMap.get(item.dishId)
        : dishImageMap?.[item.dishId];

      const rawImage =
        item.imageUrl ||
        fromDishCatalog ||
        imageMap.get(item.dishId) ||
        imageMap.get(item.id);

      const imageUrl =
        rawImage && rawImage.trim() ? rawImage : FALLBACK_DISH_IMAGE;

      const description =
        item.notes ||
        (item.portionNameSnapshot ? `Phần: ${item.portionNameSnapshot}` : 'Chế biến chuẩn vị Phố Cổ');

      return {
        id: item.id,
        dishId: item.dishId,
        dishName: item.dishNameSnapshot || 'Món ăn',
        description,
        imageUrl,
        unitLabel: `${item.quantity} phần`,
        quantity: item.quantity,
        unitPrice: Math.round(item.unitPrice || 0), // VND integer
        status: frontendStatus,
        cookingNote: item.notes || undefined,
        etaText: getEtaText(frontendStatus, item.slaDeadline),
        expedited: Boolean(item.isExpedited),
        createdAt: item.createdAt,
        slaDeadline: item.slaDeadline ?? null,
        nudgeCount: item.nudgeCount ?? 0,
        lastNudgedAt: item.lastNudgedAt ?? null,
      };
    });

    const isCompleted =
      batchItems.length > 0 &&
      batchItems.every((it) => it.status === 'SERVED' || it.status === 'REJECTED');

    return {
      id: `batch-${order.id}-${batchNumber}`,
      batchNumber,
      title,
      submittedAt: timeStr,
      isCompleted,
      items: batchItems,
    };
  });

  // Đảo ngược thứ tự để mẻ mới nhất hiển thị ở đầu danh sách (index 0) cho UI
  return batches.reverse();
}
