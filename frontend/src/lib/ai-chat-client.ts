import {
  AiChatService,
  SendMessageParams,
  ChatStreamEvent,
  AiChatMode,
  DishCardData,
  BookingCardData,
  VoucherCardData,
  LocationCardData,
} from './ai-chat-contract';
import { mockAiChatService } from './ai-chat-mock';

const SESSION_STORAGE_KEY = 'phoco_ai_session_id';

const FALLBACK_DISH_IMAGE = '/images/dishes/d1.jpg';

function formatVnd(amount: number): string {
  return new Intl.NumberFormat('vi-VN', {
    style: 'currency',
    currency: 'VND',
    maximumFractionDigits: 0,
  }).format(amount);
}

function mapDishPayload(raw: Record<string, unknown>): DishCardData {
  return {
    id: String(raw.dish_id || raw.id || 'dish-unknown'),
    name: String(raw.name || 'Món ăn đặc sản'),
    price: typeof raw.price === 'number' ? Math.round(raw.price) : 0,
    description:
      String(raw.description || (raw.available ? 'Đang phục vụ sẵn sàng' : 'Món ngon nổi bật')),
    imageUrl: String(raw.imageUrl || raw.image_url || FALLBACK_DISH_IMAGE),
    badge: raw.badge && String(raw.badge) !== 'Bán chạy' ? String(raw.badge) : undefined,
  };
}

function mapBookingPayload(raw: Record<string, unknown>): BookingCardData {
  return {
    bookingCode: raw.booking_code ? String(raw.booking_code) : undefined,
    tableId: raw.table_id ? String(raw.table_id) : undefined,
    guestName: raw.name || raw.guestName ? String(raw.name || raw.guestName) : undefined,
    phone: raw.phone_masked || raw.phone ? String(raw.phone_masked || raw.phone) : undefined,
    date: String(raw.date || 'Hôm nay'),
    time: String(raw.time || '19:00'),
    partySize: Number(raw.party_size || raw.partySize || 2),
    status: String(raw.status || 'CONFIRMED'),
    note: raw.note ? String(raw.note) : undefined,
    isSample: false,
  };
}

function mapVoucherPayload(raw: Record<string, unknown>): VoucherCardData {
  const discountVnd = typeof raw.discount_vnd === 'number' ? raw.discount_vnd : 0;
  const minOrderVnd = typeof raw.min_order_vnd === 'number' ? raw.min_order_vnd : 0;

  return {
    code: String(raw.code || 'PHOCO'),
    title: String(raw.title || raw.code || 'Ưu đãi ẩm thực Phố Cổ'),
    discountText: raw.discountText
      ? String(raw.discountText)
      : discountVnd > 0
        ? `Giảm ${formatVnd(discountVnd)}`
        : 'Ưu đãi đặc biệt',
    conditions: raw.conditions
      ? String(raw.conditions)
      : raw.description
        ? String(raw.description)
        : minOrderVnd > 0
          ? `Áp dụng cho đơn từ ${formatVnd(minOrderVnd)}`
          : 'Áp dụng khi dùng bữa tại nhà hàng',
    validUntil: String(raw.expiry || raw.validUntil || '31/12/2026'),
    isSample: false,
  };
}

/** Chuan hoa de khop dia chi ke ca khi AI phat NBSP giua cac tu. */
export function textMentionsRestaurantAddress(text: string): boolean {
  const norm = text
    .normalize('NFKC')
    .replace(/\s+/g, ' ')
    .replace(/\*\*/g, '')
    .toLowerCase();
  const plain = norm.normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd');
  return norm.includes('12 hàng bè') || plain.includes('12 hang be');
}

export const FALLBACK_LOCATION_CARD: LocationCardData = {
  name: 'Phố Cổ',
  address: '12 Hàng Bè, Hoàn Kiếm, Hà Nội',
  mapsUrl:
    'https://www.google.com/maps/search/?api=1&query=12+H%C3%A0ng+B%C3%A8%2C+Ho%C3%A0n+Ki%E1%BA%BFm%2C+H%C3%A0+N%E1%BB%99i',
};

function mapLocationPayload(raw: Record<string, unknown>): LocationCardData {
  return {
    name: String(raw.name || 'Phố Cổ'),
    address: String(raw.address || '12 Hàng Bè, Hoàn Kiếm, Hà Nội'),
    mapsUrl: String(
      raw.maps_url ||
        raw.mapsUrl ||
        'https://www.google.com/maps/search/?api=1&query=12+H%C3%A0ng+B%C3%A8%2C+Ho%C3%A0n+Ki%E1%BA%BFm%2C+H%C3%A0+N%E1%BB%99i'
    ),
  };
}

