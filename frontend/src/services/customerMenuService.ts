import { fetchApi, ApiError } from '../lib/api-client';
import { generateIdempotencyKey } from '../lib/utils';
import {
  CustomerDish,
  FALLBACK_DISH_IMAGE,
} from '../lib/customer-menu-data';
import type { DishOptionGroup } from '../types/dish';

export interface ComboItemDto {
  id: string;
  dishId: string;
  dishName: string;
  dishPrice: number;
  dishCategory: string;
  dishImageUrl?: string | null;
  quantity: number;
}

export interface CustomerDishDto {
  id: string;
  name: string;
  description?: string | null;
  price: number;
  category: string;
  categoryId?: string | null;
  imageUrl?: string | null;
  isAvailable: boolean;
  isCombo?: boolean;
  soldOutReason?: string | null;
  availablePortions?: number | null;
  createdAt?: string;
  updatedAt?: string;
  comboItems?: ComboItemDto[];
  optionGroups?: DishOptionGroup[];
}

export interface TableInfoDto {
  id: string;
  tableNumber: string;
  capacity: number;
  status: string;
  currentOrderId?: string | null;
}

export interface CreateCustomerOrderItemRequest {
  dishId: string;
  quantity: number;
  notes?: string | null;
  allergyNote?: string | null;
  selectedOptionIds?: string[] | null;
  sourceTableId?: string | null;
}

export interface CreateCustomerOrderRequest {
  tableId: string;
  items: CreateCustomerOrderItemRequest[];
  customerNotes?: string | null;
  idempotencyKey?: string | null;
  fromSharedCart?: boolean;
}

export interface CustomerOrderItemResponse {
  id: string;
  dishId: string;
  dishNameSnapshot: string;
  portionId?: string | null;
  portionNameSnapshot?: string | null;
  quantity: number;
  unitPrice: number; // VND integer
  status: string; // 'WAITING' | 'COOKING' | 'READY' | 'SERVED' | 'CANCELLED'
  notes?: string | null;
  allergyNote?: string | null;
  createdAt: string;
  slaDeadline?: string | null;
  updatedAt?: string | null;
  imageUrl?: string | null;
  nudgeCount?: number | null;
  lastNudgedAt?: string | null;
  isExpedited?: boolean | null;
}

export interface CustomerNudgeResponse {
  orderItemId: string;
  nudgeCount: number;
  lastNudgedAt: string;
  cooldownSecondsLeft: number;
  message: string;
}

export interface TableOrderRealtimeEvent {
  type: 'ORDER_ITEM_STATUS_UPDATED' | 'ORDER_PAID';
  tableId?: string;
  orderId?: string;
  orderCode?: string | null;
  itemId?: string;
  status?: string;
  billCode?: string | null;
  finalAmount?: number | null;
  paymentMethod?: string | null;
  timestamp?: string | null;
}

export interface CallStaffRequest {
  tags?: string[];
  note?: string | null;
  idempotencyKey?: string;
}

export interface CallStaffResponse {
  tableId: string;
  tableNumber: string;
  summary: string;
  cooldownSecondsLeft: number;
  requestedAt: string;
  message: string;
}

export type BackendPaymentMethod = 'VIETQR' | 'CASH' | 'POS_CARD';

export interface RequestPaymentRequest {
  paymentMethod: BackendPaymentMethod;
  idempotencyKey?: string;
}

export interface RequestPaymentResponse {
  orderId: string;
  orderCode: string;
  tableId: string;
  tableNumber: string;
  tableStatus: string;
  paymentMethod: BackendPaymentMethod;
  subtotal: number;
  discountAmount: number;
  depositAmount?: number;
  depositApplied?: number;
  depositRefund?: number;
  taxAmount: number;
  serviceCharge: number;
  finalAmount: number;
  vietQrUrl?: string | null;
  bankId: string;
  accountNo: string;
  accountName: string;
  transferContent: string;
  message: string;
}

export interface CreateCustomerReviewRequest {
  orderId: string;
  ratingStars: number;
  foodQualityScore?: number | null;
  serviceScore?: number | null;
  comment?: string | null;
  customerName?: string | null;
  customerPhone?: string | null;
  idempotencyKey?: string;
}

export interface CustomerReviewResponse {
  id: string;
  orderId: string;
  ratingStars: number;
  foodQualityScore?: number | null;
  serviceScore?: number | null;
  comment?: string | null;
  customerName?: string | null;
  sentimentLabel?: string | null;
  alertTriggered: boolean;
  createdAt: string;
  message: string;
}

