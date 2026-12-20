import { create } from 'zustand';
import { persist, createJSONStorage, type StateStorage } from 'zustand/middleware';
import type { Client, StompSubscription } from '@stomp/stompjs';
import type { Dish, CartItem, OrderItemStatus } from '../types';
import type { PlacedBatch } from '../lib/customer-menu-data';
import {
  syncOrderResponseToBatches,
  mapBackendStatusToItemStatus,
  getEtaText,
} from '../lib/customerOrderAdapter';
import { createTableStompClient } from '../lib/stomp';
import { generateIdempotencyKey } from '../lib/utils';
import {
  customerMenuService,
  type CustomerOrderResponse,
  type CreateCustomerOrderRequest,
  type CreateCustomerOrderItemRequest,
  type SharedTableCartDto,
  type SharedCartItemDto,
  type SharedCartActionRequest,
  type SharedCartErrorEvent,
  type TableOrderRealtimeEvent,
} from '../services/customerMenuService';

export type CustomerPaymentMethod = 'vietqr' | 'cash' | 'pos';

export interface PaidReceiptSummary {
  orderId: string;
  orderCode: string;
  billCode?: string | null;
  tableNumber: string;
  finalAmount: number; // VND integer
  paymentMethod: CustomerPaymentMethod;
  paidAt: string;
}

export function normalizeCustomerPaymentMethod(
  raw?: string | null
): CustomerPaymentMethod {
  const upper = (raw || '').trim().toUpperCase();
  if (upper === 'CASH') return 'cash';
  if (upper === 'POS' || upper === 'POS_CARD' || upper === 'CARD') return 'pos';
  return 'vietqr';
}

export function getCartLineId(
  dishId: string,
  selectedModifiers: { name: string; selected: string; extraPrice: number; optionId?: string }[] = []
): string {
  return `${dishId}::${JSON.stringify(selectedModifiers)}`;
}

export function getCartItemUnitPrice(item: {
  dish: { price: number };
  selectedModifiers?: { extraPrice?: number }[];
}): number {
  const extra = (item.selectedModifiers ?? []).reduce(
    (sum, m) => sum + (m.extraPrice && m.extraPrice > 0 ? m.extraPrice : 0),
    0
  );
  return (item.dish?.price ?? 0) + extra;
}

const memoryStore = new Map<string, string>();

const safeLocalStorage: StateStorage = {
  getItem: (name: string): string | null => {
    try {
      if (typeof window !== 'undefined' && window.localStorage) {
        return window.localStorage.getItem(name);
      }
    } catch {
      // Fallback to memory store
    }
    return memoryStore.get(name) ?? null;
  },
  setItem: (name: string, value: string): void => {
    try {
      if (typeof window !== 'undefined' && window.localStorage) {
        window.localStorage.setItem(name, value);
        return;
      }
    } catch {
      // Fallback to memory store
    }
    memoryStore.set(name, value);
  },
  removeItem: (name: string): void => {
    try {
      if (typeof window !== 'undefined' && window.localStorage) {
        window.localStorage.removeItem(name);
        return;
      }
    } catch {
      // Fallback to memory store
    }
    memoryStore.delete(name);
  },
};

function getOrCreatePersistentDeviceId(): string {
  const key = 'pho-co-device-id';
  const existing = safeLocalStorage.getItem(key);
  if (typeof existing === 'string' && existing.trim()) {
    return existing;
  }
  const fresh = generateIdempotencyKey();
  safeLocalStorage.setItem(key, fresh);
  return fresh;
}