/**
 * Phân tích và chuyển đổi một SSE block (event + data) thành ChatStreamEvent
 */
export function parseSseBlock(block: string): ChatStreamEvent | null {
  const lines = block.split('\n');
  let eventType = '';
  const dataLines: string[] = [];

  for (const rawLine of lines) {
    const line = rawLine.replace(/\r$/, '');
    if (line.startsWith('event:')) {
      eventType = line.slice(6).trim();
    } else if (line.startsWith('data:')) {
      const value = line.startsWith('data: ') ? line.slice(6) : line.slice(5);
      dataLines.push(value);
    }
  }

  const rawData = dataLines.join('\n');
  if (!eventType && !rawData) {
    return null;
  }

  if (rawData === '[DONE]' || eventType === 'done') {
    return { type: 'done' };
  }

  if (eventType === 'text') {
    return { type: 'text', text: rawData };
  }

  if (eventType === 'error') {
    return { type: 'error', message: rawData || 'Đã có lỗi xảy ra' };
  }

  if (eventType === 'dish_card') {
    try {
      const parsedJson = JSON.parse(rawData);
      return { type: 'dish_card', dish: mapDishPayload(parsedJson) };
    } catch {
      return null;
    }
  }

  if (eventType === 'booking_card') {
    try {
      const parsedJson = JSON.parse(rawData);
      return { type: 'booking_card', booking: mapBookingPayload(parsedJson) };
    } catch {
      return null;
    }
  }

  if (eventType === 'voucher_card') {
    try {
      const parsedJson = JSON.parse(rawData);
      return { type: 'voucher_card', voucher: mapVoucherPayload(parsedJson) };
    } catch {
      return null;
    }
  }

  if (eventType === 'location_card') {
    try {
      const parsedJson = JSON.parse(rawData);
      return { type: 'location_card', location: mapLocationPayload(parsedJson) };
    } catch {
      return null;
    }
  }

  // Fallback nếu không có event header rõ ràng nhưng data có JSON type
  try {
    const parsed = JSON.parse(rawData);
    if (parsed.type === 'dish_card' && parsed.dish) {
      return { type: 'dish_card', dish: mapDishPayload(parsed.dish) };
    }
    if (parsed.type === 'booking_card' && parsed.booking) {
      return { type: 'booking_card', booking: mapBookingPayload(parsed.booking) };
    }
    if (parsed.type === 'voucher_card' && parsed.voucher) {
      return { type: 'voucher_card', voucher: mapVoucherPayload(parsed.voucher) };
    }
    if (parsed.type === 'location_card' && parsed.location) {
      return { type: 'location_card', location: mapLocationPayload(parsed.location) };
    }
    if (parsed.type === 'done') {
      return { type: 'done' };
    }
    if (parsed.type === 'text' && typeof parsed.text === 'string') {
      return { type: 'text', text: parsed.text };
    }
  } catch {
    // Không phải JSON
  }

  return null;
}

/**
 * Mã phiên chat chỉ giữ trong bộ nhớ của lần tải trang hiện tại.
 * Tải lại trang, mở tab mới hoặc nhân bản tab đều tạo phiên mới; tuyệt đối
 * không lưu vào localStorage/sessionStorage vì hai nơi đó giữ hoặc sao chép
 * mã phiên cũ sang lần truy cập sau.
 */
let memorySessionId: string | null = null;

function clearLegacySessionStorage(): void {
  try {
    localStorage.removeItem(SESSION_STORAGE_KEY);
  } catch {
    // bỏ qua nếu localStorage bị chặn
  }
  try {
    sessionStorage.removeItem(SESSION_STORAGE_KEY);
  } catch {
    // bỏ qua nếu sessionStorage bị chặn
  }
}

function createSessionId(): string {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) {
    return crypto.randomUUID();
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === 'x' ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

export function getOrCreateSessionId(): string {
  if (typeof window === 'undefined') {
    return '00000000-0000-4000-8000-000000000000';
  }
  clearLegacySessionStorage();
  if (!memorySessionId) {
    memorySessionId = createSessionId();
  }
  return memorySessionId;
}

/** Tạo phiên hoàn toàn mới cho nút "Phiên mới". */
export function createNewSessionId(): string {
  clearLegacySessionStorage();
  memorySessionId = createSessionId();
  return memorySessionId;
}

/** Xóa trạng thái phiên cũ phía AI; lỗi mạng không chặn giao diện. */
export async function resetAiChatSession(sessionId: string): Promise<void> {
  if (!sessionId) return;
  const endpointUrl = process.env.NEXT_PUBLIC_AI_CHAT_URL || '/api/v1/chat';
  try {
    await fetch(`${endpointUrl.replace(/\/$/, '')}/reset`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ session_id: sessionId }),
      keepalive: true,
    });
  } catch {
    // Phiên mới đã có mã khác nên thông tin cũ không còn được dùng lại.
  }
}