export interface PublicReviewItemDto {
  id: string;
  ratingStars: number;
  foodQualityScore?: number | null;
  serviceScore?: number | null;
  comment?: string | null;
  customerName: string;
  sentimentLabel?: string | null;
  managerResponse?: string | null;
  createdAt: string;
}

export interface PublicReviewsSummaryResponse {
  averageRating: number;
  totalReviews: number;
  reviews: PublicReviewItemDto[];
}

export function extractCooldownSecondsFromError(
  err: unknown,
  fallbackSeconds = 60
): number {
  const details = (err as { details?: { cooldownSecondsLeft?: unknown } })?.details;
  const rawFromDetails = Number(details?.cooldownSecondsLeft);
  if (Number.isFinite(rawFromDetails) && rawFromDetails > 0) {
    return Math.ceil(rawFromDetails);
  }
  const message = (err as { message?: string })?.message || '';
  const match = message.match(/(\d+)\s*giây/i);
  if (match) {
    const parsed = Number(match[1]);
    if (Number.isFinite(parsed) && parsed > 0) {
      return Math.ceil(parsed);
    }
  }
  return fallbackSeconds;
}

export interface TableSessionStatusResponse {
  tableId: string;
  tableNumber: string;
  tableStatus: string;
  hasActiveSession: boolean;
  isHost: boolean;
  sessionPin?: string | null;
  requiresPin: boolean;
  lockoutSecondsLeft?: number;
}

export interface JoinTableSessionRequest {
  pin: string;
  idempotencyKey?: string;
  deviceId?: string;
  customerName?: string;
}

export interface JoinTableSessionResponse {
  success: boolean;
  tableId: string;
  tableNumber: string;
  sessionToken: string;
  assignedName?: string | null;
  message: string;
}

export interface SharedCartItemDto {
  itemKey: string;
  dishId: string;
  dishName: string;
  portionId?: string | null;
  portionName?: string | null;
  unitPrice: number; // VND integer
  quantity: number;
  notes?: string | null;
  modifiers?: string | null;
  addedByDeviceId?: string | null;
  addedByName?: string | null;
  addedAt?: string | null;
  addedByTableId?: string | null;
}

export interface SharedTableCartDto {
  tableId: string;
  items: SharedCartItemDto[];
  totalAmount: number; // VND integer
  isSubmitLocked: boolean;
  submitLockedBy?: string | null;
  submitLockExpiresAt?: string | null;
  version: number;
  customerNotes?: string | null;
  tableAllergyNote?: string | null;
  lastSubmittedOrderId?: string | null;
}

export type SharedCartActionType =
  | 'ADD_ITEM'
  | 'UPDATE_QTY'
  | 'UPDATE_NOTE'
  | 'UPDATE_CUSTOMER_NOTES'
  | 'UPDATE_ALLERGY_NOTE'
  | 'REMOVE_ITEM'
  | 'LOCK_SUBMIT'
  | 'UNLOCK_SUBMIT'
  | 'CLEAR';

export interface SharedCartActionRequest {
  action: SharedCartActionType;
  itemKey?: string | null;
  item?: SharedCartItemDto | null;
  delta?: number | null;
  notes?: string | null;
  customerNotes?: string | null;
  tableAllergyNote?: string | null;
  deviceId?: string | null;
  actorName?: string | null;
  idempotencyKey?: string | null;
}

export interface SharedCartErrorEvent {
  action?: string | null;
  deviceId?: string | null;
  actorName?: string | null;
  idempotencyKey?: string | null;
  status?: number;
  code?: string | null;
  message?: string | null;
  timestamp?: string | null;
}

export interface CustomerOrderResponse {
  id: string;
  tableId: string;
  orderCode: string;
  status: string;
  totalAmount: number; // VND integer
  customerNotes?: string | null;
  openedAt?: string | null;
  createdAt: string;
  items: CustomerOrderItemResponse[];
}

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function isUuid(value: string): boolean {
  return UUID_REGEX.test(value);
}

export function formatTableName(tableId: string): string {
  if (tableId.toLowerCase().startsWith('ban')) {
    return `Bàn ${tableId.replace(/ban-?/i, '').trim()}`;
  }
  return `Bàn ${tableId.replace(/-/g, ' ').toUpperCase().trim()}`;
}