function parseModifiersJson(
  raw?: string | null
): { name: string; selected: string; extraPrice: number }[] {
  if (!raw) return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

function mapSharedDtoItemToCartItem(
  dto: SharedCartItemDto,
  existingItems: CartItem[],
  dishImageMap: Record<string, string>,
  dishAvailabilityMap: Record<string, boolean> = {}
): CartItem {
  const modifiers = parseModifiersJson(dto.modifiers);
  const existing = existingItems.find((it) => it.dish.id === dto.dishId);
  const imageUrl =
    dishImageMap[dto.dishId] || existing?.dish.imageUrl || undefined;

  const dish: Dish = existing?.dish
    ? {
        ...existing.dish,
        price: Math.round(dto.unitPrice ?? existing.dish.price),
        isAvailable: dishAvailabilityMap[dto.dishId] ?? existing.dish.isAvailable,
      }
    : {
        id: dto.dishId,
        name: dto.dishName || 'Món ăn',
        price: Math.round(dto.unitPrice || 0),
        category: 'MAIN',
        imageUrl,
        // S2: giữ thông tin còn/hết món từ thực đơn server; chỉ mặc định true khi chưa có dữ liệu
        isAvailable: dishAvailabilityMap[dto.dishId] ?? true,
      };

  return {
    dish,
    quantity: dto.quantity,
    selectedModifiers: modifiers,
    note: dto.notes ?? undefined,
    addedByDeviceId: dto.addedByDeviceId ?? undefined,
    addedByName: dto.addedByName ?? undefined,
    addedAt: dto.addedAt ?? undefined,
    addedByTableId: dto.addedByTableId ?? undefined,
  };
}

// Quản lý phiên STOMP duy nhất ngoài Zustand state để không bị serialize vào localStorage
let activeTableStompClient: Client | null = null;
let activeTableSubscription: StompSubscription | null = null;
let activeTableErrorSubscription: StompSubscription | null = null;
let activeSubscribedTableId: string | null = null;
let activeVisibilityHandler: (() => void) | null = null;
let activeOrderSubmittedCallback: ((orderId: string) => void) | null = null;
let notesSyncTimer: ReturnType<typeof setTimeout> | null = null;
let allergySyncTimer: ReturnType<typeof setTimeout> | null = null;
let suppressRemoteNotesUntil = 0;
let suppressRemoteAllergyUntil = 0;
// M4: Hàng đợi thao tác giỏ nhóm chưa đồng bộ được (mất mạng) - replay theo thứ tự sau khi kết nối lại
const pendingSharedActions: SharedCartActionRequest[] = [];
// NEW-FE-MF-1: Khóa single-flight chống 2 tiến trình flushPendingSharedActions chạy song song và cùng .shift()
let activeFlushPromise: Promise<void> | null = null;
// S2: Trạng thái còn/hết món lấy từ thực đơn server (không persist)
let dishAvailabilityMap: Record<string, boolean> = {};

interface TableSessionPayload {
  isHost: boolean;
  sessionPin?: string | null;
  pinVerified: boolean;
  actorName?: string;
}

interface CartState {
  tableId: string | null;
  tableNumber: string | null;
  tableToken?: string | null;
  activeOrderId: string | null;
  activeOrderCode: string | null;
  activeOrderTotal: number | null;
  items: CartItem[];
  customerNotes: string;
  tableAllergyNote: string;
  placedBatches: PlacedBatch[];
  currentIdempotencyKey: string | null;
  lastIdempotencyKey: string | null;
  hasMemberPromo: boolean;
  lastPaymentMethod: CustomerPaymentMethod;
  lastPaidTotal: number;
  lastPaidReceipt: PaidReceiptSummary | null;
  dishImageMap: Record<string, string>;

  // Giai đoạn 2: Table Host & Room PIN Session
  deviceId: string;
  actorName: string;
  isTableHost: boolean;
  sessionPin: string | null;
  pinVerified: boolean;

  // Giai đoạn 3: STOMP Realtime Shared Cart & Distributed Submit Lock
  isSharedCartConnected: boolean;
  isSubmitLocked: boolean;
  submitLockedBy: string | null;
  submitLockExpiresAt: string | null;
  sharedCartVersion: number;
  lastSyncedAt: number | null;
  lastSubmittedOrderId: string | null;
  sharedCartError: string | null;

  clearSharedCartError: () => void;
  registerDishImages: (dishes: { id: string; imageUrl?: string | null; isAvailable?: boolean }[]) => void;
  setTable: (
    tableId: string,
    tableNumber: string,
    tableToken?: string | null,
    activeOrderId?: string | null
  ) => void;
  setTableSession: (payload: TableSessionPayload) => void;
  setActorName: (name: string) => void;
  setActiveOrderId: (orderId: string | null) => void;
  syncOrder: (order: CustomerOrderResponse) => void;
  applyRealtimeOrderItemStatus: (event: TableOrderRealtimeEvent) => {
    status: OrderItemStatus | null;
    found: boolean;
    changed: boolean;
  };
  recordItemNudge: (itemId: string, nudgeCount: number, lastNudgedAt: string) => void;
  addItem: (
    dish: Dish,
    selectedModifiers?: { name: string; selected: string; extraPrice: number }[],
    note?: string,
    quantity?: number
  ) => void;
  removeItem: (lineIdOrDishId: string) => void;
  updateQuantity: (lineIdOrDishId: string, delta: number) => void;
  updateItemNote: (lineIdOrDishId: string, note: string) => void;
  setNotes: (notes: string, immediate?: boolean) => void;
  setTableAllergyNote: (note: string, immediate?: boolean) => void;
  getOrGenerateIdempotencyKey: () => string;
  setHasMemberPromo: (enabled: boolean) => void;
  recordPayment: (method: CustomerPaymentMethod, total: number) => void;
  completeOrderPayment: (payload: {
    orderId: string;
    orderCode?: string | null;
    billCode?: string | null;
    finalAmount: number;
    paymentMethod?: string | null;
    paidAt?: string | null;
  }) => void;
  clearCart: () => void;
  clearPlacedBatches: () => void;
  submitOrderToKitchen: (idempotencyKey?: string) => Promise<CustomerOrderResponse | null>;
  expeditePlacedItem: (itemId: string) => void;

  // Giai đoạn 3: Realtime Shared Cart Actions
  applyRemoteCartSnapshot: (snapshot: SharedTableCartDto, opts?: { force?: boolean }) => void;
  syncSharedCartFromRest: (tableId: string) => Promise<SharedTableCartDto | null>;
  connectSharedCart: (
    tableId: string,
    tableToken: string,
    onOrderSubmitted?: (orderId: string) => void
  ) => void;
  disconnectSharedCart: () => void;
  lockSubmitForTable: () => Promise<boolean>;
  unlockSubmitForTable: () => Promise<void>;

  getTotalAmount: () => number; // VND integer
  getTotalItemCount: () => number;
  getDishQuantityInCart: (dishId: string) => number;
  getPlacedSubtotal: () => number; // VND integer
  getPlacedItemCount: () => number;
}

function matchesTargetLine(item: CartItem, lineIdOrDishId: string): boolean {
  const lineId = getCartLineId(item.dish.id, item.selectedModifiers);
  if (lineIdOrDishId.includes('::')) {
    return lineId === lineIdOrDishId;
  }
  return item.dish.id === lineIdOrDishId;
}

/** Phiên giỏ nhóm hợp lệ: đã có token bàn và là Chủ bàn hoặc đã xác thực PIN trong phiên làm việc hiện tại */
function isSharedSessionActive(state: {
  tableId: string | null;
  tableToken?: string | null;
  isTableHost: boolean;
  pinVerified: boolean;
}): boolean {
  return Boolean(
    state.tableId && state.tableToken && (state.isTableHost || state.pinVerified)
  );
}

function isClientError(err: unknown): boolean {
  const status = (err as { status?: number })?.status;
  return typeof status === 'number' && status >= 400 && status < 500;
}

/**
 * Replay các thao tác giỏ nhóm đã xếp hàng khi mất mạng (M4 & NEW-FE-MF-1).
 * Dùng khóa single-flight (activeFlushPromise) để tránh 2 lần sync song song cùng .shift() làm rơi thao tác.
 * Dừng ở lỗi mạng/5xx để giữ thứ tự; bỏ thao tác bị server từ chối (4xx) và báo lỗi cho khách.
 */
function flushPendingSharedActions(tableId: string): Promise<void> {
  if (activeFlushPromise) {
    return activeFlushPromise;
  }
  if (pendingSharedActions.length === 0) {
    return Promise.resolve();
  }

  const run = (async () => {
    while (pendingSharedActions.length > 0) {
      const next = pendingSharedActions[0];
      try {
        await customerMenuService.applySharedCartAction(tableId, next);
        if (pendingSharedActions[0] === next) {
          pendingSharedActions.shift();
        }
      } catch (err) {
        if (isClientError(err)) {
          if (pendingSharedActions[0] === next) {
            pendingSharedActions.shift();
          }
          useCartStore.setState({
            sharedCartError:
              (err as { message?: string }).message ||
              'Một thao tác giỏ hàng chưa được máy chủ chấp nhận.',
          });
          continue;
        }
        return;
      }
    }
  })();

  activeFlushPromise = run;
  run.finally(() => {
    if (activeFlushPromise === run) {
      activeFlushPromise = null;
    }
  });

  return run;
}

function publishSharedCartAction(
  tableId: string | null,
  request: SharedCartActionRequest
) {
  if (!tableId) return;
  const state = useCartStore.getState();
  if (!isSharedSessionActive(state)) return;

  // Còn thao tác đang chờ replay -> xếp hàng tiếp để giữ đúng thứ tự
  if (pendingSharedActions.length > 0) {
    pendingSharedActions.push(request);
    return;
  }

  if (state.isSharedCartConnected && activeTableStompClient?.connected) {
    try {
      activeTableStompClient.publish({
        destination: `/app/table/${tableId}/cart/action`,
        body: JSON.stringify(request),
      });
      return;
    } catch {
      // Fallback sang REST bên dưới nếu socket tạm mất
    }
  }

  customerMenuService.applySharedCartAction(tableId, request).catch((err: unknown) => {
    if (isClientError(err)) {
      // Server từ chối: đồng bộ lại giỏ chuẩn từ server (tương đương rollback optimistic update) + báo lỗi
      useCartStore.setState({
        sharedCartError:
          (err as { message?: string }).message || 'Không thể cập nhật giỏ hàng nhóm lúc này.',
      });
      useCartStore.getState().syncSharedCartFromRest(tableId);
      return;
    }
    // Mất mạng/5xx: giữ thay đổi cục bộ, xếp hàng chờ replay và báo cho khách thay vì nuốt lặng
    pendingSharedActions.push(request);
    useCartStore.setState({
      sharedCartError:
        'Chưa đồng bộ được với cả bàn do mất kết nối. Thay đổi của bạn sẽ tự gửi lại khi có mạng.',
    });
  });
}

export const useCartStore = create<CartState>()(
  persist(
    (set, get) => ({
      tableId: null,
      tableNumber: null,
      tableToken: null,
      activeOrderId: null,
      activeOrderCode: null,
      activeOrderTotal: null,
      items: [],
      customerNotes: '',
      tableAllergyNote: '',
      placedBatches: [],
      currentIdempotencyKey: null,
      lastIdempotencyKey: null,
      hasMemberPromo: false,
      lastPaymentMethod: 'vietqr',
      lastPaidTotal: 0,
      lastPaidReceipt: null,
      dishImageMap: {},

      deviceId: getOrCreatePersistentDeviceId(),
      actorName: 'Chủ bàn',
      isTableHost: false,
      sessionPin: null,
      pinVerified: false,

      isSharedCartConnected: false,
      isSubmitLocked: false,
      submitLockedBy: null,
      submitLockExpiresAt: null,
      sharedCartVersion: 0,
      lastSyncedAt: null,
      lastSubmittedOrderId: null,
      sharedCartError: null,

      clearSharedCartError: () => set({ sharedCartError: null }),

      registerDishImages: (dishes) => {
        // S2: ghi nhận trạng thái còn/hết món từ thực đơn server và áp vào các dòng giỏ hiện có
        let availabilityChanged = false;
        for (const d of dishes) {
          if (d.id && typeof d.isAvailable === 'boolean' && dishAvailabilityMap[d.id] !== d.isAvailable) {
            dishAvailabilityMap = { ...dishAvailabilityMap, [d.id]: d.isAvailable };
            availabilityChanged = true;
          }
        }
        if (availabilityChanged) {
          set((state) => ({
            items: state.items.map((it) =>
              dishAvailabilityMap[it.dish.id] !== undefined &&
              it.dish.isAvailable !== dishAvailabilityMap[it.dish.id]
                ? { ...it, dish: { ...it.dish, isAvailable: dishAvailabilityMap[it.dish.id] } }
                : it
            ),
          }));
        }
        set((state) => {
          const updated = { ...state.dishImageMap };
          let changed = false;
          for (const d of dishes) {
            if (d.id && d.imageUrl && d.imageUrl.trim() && updated[d.id] !== d.imageUrl) {
              updated[d.id] = d.imageUrl;
              changed = true;
            }
          }
          if (!changed) return state;
          const refreshedBatches = state.placedBatches.map((batch) => ({
            ...batch,
            items: batch.items.map((it) => {
              const newImg = updated[it.dishId];
              return newImg && (!it.imageUrl || it.imageUrl.startsWith('data:image/svg+xml'))
                ? { ...it, imageUrl: newImg }
                : it;
            }),
          }));
          const refreshedItems = state.items.map((it) => {
            const newImg = updated[it.dish.id];
            return newImg && !it.dish.imageUrl
              ? { ...it, dish: { ...it.dish, imageUrl: newImg } }
              : it;
          });
          return {
            dishImageMap: updated,
            placedBatches: refreshedBatches,
            items: refreshedItems,
          };
        });
      },

      setTable: (tableId, tableNumber, tableToken, activeOrderId) =>
        set((state) => {
          const isDifferentTable = Boolean(state.tableId && state.tableId !== tableId);
          const nextToken =
            tableToken !== undefined ? tableToken : state.tableToken;
          const isTokenCleared = tableToken === null;
          if (isDifferentTable || isTokenCleared) {
            pendingSharedActions.length = 0;
          }
          const isSameVerifiedSession =
            !isDifferentTable &&
            !isTokenCleared &&
            Boolean(nextToken) &&
            state.tableToken === nextToken &&
            state.pinVerified;

          return {
            tableId,
            tableNumber,
            tableToken: nextToken,
            activeOrderId:
              activeOrderId !== undefined
                ? activeOrderId
                : isDifferentTable
                ? null
                : state.activeOrderId,
            activeOrderCode: isDifferentTable ? null : state.activeOrderCode,
            activeOrderTotal: isDifferentTable ? null : state.activeOrderTotal,
            placedBatches: isDifferentTable ? [] : state.placedBatches,
            items: isDifferentTable || isTokenCleared ? [] : state.items,
            sessionPin: isDifferentTable || isTokenCleared ? null : state.sessionPin,
            pinVerified: isSameVerifiedSession,
            isSubmitLocked: isDifferentTable ? false : state.isSubmitLocked,
            submitLockedBy: isDifferentTable ? null : state.submitLockedBy,
            submitLockExpiresAt: isDifferentTable ? null : state.submitLockExpiresAt,
          };
        }),

      setTableSession: ({ isHost, sessionPin, pinVerified, actorName }) =>
        set((state) => ({
          isTableHost: isHost,
          sessionPin: sessionPin !== undefined ? sessionPin : state.sessionPin,
          pinVerified,
          actorName: actorName && actorName.trim()
            ? actorName.trim()
            : isHost
            ? state.actorName || 'Chủ bàn'
            : state.actorName || 'Thành viên',
        })),

      setActorName: (name) => set({ actorName: name.trim() || 'Khách' }),

      setActiveOrderId: (activeOrderId) => set({ activeOrderId }),

      syncOrder: (order) => {
        set((state) => {
          const updatedBatches = syncOrderResponseToBatches(
            order,
            state.placedBatches,
            state.dishImageMap
          );
          return {
            activeOrderId: order.id,
            activeOrderCode: order.orderCode,
            activeOrderTotal: order.totalAmount,
            placedBatches: updatedBatches,
          };
        });
      },

      applyRealtimeOrderItemStatus: (event) => {
        if (
          event?.type !== 'ORDER_ITEM_STATUS_UPDATED' ||
          !event.itemId ||
          !event.status
        ) {
          return { status: null, found: false, changed: false };
        }

        const currentState = get();
        if (
          currentState.activeOrderId &&
          event.orderId &&
          currentState.activeOrderId !== event.orderId
        ) {
          return { status: null, found: false, changed: false };
        }

        const nextStatus = mapBackendStatusToItemStatus(event.status);
        let found = false;
        let changed = false;

        for (const batch of currentState.placedBatches) {
          for (const it of batch.items) {
            if (it.id === event.itemId) {
              found = true;
              if (it.status !== nextStatus) {
                changed = true;
              }
              break;
            }
          }
          if (found) break;
        }

        if (!found || !changed) {
          return { status: nextStatus, found, changed: false };
        }

        set((state) => {
          const nextBatches = state.placedBatches.map((batch) => {
            let batchTouched = false;
            const updatedItems = batch.items.map((item) => {
              if (item.id !== event.itemId) return item;
              batchTouched = true;
              return {
                ...item,
                status: nextStatus,
                etaText: getEtaText(nextStatus, item.slaDeadline),
              };
            });
            if (!batchTouched) return batch;
            const isCompleted =
              updatedItems.length > 0 &&
              updatedItems.every(
                (it) => it.status === 'SERVED' || it.status === 'REJECTED'
              );
            return {
              ...batch,
              isCompleted,
              items: updatedItems,
            };
          });

          let nextOrderTotal = state.activeOrderTotal;
          if (typeof event.finalAmount === 'number' && Number.isFinite(event.finalAmount)) {
            nextOrderTotal = Math.round(event.finalAmount);
          } else if (nextStatus === 'REJECTED') {
            nextOrderTotal = nextBatches.reduce(
              (batchSum, batch) =>
                batchSum +
                batch.items.reduce(
                  (itemSum, item) =>
                    item.status === 'REJECTED'
                      ? itemSum
                      : itemSum + item.unitPrice * item.quantity,
                  0
                ),
              0
            );
          }

          return {
            placedBatches: nextBatches,
            activeOrderTotal: nextOrderTotal,
          };
        });

        return { status: nextStatus, found: true, changed: true };
      },

      recordItemNudge: (itemId, nudgeCount, lastNudgedAt) => {
        set((state) => ({
          placedBatches: state.placedBatches.map((batch) => ({
            ...batch,
            items: batch.items.map((item) =>
              item.id === itemId
                ? { ...item, nudgeCount, lastNudgedAt }
                : item
            ),
          })),
        }));
      },

      addItem: (dish, selectedModifiers = [], note = '', quantity = 1) => {
        const prevState = get();
        const targetLineId = getCartLineId(dish.id, selectedModifiers);
        const nowIso = new Date().toISOString();

        // 1. Optimistic Update cục bộ tức thì
        set((state) => {
          const updatedImageMap =
            dish.id && dish.imageUrl
              ? { ...state.dishImageMap, [dish.id]: dish.imageUrl }
              : state.dishImageMap;

          const existingIndex = state.items.findIndex(
            (item) =>
              getCartLineId(item.dish.id, item.selectedModifiers) === targetLineId
          );

          if (existingIndex > -1) {
            const updated = [...state.items];
            updated[existingIndex] = {
              ...updated[existingIndex],
              quantity: updated[existingIndex].quantity + quantity,
              note: note || updated[existingIndex].note,
              addedByDeviceId: state.deviceId,
              addedByName: state.actorName,
              addedAt: nowIso,
            };
            return {
              items: updated,
              dishImageMap: updatedImageMap,
              currentIdempotencyKey: null,
            };
          }

          return {
            dishImageMap: updatedImageMap,
            currentIdempotencyKey: null,
            items: [
              ...state.items,
              {
                dish,
                quantity,
                selectedModifiers,
                note,
                addedByDeviceId: state.deviceId,
                addedByName: state.actorName,
                addedAt: nowIso,
                addedByTableId: state.tableId ?? undefined,
              },
            ],
          };
        });

        // 2. Broadcast qua STOMP giỏ hàng nhóm kèm UUID idempotencyKey
        if (isSharedSessionActive(prevState)) {
          publishSharedCartAction(prevState.tableId, {
            action: 'ADD_ITEM',
            itemKey: targetLineId,
            item: {
              itemKey: targetLineId,
              dishId: dish.id,
              dishName: dish.name,
              unitPrice: Math.round(dish.price),
              quantity,
              notes: note || null,
              modifiers: JSON.stringify(selectedModifiers),
              addedByDeviceId: prevState.deviceId,
              addedByName: prevState.actorName,
              addedAt: nowIso,
              addedByTableId: prevState.tableId ?? null,
            },
            deviceId: prevState.deviceId,
            actorName: prevState.actorName,
            idempotencyKey: generateIdempotencyKey(),
          });
        }
      },

      removeItem: (lineIdOrDishId) => {
        const prevState = get();
        const targetItem = prevState.items.find((it) =>
          matchesTargetLine(it, lineIdOrDishId)
        );
        const resolvedKey = targetItem
          ? getCartLineId(targetItem.dish.id, targetItem.selectedModifiers)
          : lineIdOrDishId;

        set((state) => ({
          currentIdempotencyKey: null,
          items: state.items.filter(
            (item) => !matchesTargetLine(item, lineIdOrDishId)
          ),
        }));

        if (isSharedSessionActive(prevState)) {
          publishSharedCartAction(prevState.tableId, {
            action: 'REMOVE_ITEM',
            itemKey: resolvedKey,
            deviceId: prevState.deviceId,
            actorName: prevState.actorName,
            idempotencyKey: generateIdempotencyKey(),
          });
        }
      },

      updateQuantity: (lineIdOrDishId, delta) => {
        const prevState = get();
        let targetKey = lineIdOrDishId;
        if (!lineIdOrDishId.includes('::')) {
          const matchingLines = prevState.items.filter(
            (i) => i.dish.id === lineIdOrDishId
          );
          if (matchingLines.length > 1) {
            const defaultLine =
              matchingLines.find((i) => i.selectedModifiers.length === 0) ??
              matchingLines[matchingLines.length - 1];
            targetKey = getCartLineId(
              defaultLine.dish.id,
              defaultLine.selectedModifiers
            );
          } else if (matchingLines.length === 1) {
            targetKey = getCartLineId(
              matchingLines[0].dish.id,
              matchingLines[0].selectedModifiers
            );
          }
        }

        set((state) => {
          const updated = state.items
            .map((item) => {
              if (matchesTargetLine(item, targetKey)) {
                const newQty = item.quantity + delta;
                return newQty > 0 ? { ...item, quantity: newQty } : null;
              }
              return item;
            })
            .filter(Boolean) as CartItem[];

          return { items: updated, currentIdempotencyKey: null };
        });

        if (isSharedSessionActive(prevState)) {
          publishSharedCartAction(prevState.tableId, {
            action: 'UPDATE_QTY',
            itemKey: targetKey,
            delta,
            deviceId: prevState.deviceId,
            actorName: prevState.actorName,
            idempotencyKey: generateIdempotencyKey(),
          });
        }
      },

      updateItemNote: (lineIdOrDishId, note) => {
        const prevState = get();
        const targetItem = prevState.items.find((it) =>
          matchesTargetLine(it, lineIdOrDishId)
        );
        const resolvedKey = targetItem
          ? getCartLineId(targetItem.dish.id, targetItem.selectedModifiers)
          : lineIdOrDishId;

        set((state) => ({
          currentIdempotencyKey: null,
          items: state.items.map((item) =>
            matchesTargetLine(item, lineIdOrDishId) ? { ...item, note } : item
          ),
        }));

        if (isSharedSessionActive(prevState)) {
          publishSharedCartAction(prevState.tableId, {
            action: 'UPDATE_NOTE',
            itemKey: resolvedKey,
            notes: note,
            deviceId: prevState.deviceId,
            actorName: prevState.actorName,
            idempotencyKey: generateIdempotencyKey(),
          });
        }
      },

      setNotes: (notes, immediate = false) => {
        const prevState = get();
        set({ customerNotes: notes });
        if (!isSharedSessionActive(prevState)) return;

        suppressRemoteNotesUntil = immediate ? 0 : Date.now() + 500;
        if (notesSyncTimer) {
          clearTimeout(notesSyncTimer);
          notesSyncTimer = null;
        }
        const push = () => {
          notesSyncTimer = null;
          const latest = get();
          if (!isSharedSessionActive(latest)) return;
          publishSharedCartAction(latest.tableId, {
            action: 'UPDATE_CUSTOMER_NOTES',
            customerNotes: latest.customerNotes,
            deviceId: latest.deviceId,
            actorName: latest.actorName,
            idempotencyKey: generateIdempotencyKey(),
          });
        };
        if (immediate) {
          push();
        } else {
          notesSyncTimer = setTimeout(push, 250);
        }
      },

      setTableAllergyNote: (note, immediate = false) => {
        const prevState = get();
        set({ tableAllergyNote: note });
        if (!isSharedSessionActive(prevState)) return;

        suppressRemoteAllergyUntil = immediate ? 0 : Date.now() + 500;
        if (allergySyncTimer) {
          clearTimeout(allergySyncTimer);
          allergySyncTimer = null;
        }
        const push = () => {
          allergySyncTimer = null;
          const latest = get();
          if (!isSharedSessionActive(latest)) return;
          publishSharedCartAction(latest.tableId, {
            action: 'UPDATE_ALLERGY_NOTE',
            tableAllergyNote: latest.tableAllergyNote,
            deviceId: latest.deviceId,
            actorName: latest.actorName,
            idempotencyKey: generateIdempotencyKey(),
          });
        };
        if (immediate) {
          push();
        } else {
          allergySyncTimer = setTimeout(push, 250);
        }
      },

      getOrGenerateIdempotencyKey: () => {
        const state = get();
        if (state.currentIdempotencyKey) {
          return state.currentIdempotencyKey;
        }
        const newKey = generateIdempotencyKey();
        set({ currentIdempotencyKey: newKey });
        return newKey;
      },

      setHasMemberPromo: (enabled) => set({ hasMemberPromo: enabled }),

      recordPayment: (method, total) =>
        set({ lastPaymentMethod: method, lastPaidTotal: total }),

      completeOrderPayment: ({
        orderId,
        orderCode,
        billCode,
        finalAmount,
        paymentMethod,
        paidAt,
      }) => {
        const state = get();
        const normalizedMethod = normalizeCustomerPaymentMethod(paymentMethod);
        const safeAmount = Math.max(0, Math.round(finalAmount || 0));
        set({
          lastPaymentMethod: normalizedMethod,
          lastPaidTotal: safeAmount,
          lastPaidReceipt: {
            orderId,
            orderCode: orderCode || state.activeOrderCode || orderId.slice(0, 8).toUpperCase(),
            billCode: billCode ?? null,
            tableNumber: state.tableNumber || 'Bàn ăn',
            finalAmount: safeAmount,
            paymentMethod: normalizedMethod,
            paidAt: paidAt || new Date().toISOString(),
          },
          // Dọn sạch giỏ/đơn đang mở, giữ nguyên tableId/tableToken để gửi đánh giá UC06
          items: [],
          placedBatches: [],
          activeOrderId: null,
          activeOrderCode: null,
          activeOrderTotal: null,
          customerNotes: '',
          tableAllergyNote: '',
          currentIdempotencyKey: null,
          hasMemberPromo: false,
          isSubmitLocked: false,
          submitLockedBy: null,
          submitLockExpiresAt: null,
        });
      },

      clearCart: () => {
        const prevState = get();
        set({
          items: [],
          customerNotes: '',
          tableAllergyNote: '',
          currentIdempotencyKey: null,
        });
        if (isSharedSessionActive(prevState)) {
          publishSharedCartAction(prevState.tableId, {
            action: 'CLEAR',
            deviceId: prevState.deviceId,
            actorName: prevState.actorName,
            idempotencyKey: generateIdempotencyKey(),
          });
        }
      },

      clearPlacedBatches: () =>
        set({
          placedBatches: [],
          activeOrderId: null,
          activeOrderCode: null,
          activeOrderTotal: null,
          currentIdempotencyKey: null,
          lastIdempotencyKey: null,
          hasMemberPromo: false,
          lastPaymentMethod: 'vietqr',
          lastPaidTotal: 0,
        }),

      applyRemoteCartSnapshot: (snapshot, opts) => {
        const nowMs = Date.now();
        set((state) => {
          // M4: Chặn snapshot cũ (STOMP giao trễ/đảo thứ tự). Snapshot REST là nguồn chuẩn nên được force.
          if (
            !opts?.force &&
            typeof snapshot.version === 'number' &&
            state.sharedCartVersion > 0 &&
            snapshot.version < state.sharedCartVersion
          ) {
            return state;
          }
          // M4: Còn thao tác cục bộ chưa đồng bộ -> không ghi đè giỏ bằng snapshot (tránh xóa món thêm lúc offline)
          if (!opts?.force && pendingSharedActions.length > 0) {
            return state;
          }
          const mappedItems = Array.isArray(snapshot.items)
            ? snapshot.items.map((dto) =>
                mapSharedDtoItemToCartItem(
                  dto,
                  state.items,
                  state.dishImageMap,
                  dishAvailabilityMap
                )
              )
            : [];
          const nextCustomerNotes =
            snapshot.customerNotes !== undefined &&
            snapshot.customerNotes !== null &&
            nowMs >= suppressRemoteNotesUntil
              ? snapshot.customerNotes
              : state.customerNotes;
          const nextAllergyNote =
            snapshot.tableAllergyNote !== undefined &&
            snapshot.tableAllergyNote !== null &&
            nowMs >= suppressRemoteAllergyUntil
              ? snapshot.tableAllergyNote
              : state.tableAllergyNote;

          return {
            items: mappedItems,
            customerNotes: nextCustomerNotes,
            tableAllergyNote: nextAllergyNote,
            isSubmitLocked: Boolean(snapshot.isSubmitLocked),
            submitLockedBy: snapshot.submitLockedBy ?? null,
            submitLockExpiresAt: snapshot.submitLockExpiresAt ?? null,
            sharedCartVersion: snapshot.version ?? state.sharedCartVersion + 1,
            lastSubmittedOrderId:
              snapshot.lastSubmittedOrderId ?? state.lastSubmittedOrderId,
            lastSyncedAt: nowMs,
          };
        });
      },

      syncSharedCartFromRest: async (tableId: string) => {
        try {
          // Risk Matrix fallback: tối đa 2s timeout trước khi degrade về LocalStorage cá nhân
          const timeoutPromise = new Promise<null>((resolve) =>
            setTimeout(() => resolve(null), 2000)
          );
          // M4: Đẩy các thao tác offline lên server TRƯỚC khi lấy snapshot để snapshot không xóa món local
          await flushPendingSharedActions(tableId);
          const snapshot = await Promise.race([
            customerMenuService.getSharedTableCart(tableId),
            timeoutPromise,
          ]);
          if (snapshot) {
            const state = get();
            const hasSharedNotes = Boolean(
              (snapshot.customerNotes && snapshot.customerNotes.length > 0) ||
                (snapshot.tableAllergyNote && snapshot.tableAllergyNote.length > 0)
            );
            const hasNewSubmittedOrder = Boolean(
              snapshot.items.length === 0 &&
                snapshot.lastSubmittedOrderId &&
                snapshot.lastSubmittedOrderId !== state.activeOrderId &&
                state.items.length > 0
            );

            if (hasNewSubmittedOrder && snapshot.lastSubmittedOrderId) {
              const submittedOrderId = snapshot.lastSubmittedOrderId;
              set({
                items: [],
                customerNotes: '',
                tableAllergyNote: '',
                isSubmitLocked: false,
                submitLockedBy: null,
                submitLockExpiresAt: null,
                activeOrderId: submittedOrderId,
                lastSubmittedOrderId: submittedOrderId,
                lastSyncedAt: Date.now(),
              });
              customerMenuService
                .getOrderDetails(submittedOrderId)
                .then((order) => get().syncOrder(order))
                .catch(() => {});
              activeOrderSubmittedCallback?.(submittedOrderId);
              return snapshot;
            }

            if (
              snapshot.items.length > 0 ||
              hasSharedNotes ||
              state.lastSyncedAt !== null ||
              snapshot.isSubmitLocked
            ) {
              get().applyRemoteCartSnapshot(snapshot, { force: pendingSharedActions.length === 0 });
            } else {
              set({ lastSyncedAt: Date.now() });
            }
            return snapshot;
          }
          return null;
        } catch {
          return null;
        }
      },

      connectSharedCart: (tableId, tableToken, onOrderSubmitted) => {
        if (!tableId || !tableToken) return;
        activeOrderSubmittedCallback = onOrderSubmitted ?? null;

        // Nếu đã kết nối đúng bàn này rồi -> cập nhật callback & sync nhẹ từ REST để không lỡ thay đổi mới
        if (
          activeSubscribedTableId === tableId &&
          activeTableStompClient?.active
        ) {
          get().syncSharedCartFromRest(tableId);
          return;
        }

        // Dọn sạch kết nối cũ nếu chuyển bàn
        get().disconnectSharedCart();
        activeSubscribedTableId = tableId;

        const client = createTableStompClient(tableToken);
        activeTableStompClient = client;

        const subscribeTableCart = () => {
          activeTableSubscription?.unsubscribe();
          activeTableErrorSubscription?.unsubscribe();

          activeTableSubscription = client.subscribe(
            `/topic/table/${tableId}/cart`,
            (message) => {
              try {
                const payload = JSON.parse(message.body);
                // AC-05: Xử lý sự kiện cả bàn gửi đơn thành công -> xóa sạch giỏ & chuyển trang /orders
                if (payload?.action === 'ORDER_SUBMITTED' && payload?.orderId) {
                  if (notesSyncTimer) {
                    clearTimeout(notesSyncTimer);
                    notesSyncTimer = null;
                  }
                  if (allergySyncTimer) {
                    clearTimeout(allergySyncTimer);
                    allergySyncTimer = null;
                  }
                  set({
                    items: [],
                    customerNotes: '',
                    tableAllergyNote: '',
                    isSubmitLocked: false,
                    submitLockedBy: null,
                    submitLockExpiresAt: null,
                    sharedCartError: null,
                    activeOrderId: payload.orderId,
                    lastSubmittedOrderId: payload.orderId,
                    lastSyncedAt: Date.now(),
                  });
                  customerMenuService
                    .getOrderDetails(payload.orderId)
                    .then((order) => get().syncOrder(order))
                    .catch(() => {});
                  activeOrderSubmittedCallback?.(payload.orderId);
                  return;
                }
                // Snapshot TableCartDto chuẩn từ TableCartService
                if (payload && Array.isArray(payload.items)) {
                  get().applyRemoteCartSnapshot(payload as SharedTableCartDto);
                }
              } catch {
                // Bỏ qua frame không hợp lệ
              }
            }
          );

          // SF-8: Lắng nghe phản hồi lỗi thao tác giỏ hàng STOMP để báo người dùng và đồng bộ lại giỏ chuẩn từ REST
          activeTableErrorSubscription = client.subscribe(
            `/topic/table/${tableId}/cart/errors`,
            (message) => {
              try {
                const errPayload = JSON.parse(message.body) as SharedCartErrorEvent;
                const myDeviceId = get().deviceId;
                if (!errPayload.deviceId || errPayload.deviceId === myDeviceId) {
                  set({
                    sharedCartError:
                      errPayload.message ||
                      'Không thể cập nhật giỏ hàng lúc này. Đã đồng bộ lại trạng thái mới nhất của bàn.',
                  });
                  get().syncSharedCartFromRest(tableId);
                }
              } catch {
                // Bỏ qua frame lỗi không hợp lệ
              }
            }
          );
        };

        client.onConnect = async () => {
          set({ isSharedCartConnected: true });
          // Luật thép Reconnect REST Sync (Rule 03 / AC-06):
          // Đồng bộ snapshot REST mới nhất trước khi xử lý luồng STOMP mới
          await get().syncSharedCartFromRest(tableId);
          subscribeTableCart();
        };

        client.onDisconnect = () => {
          set({ isSharedCartConnected: false });
        };

        client.onWebSocketClose = () => {
          set({ isSharedCartConnected: false });
        };

        // Risk Matrix #1: Ngắt STOMP khi ẩn tab mobile, tự gọi REST Sync + kết nối lại khi mở lại
        if (typeof document !== 'undefined') {
          activeVisibilityHandler = () => {
            if (document.visibilityState === 'hidden') {
              if (activeTableStompClient?.active) {
                activeTableStompClient.deactivate();
              }
            } else if (document.visibilityState === 'visible') {
              get().syncSharedCartFromRest(tableId);
              if (activeTableStompClient && !activeTableStompClient.active) {
                activeTableStompClient.activate();
              }
            }
          };
          document.addEventListener('visibilitychange', activeVisibilityHandler);
        }

        // Gọi REST Sync lần đầu ngay lập tức + kích hoạt STOMP
        get().syncSharedCartFromRest(tableId);
        client.activate();
      },

      disconnectSharedCart: () => {
        if (typeof document !== 'undefined' && activeVisibilityHandler) {
          document.removeEventListener('visibilitychange', activeVisibilityHandler);
          activeVisibilityHandler = null;
        }
        if (notesSyncTimer) {
          clearTimeout(notesSyncTimer);
          notesSyncTimer = null;
        }
        if (allergySyncTimer) {
          clearTimeout(allergySyncTimer);
          allergySyncTimer = null;
        }
        suppressRemoteNotesUntil = 0;
        suppressRemoteAllergyUntil = 0;
        pendingSharedActions.length = 0;
        activeTableSubscription?.unsubscribe();
        activeTableSubscription = null;
        activeTableErrorSubscription?.unsubscribe();
        activeTableErrorSubscription = null;
        if (activeTableStompClient?.active) {
          activeTableStompClient.deactivate();
        }
        activeTableStompClient = null;
        activeSubscribedTableId = null;
        activeOrderSubmittedCallback = null;
        set({ isSharedCartConnected: false, sharedCartVersion: 0 });
      },

      lockSubmitForTable: async () => {
        const state = get();
        if (!state.tableId || !state.tableToken) return true;
        const req: SharedCartActionRequest = {
          action: 'LOCK_SUBMIT',
          deviceId: state.deviceId,
          actorName: state.actorName,
          idempotencyKey: generateIdempotencyKey(),
        };
        try {
          if (state.isSharedCartConnected) {
            const snapshot = await customerMenuService.applySharedCartAction(
              state.tableId,
              req
            );
            get().applyRemoteCartSnapshot(snapshot);
          } else {
            set({
              isSubmitLocked: true,
              submitLockedBy: state.actorName,
              submitLockExpiresAt: new Date(Date.now() + 10_000).toISOString(),
            });
          }
          return true;
        } catch (err) {
          const apiErr = err as { status?: number };
          if (apiErr.status === 409) {
            return false;
          }
          // Lỗi mạng/fallback -> vẫn cho phép gửi đơn bình thường để không kẹt khách
          return true;
        }
      },

      unlockSubmitForTable: async () => {
        const state = get();
        set({
          isSubmitLocked: false,
          submitLockedBy: null,
          submitLockExpiresAt: null,
        });
        if (!state.tableId || !state.tableToken || !state.isSharedCartConnected) {
          return;
        }
        publishSharedCartAction(state.tableId, {
          action: 'UNLOCK_SUBMIT',
          deviceId: state.deviceId,
          actorName: state.actorName,
          idempotencyKey: generateIdempotencyKey(),
        });
      },

      submitOrderToKitchen: async (idempotencyKey?: string) => {
        const state = get();
        const keyToUse =
          idempotencyKey || state.currentIdempotencyKey || generateIdempotencyKey();
        if (!state.currentIdempotencyKey) {
          set({ currentIdempotencyKey: keyToUse });
        }

        if (state.items.length === 0) {
          set({ lastIdempotencyKey: keyToUse });
          return null;
        }

        const reqItems: CreateCustomerOrderItemRequest[] = state.items.map(
          (cartItem) => {
            const modifierText = cartItem.selectedModifiers
              .map((m) => `${m.name}: ${m.selected}`)
              .join(', ');
            const fullNotes = [modifierText, cartItem.note]
              .filter(Boolean)
              .join(' | ');

            const selectedOptionIds = cartItem.selectedModifiers
              .map((m) => (m as { optionId?: string }).optionId)
              .filter((id): id is string => Boolean(id));

            return {
              dishId: cartItem.dish.id,
              quantity: cartItem.quantity,
              notes: fullNotes || null,
              allergyNote: state.tableAllergyNote.trim() || null,
              ...(selectedOptionIds.length > 0 ? { selectedOptionIds } : {}),
              sourceTableId: cartItem.addedByTableId ?? state.tableId ?? null,
            };
          }
        );

        const req: CreateCustomerOrderRequest = {
          tableId: state.tableId || '',
          items: reqItems,
          customerNotes: state.customerNotes || null,
          idempotencyKey: keyToUse,
          fromSharedCart: true,
        };

        const order = await customerMenuService.createOrder(req);

        const updatedBatches = syncOrderResponseToBatches(
          order,
          state.placedBatches,
          state.dishImageMap
        );
        set({
          activeOrderId: order.id,
          activeOrderCode: order.orderCode,
          activeOrderTotal: order.totalAmount,
          placedBatches: updatedBatches,
          lastIdempotencyKey: keyToUse,
          currentIdempotencyKey: null,
          items: [],
          customerNotes: '',
          tableAllergyNote: '',
          isSubmitLocked: false,
          submitLockedBy: null,
          submitLockExpiresAt: null,
          lastSubmittedOrderId: order.id,
        });

        return order;
      },

      expeditePlacedItem: (itemId) => {
        set((state) => ({
          placedBatches: state.placedBatches.map((batch) => ({
            ...batch,
            items: batch.items.map((item) =>
              item.id === itemId ? { ...item, expedited: true } : item
            ),
          })),
        }));
      },

      getTotalAmount: () => {
        const { items } = get();
        return items.reduce((sum, item) => sum + getCartItemUnitPrice(item) * item.quantity, 0);
      },

      getTotalItemCount: () => {
        const { items } = get();
        return items.reduce((sum, item) => sum + item.quantity, 0);
      },

      getDishQuantityInCart: (dishId) => {
        const { items } = get();
        return items
          .filter((item) => item.dish.id === dishId)
          .reduce((sum, item) => sum + item.quantity, 0);
      },

      getPlacedSubtotal: () => {
        const { placedBatches } = get();
        return placedBatches.reduce(
          (batchSum, batch) =>
            batchSum +
            batch.items.reduce(
              (itemSum, item) =>
                item.status === 'REJECTED'
                  ? itemSum
                  : itemSum + item.unitPrice * item.quantity,
              0
            ),
          0
        );
      },

      getPlacedItemCount: () => {
        const { placedBatches } = get();
        return placedBatches.reduce(
          (batchSum, batch) =>
            batchSum +
            batch.items.reduce(
              (itemSum, item) =>
                item.status === 'REJECTED' ? itemSum : itemSum + item.quantity,
              0
            ),
          0
        );
      },
    }),
    {
      name: 'pho-co-customer-cart',
      storage: createJSONStorage(() => safeLocalStorage),
      partialize: (state) => ({
        tableId: state.tableId,
        tableNumber: state.tableNumber,
        tableToken: state.tableToken,
        activeOrderId: state.activeOrderId,
        activeOrderCode: state.activeOrderCode,
        activeOrderTotal: state.activeOrderTotal,
        items: state.items,
        customerNotes: state.customerNotes,
        tableAllergyNote: state.tableAllergyNote,
        placedBatches: state.placedBatches,
        currentIdempotencyKey: state.currentIdempotencyKey,
        lastIdempotencyKey: state.lastIdempotencyKey,
        hasMemberPromo: state.hasMemberPromo,
        lastPaymentMethod: state.lastPaymentMethod,
        lastPaidTotal: state.lastPaidTotal,
        lastPaidReceipt: state.lastPaidReceipt,
        dishImageMap: state.dishImageMap,
        deviceId: state.deviceId,
        actorName: state.actorName,
      }),
    }
  )
);