/**
 * Thời gian chờ tối đa (ms) để nhận event đầu tiên từ AI live trước khi abort & fallback mock
 */
export const LIVE_FIRST_TOKEN_TIMEOUT_MS = 30_000;

export const LIVE_FALLBACK_NOTICE =
  'Dạ em xin lỗi, hệ thống đang bận nên em chưa trả lời được ngay ạ. Quý khách vui lòng thử lại sau ít phút hoặc gọi hotline 0979880454 để được hỗ trợ trực tiếp nhé!';

/**
 * Client kết nối SSE Live (có timeout token đầu 30s + fallback mock khi chưa nhận event nào)
 */
export const liveAiChatService: AiChatService = {
  async sendMessage({ sessionId, message, onEvent, onError, onDone }: SendMessageParams) {
    const endpointUrl =
      process.env.NEXT_PUBLIC_AI_CHAT_URL || '/api/v1/chat';

    const controller = new AbortController();
    let gotEvent = false;
    let timeoutId: ReturnType<typeof setTimeout> | null = setTimeout(() => {
      controller.abort();
    }, LIVE_FIRST_TOKEN_TIMEOUT_MS);

    const clearFirstTokenTimeout = () => {
      if (timeoutId !== null) {
        clearTimeout(timeoutId);
        timeoutId = null;
      }
    };

    try {
      const response = await fetch(endpointUrl, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Accept: 'text/event-stream',
        },
        body: JSON.stringify({
          session_id: sessionId,
          message,
        }),
        signal: controller.signal,
      });

      if (!response.ok) {
        throw new Error(`HTTP error! status: ${response.status}`);
      }

      if (!response.body) {
        throw new Error('ReadableStream not supported on this browser');
      }

      const reader = response.body.getReader();
      const decoder = new TextDecoder('utf-8');
      let buffer = '';
      let seenText = '';
      let sawLocationCard = false;
      const emitEvent = (event: ChatStreamEvent) => {
        if (event.type === 'text') seenText += event.text;
        if (event.type === 'location_card') sawLocationCard = true;
        if (
          event.type === 'done' &&
          !sawLocationCard &&
          textMentionsRestaurantAddress(seenText)
        ) {
          sawLocationCard = true;
          onEvent({ type: 'location_card', location: FALLBACK_LOCATION_CARD });
        }
        onEvent(event);
      };

      while (true) {
        const { done, value } = await reader.read();
        if (done) break;

        buffer += decoder.decode(value, { stream: true });
        const blocks = buffer.split(/\r?\n\r?\n/);
        buffer = blocks.pop() || '';

        for (const block of blocks) {
          const event = parseSseBlock(block);
          if (event) {
            gotEvent = true;
            clearFirstTokenTimeout();
            emitEvent(event);
            if (event.type === 'done') {
              onDone();
              return;
            }
          }
        }
      }

      if (buffer.trim()) {
        const event = parseSseBlock(buffer);
        if (event) {
          gotEvent = true;
          clearFirstTokenTimeout();
          emitEvent(event);
        }
      }

      clearFirstTokenTimeout();
      emitEvent({ type: 'done' });
      onDone();
    } catch {
      clearFirstTokenTimeout();

      if (!gotEvent) {
        // Live AI unreachable: apologize honestly, never substitute mock
        // replies that could present sample bookings or vouchers as real.
        onEvent({ type: 'text', text: LIVE_FALLBACK_NOTICE });
        onEvent({ type: 'done' });
        onDone();
        return;
      }

      // Đã nhận được event rồi mới lỗi: không fallback để tránh chồng câu trả lời
      onError(
        new Error('Dạ hiện tại máy chủ AI chưa sẵn sàng. Quý khách vui lòng thử lại sau giây lát ạ!')
      );
    }
  },
};

/**
 * Lấy AI Chat Provider dựa theo cấu hình môi trường NEXT_PUBLIC_AI_CHAT_MODE
 */
export function getAiChatService(): AiChatService {
  const mode = (process.env.NEXT_PUBLIC_AI_CHAT_MODE as AiChatMode) || 'mock';
  if (mode === 'live') {
    return liveAiChatService;
  }
  return mockAiChatService;
}