export function mapCategoryToSubCategory(
  rawCategory: string
): 'APPETIZER' | 'MAIN' | 'SOUP' | 'DESSERT' | 'DRINK' {
  const normalized = (rawCategory || '').toUpperCase().trim();
  switch (normalized) {
    case 'APPETIZER':
    case 'KHAI_VI':
      return 'APPETIZER';
    case 'SOUP':
    case 'MON_NUOC':
    case 'LAU':
      return 'SOUP';
    case 'DESSERT':
    case 'TRANG_MIENG':
      return 'DESSERT';
    case 'DRINK':
    case 'DO_UONG':
      return 'DRINK';
    case 'COMBO':
    case 'MAIN':
    case 'MON_CHINH':
    default:
      return 'MAIN';
  }
}

export function mapDtoToCustomerDish(dto: CustomerDishDto): CustomerDish {
  const isCombo = Boolean(dto.isCombo || dto.category?.toUpperCase() === 'COMBO');
  const subCat = mapCategoryToSubCategory(dto.category);

  let comboDesc = dto.description || '';
  if (isCombo && dto.comboItems && dto.comboItems.length > 0) {
    const itemsList = dto.comboItems
      .map((item) => `${item.quantity}x ${item.dishName}`)
      .join(', ');
    comboDesc = dto.description
      ? `${dto.description} (${itemsList})`
      : `Bao gồm: ${itemsList}`;
  }

  // Gán nhãn phù hợp nếu là Combo hoặc Món bán chạy
  let badge: string | undefined = undefined;
  let badgeVariant: CustomerDish['badgeVariant'] = undefined;

  const outOfPortions =
    typeof dto.availablePortions === 'number' && dto.availablePortions <= 0;
  if (!dto.isAvailable || outOfPortions) {
    badge = 'Tạm hết món';
    badgeVariant = 'neutral';
  } else if (isCombo) {
    badge = 'Combo';
    badgeVariant = 'special';
  }

  return {
    id: dto.id,
    name: dto.name,
    description: comboDesc,
    price: Number(dto.price) || 0,
    category: subCat === 'SOUP' ? 'MAIN' : subCat,
    subCategory: subCat,
    imageUrl: dto.imageUrl && dto.imageUrl.trim() ? dto.imageUrl : FALLBACK_DISH_IMAGE,
    isAvailable: dto.isAvailable !== false && !outOfPortions,
    soldOutReason: dto.soldOutReason ?? null,
    availablePortions: typeof dto.availablePortions === 'number' ? dto.availablePortions : null,
    badge,
    badgeVariant,
    optionGroups: dto.optionGroups ?? [],
  };
}

