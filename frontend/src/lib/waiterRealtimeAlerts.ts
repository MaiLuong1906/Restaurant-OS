export interface WaiterRealtimeAlertPayload {
  action?: string;
  type?: string;
  message?: string;
  tableId?: string;
  tableNumber?: string;
  dishName?: string;
  nudgeCount?: number;
  tags?: string[];
  note?: string | null;
  summary?: string | null;
  paymentMethod?: string | null;
  finalAmount?: number | null;
  ratingStars?: number | null;
  comment?: string | null;
  timestamp?: string;
}

/**
 * Chuẩn hóa nội dung thông báo nổi (WaiterToast) từ STOMP /topic/waiter/alerts
 * cho cả sự kiện khách nhắc bếp (WAITER_NUDGE_ALERT) và khách gọi hỗ trợ (CUSTOMER_CALL_STAFF).
 */
export function formatWaiterRealtimeAlert(
  payload?: WaiterRealtimeAlertPayload | null
): { toastMessage: string; vibrationPattern: number[] } | null {
  if (!payload) return null;
  const action = payload.action || payload.type;

  if (action === 'WAITER_NUDGE_ALERT') {
    const alertText =
      payload.message ||
      `Bàn ${payload.tableNumber || ''} đang đợi món ${payload.dishName || ''}`.trim();
    return {
      toastMessage: `⚠️ ${alertText}`,
      vibrationPattern: [200, 100, 200],
    };
  }

  if (action === 'CUSTOMER_CALL_STAFF') {
    if (payload.message && payload.message.trim()) {
      return {
        toastMessage: `🔔 ${payload.message.trim()}`,
        vibrationPattern: [250, 100, 250],
      };
    }

    const tableLabel = payload.tableNumber?.trim() || 'Khách tại bàn';
    const parts: string[] = [];
    if (Array.isArray(payload.tags)) {
      for (const t of payload.tags) {
        if (t && t.trim()) parts.push(t.trim());
      }
    }
    if (payload.note && payload.note.trim()) {
      parts.push(payload.note.trim());
    }
    const detail =
      payload.summary?.trim() ||
      (parts.length > 0 ? parts.join(', ') : 'Cần nhân viên hỗ trợ trực tiếp');

    return {
      toastMessage: `🔔 ${tableLabel} gọi hỗ trợ: ${detail}`,
      vibrationPattern: [250, 100, 250],
    };
  }

  if (action === 'CUSTOMER_REQUEST_PAYMENT') {
    const tableLabel = payload.tableNumber?.trim() || 'Khách tại bàn';
    const text =
      payload.message?.trim() ||
      `${tableLabel} yêu cầu thanh toán${payload.paymentMethod ? ` (${payload.paymentMethod})` : ''}`;
    return {
      toastMessage: `💳 ${text}`,
      vibrationPattern: [200, 80, 200],
    };
  }

  if (action === 'NEGATIVE_REVIEW_ALERT') {
    const tableLabel = payload.tableNumber?.trim() || 'Khách hàng';
    const text =
      payload.message?.trim() ||
      `Cảnh báo đỏ: ${tableLabel} gửi đánh giá tiêu cực (${payload.ratingStars ?? '?'} sao)`;
    return {
      toastMessage: `🚨 ${text}`,
      vibrationPattern: [300, 100, 300, 100, 300],
    };
  }

  return null;
}