export const customerMenuService = {
  /**
   * Lấy danh sách thực đơn công khai cho khách hàng (UC02)
   * Nối REST API GET /api/v1/dishes.
   * Để nhận cả món còn phục vụ và món hết hàng (do contract BE mặc định lọc isAvailable=true nếu vắng mặt),
   * khi params.isAvailable undefined sẽ gọi song song cả 2 trạng thái và gộp lại.
   */
  async getPublicDishes(params?: {
    category?: string;
    search?: string;
    isAvailable?: boolean;
  }): Promise<CustomerDish[]> {
    const fetchWithAvailable = async (available?: boolean): Promise<CustomerDishDto[]> => {
      const query = new URLSearchParams();
      if (params?.category && params.category !== 'ALL') {
        query.set('category', params.category);
      }
      if (params?.search && params.search.trim()) {
        query.set('search', params.search.trim());
      }
      if (available !== undefined) {
        query.set('isAvailable', String(available));
      }

      const qs = query.toString();
      const endpoint = `/dishes${qs ? `?${qs}` : ''}`;
      const dtos = await fetchApi<CustomerDishDto[]>(endpoint);
      return Array.isArray(dtos) ? dtos : [];
    };

    let allDtos: CustomerDishDto[];
    if (params?.isAvailable !== undefined) {
      allDtos = await fetchWithAvailable(params.isAvailable);
    } else {
      const [availableDtos, soldOutDtos] = await Promise.all([
        fetchWithAvailable(true),
        fetchWithAvailable(false),
      ]);
      allDtos = [...availableDtos, ...soldOutDtos];
    }

    if (!Array.isArray(allDtos) || allDtos.length === 0) {
      return [];
    }

    return allDtos.map(mapDtoToCustomerDish);
  },

  /**
   * Lấy chi tiết món ăn theo ID (UC02)
   */
  async getDishById(id: string): Promise<CustomerDish | null> {
    if (!isUuid(id)) {
      throw new ApiError('INVALID_ID', 'Mã món ăn không hợp lệ', 400);
    }
    const dto = await fetchApi<CustomerDishDto>(`/dishes/${id}`);
    if (dto) {
      return mapDtoToCustomerDish(dto);
    }
    return null;
  },

  /**
   * Lấy thông tin bàn ăn khi khách quét QR (UC01)
   * Endpoint: GET /api/v1/tables/{id}
   */
  async getTableInfo(tableId: string): Promise<TableInfoDto> {
    if (!isUuid(tableId)) {
      throw new ApiError('INVALID_TABLE_ID', 'Mã QR bàn không đúng định dạng UUID', 400);
    }
    const info = await fetchApi<TableInfoDto>(`/tables/${tableId}`);
    return info;
  },

  /**
   * Khách hàng gửi đơn hàng xuống bếp (UC03)
   * Endpoint: POST /api/v1/orders
   * Tự động gửi X-Table-Token qua fetchApi
   */
  async createOrder(req: CreateCustomerOrderRequest): Promise<CustomerOrderResponse> {
    if (!req.tableId || !isUuid(req.tableId)) {
      throw new ApiError('INVALID_TABLE_ID', 'Mã bàn không đúng định dạng UUID', 400);
    }
    if (!req.items || req.items.length === 0) {
      throw new ApiError('EMPTY_ITEMS', 'Đơn hàng phải có ít nhất 1 món', 400);
    }
    return await fetchApi<CustomerOrderResponse>('/orders', {
      method: 'POST',
      body: JSON.stringify(req),
    });
  },

  /**
   * Lấy chi tiết đơn hàng theo orderId (UC04)
   * Endpoint: GET /api/v1/orders/{orderId}
   * Tự động gửi X-Table-Token qua fetchApi
   */
  async getOrderDetails(orderId: string): Promise<CustomerOrderResponse> {
    if (!isUuid(orderId)) {
      throw new ApiError('INVALID_ORDER_ID', 'Mã đơn hàng không hợp lệ', 400);
    }
    return await fetchApi<CustomerOrderResponse>(`/orders/${orderId}`);
  },

  /**
   * Giai đoạn 1: Khách giục bếp cho món đang chờ khi quá SLA của món (cooldown 5 phút)
   * Endpoint: POST /api/v1/customer/orders/items/{itemId}/nudge
   */
  async nudgeOrderItem(
    itemId: string,
    idempotencyKey: string = generateIdempotencyKey()
  ): Promise<CustomerNudgeResponse> {
    if (!isUuid(itemId)) {
      throw new ApiError('INVALID_ITEM_ID', 'Mã món ăn không hợp lệ', 400);
    }
    // S1: Mỗi lần bấm nhắc gắn 1 UUID idempotencyKey (header + body) để retry không bị đếm trùng
    return await fetchApi<CustomerNudgeResponse>(
      `/customer/orders/items/${itemId}/nudge`,
      {
        method: 'POST',
        headers: { 'X-Idempotency-Key': idempotencyKey },
        body: JSON.stringify({ idempotencyKey }),
      }
    );
  },

  /**
   * Giai đoạn 2: Kiểm tra trạng thái phiên bàn (Host / Member & PIN 4 số)
   * Endpoint: GET /api/v1/customer/tables/{tableId}/session-status
   */
  async getTableSessionStatus(
    tableId: string,
    deviceId?: string,
    tableToken?: string
  ): Promise<TableSessionStatusResponse> {
    if (!isUuid(tableId)) {
      throw new ApiError('INVALID_TABLE_ID', 'Mã bàn không hợp lệ', 400);
    }
    const qs = deviceId ? `?deviceId=${encodeURIComponent(deviceId)}` : '';
    return await fetchApi<TableSessionStatusResponse>(
      `/customer/tables/${tableId}/session-status${qs}`,
      tableToken
        ? { headers: { 'X-Table-Token': tableToken } }
        : {}
    );
  },

  /**
   * Giai đoạn 2: Khách thứ 2 nhập mã PIN 4 số để gia nhập phiên bàn
   * Endpoint: POST /api/v1/customer/tables/{tableId}/join-session
   */
  async joinTableSession(
    tableId: string,
    req: JoinTableSessionRequest,
    tableToken?: string,
    idempotencyKey: string = generateIdempotencyKey()
  ): Promise<JoinTableSessionResponse> {
    if (!isUuid(tableId)) {
      throw new ApiError('INVALID_TABLE_ID', 'Mã bàn không hợp lệ', 400);
    }
    return await fetchApi<JoinTableSessionResponse>(
      `/customer/tables/${tableId}/join-session`,
      {
        method: 'POST',
        body: JSON.stringify({ ...req, idempotencyKey }),
        headers: {
          'X-Idempotency-Key': idempotencyKey,
          ...(tableToken ? { 'X-Table-Token': tableToken } : {}),
        },
      }
    );
  },

  /**
   * Giai đoạn 3: Lấy snapshot giỏ hàng nhóm (Reconnect REST Sync - AC-06)
   * Endpoint: GET /api/v1/customer/tables/{tableId}/cart
   */
  async getSharedTableCart(tableId: string): Promise<SharedTableCartDto> {
    if (!isUuid(tableId)) {
      throw new ApiError('INVALID_TABLE_ID', 'Mã bàn không hợp lệ', 400);
    }
    return await fetchApi<SharedTableCartDto>(
      `/customer/tables/${tableId}/cart`
    );
  },

  /**
   * Giai đoạn 3: Thao tác giỏ hàng nhóm qua REST fallback
   * Endpoint: POST /api/v1/customer/tables/{tableId}/cart/action
   */
  async applySharedCartAction(
    tableId: string,
    req: SharedCartActionRequest
  ): Promise<SharedTableCartDto> {
    if (!isUuid(tableId)) {
      throw new ApiError('INVALID_TABLE_ID', 'Mã bàn không hợp lệ', 400);
    }
    return await fetchApi<SharedTableCartDto>(
      `/customer/tables/${tableId}/cart/action`,
      {
        method: 'POST',
        body: JSON.stringify(req),
      }
    );
  },

  /**
   * Slice 2: Khách hàng gọi nhân viên hỗ trợ tại bàn (xác thực X-Table-Token, cooldown 60s/bàn)
   * Endpoint: POST /api/v1/customer/tables/{tableId}/call-staff
   */
  async callStaff(
    tableId: string,
    req: CallStaffRequest,
    idempotencyKey: string = generateIdempotencyKey()
  ): Promise<CallStaffResponse> {
    if (!isUuid(tableId)) {
      throw new ApiError('INVALID_TABLE_ID', 'Mã bàn không hợp lệ', 400);
    }
    return await fetchApi<CallStaffResponse>(
      `/customer/tables/${tableId}/call-staff`,
      {
        method: 'POST',
        headers: { 'X-Idempotency-Key': idempotencyKey },
        body: JSON.stringify({
          tags: req.tags ?? [],
          note: req.note ?? null,
          idempotencyKey,
        }),
      }
    );
  },

  /**
   * Slice 3 (UC05): Khách hàng yêu cầu thanh toán & lấy VietQR động chuẩn NAPAS
   * Endpoint: POST /api/v1/customer/orders/{orderId}/request-payment
   */
  async requestPayment(
    orderId: string,
    req: RequestPaymentRequest,
    idempotencyKey: string = generateIdempotencyKey()
  ): Promise<RequestPaymentResponse> {
    if (!isUuid(orderId)) {
      throw new ApiError('INVALID_ORDER_ID', 'Mã đơn hàng không hợp lệ', 400);
    }
    return await fetchApi<RequestPaymentResponse>(
      `/customer/orders/${orderId}/request-payment`,
      {
        method: 'POST',
        headers: { 'X-Idempotency-Key': idempotencyKey },
        body: JSON.stringify({
          paymentMethod: req.paymentMethod,
          idempotencyKey,
        }),
      }
    );
  },

  /**
   * Slice 4 (UC06): Khách hàng gửi đánh giá sao & nhận xét sau khi thanh toán
   * Endpoint: POST /api/v1/customer/reviews
   */
  async submitReview(
    req: CreateCustomerReviewRequest,
    idempotencyKey: string = generateIdempotencyKey()
  ): Promise<CustomerReviewResponse> {
    if (!req.orderId || !isUuid(req.orderId)) {
      throw new ApiError('INVALID_ORDER_ID', 'Mã đơn hàng không hợp lệ', 400);
    }
    return await fetchApi<CustomerReviewResponse>('/customer/reviews', {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        ...req,
        idempotencyKey,
      }),
    });
  },

  /**
   * Slice 4 (UC06): Lấy điểm trung bình & danh sách cảm nhận thực khách gần đây (công khai)
   * Endpoint: GET /api/v1/reviews/public
   */
  async getPublicReviews(): Promise<PublicReviewsSummaryResponse> {
    return await fetchApi<PublicReviewsSummaryResponse>('/reviews/public');
  },
};
