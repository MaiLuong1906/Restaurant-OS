
import { create } from 'zustand';
import { persist, createJSONStorage, type StateStorage } from 'zustand/middleware';
import type { Dish, CartItem } from '../types';
import type { PlacedBatch } from '../lib/customer-menu-data';
import { syncOrderResponseToBatches } from '../lib/customerOrderAdapter';
import { generateIdempotencyKey } from '../lib/utils';
import {
  customerMenuService,
  type CustomerOrderResponse,
  type CreateCustomerOrderRequest,
  type CreateCustomerOrderItemRequest,
} from '../services/customerMenuService';

export type CustomerPaymentMethod = 'vietqr' | 'cash' | 'pos';

export function getCartLineId(
  dishId: string,
  selectedModifiers: { name: string; selected: string; extraPrice: number }[] = []
): string {
  return `${dishId}::${JSON.stringify(selectedModifiers)}`;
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
  dishImageMap: Record<string, string>;
  registerDishImages: (dishes: { id: string; imageUrl?: string | null }[]) => void;
  setTable: (
    tableId: string,
    tableNumber: string,
    tableToken?: string | null,
    activeOrderId?: string | null
  ) => void;
  setActiveOrderId: (orderId: string | null) => void;
  syncOrder: (order: CustomerOrderResponse) => void;
  addItem: (
    dish: Dish,
    selectedModifiers?: { name: string; selected: string; extraPrice: number }[],
    note?: string,
    quantity?: number
  ) => void;
  removeItem: (lineIdOrDishId: string) => void;
  updateQuantity: (lineIdOrDishId: string, delta: number) => void;
  updateItemNote: (lineIdOrDishId: string, note: string) => void;
  setNotes: (notes: string) => void;
  setTableAllergyNote: (note: string) => void;
  getOrGenerateIdempotencyKey: () => string;
  setHasMemberPromo: (enabled: boolean) => void;
  recordPayment: (method: CustomerPaymentMethod, total: number) => void;
  clearCart: () => void;
  clearPlacedBatches: () => void;
  submitOrderToKitchen: (idempotencyKey?: string) => Promise<CustomerOrderResponse | null>;
  expeditePlacedItem: (itemId: string) => void;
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
      dishImageMap: {},

      registerDishImages: (dishes) => {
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
          return { dishImageMap: updated, placedBatches: refreshedBatches };
        });
      },

      setTable: (tableId, tableNumber, tableToken, activeOrderId) =>
        set((state) => {
          const isDifferentTable = state.tableId && state.tableId !== tableId;
          return {
            tableId,
            tableNumber,
            tableToken: tableToken !== undefined ? tableToken : state.tableToken,
            activeOrderId: activeOrderId !== undefined ? activeOrderId : (isDifferentTable ? null : state.activeOrderId),
            activeOrderCode: isDifferentTable ? null : state.activeOrderCode,
            activeOrderTotal: isDifferentTable ? null : state.activeOrderTotal,
            // Xóa sạch batch giả lập cũ nếu đổi sang bàn mới
            placedBatches: isDifferentTable ? [] : state.placedBatches,
            items: isDifferentTable ? [] : state.items,
          };
        }),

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

      addItem: (dish, selectedModifiers = [], note = '', quantity = 1) => {
        set((state) => {
          const updatedImageMap = (dish.id && dish.imageUrl)
            ? { ...state.dishImageMap, [dish.id]: dish.imageUrl }
            : state.dishImageMap;

          const targetLineId = getCartLineId(dish.id, selectedModifiers);
          const existingIndex = state.items.findIndex(
            (item) =>
              getCartLineId(item.dish.id, item.selectedModifiers) ===
              targetLineId
          );

          if (existingIndex > -1) {
            const updated = [...state.items];
            updated[existingIndex] = {
              ...updated[existingIndex],
              quantity: updated[existingIndex].quantity + quantity,
              note: note || updated[existingIndex].note,
            };
            return { items: updated, dishImageMap: updatedImageMap, currentIdempotencyKey: null };
          }

          return {
            dishImageMap: updatedImageMap,
            currentIdempotencyKey: null,
            items: [
              ...state.items,
              { dish, quantity, selectedModifiers, note },
            ],
          };
        });
      },

      removeItem: (lineIdOrDishId) => {
        set((state) => ({
          currentIdempotencyKey: null,
          items: state.items.filter(
            (item) => !matchesTargetLine(item, lineIdOrDishId)
          ),
        }));
      },

      updateQuantity: (lineIdOrDishId, delta) => {
        set((state) => {
          // If a plain dishId is passed (e.g. from menu quick-stepper) and multiple lines exist,
          // prioritize the default line (empty modifiers) or the last added line for that dish
          let targetKey = lineIdOrDishId;
          if (!lineIdOrDishId.includes('::')) {
            const matchingLines = state.items.filter(
              (i) => i.dish.id === lineIdOrDishId
            );
            if (matchingLines.length > 1) {
              const defaultLine =
                matchingLines.find(
                  (i) => i.selectedModifiers.length === 0
                ) ?? matchingLines[matchingLines.length - 1];
              targetKey = getCartLineId(
                defaultLine.dish.id,
                defaultLine.selectedModifiers
              );
            }
          }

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
      },

      updateItemNote: (lineIdOrDishId, note) => {
        set((state) => ({
          currentIdempotencyKey: null,
          items: state.items.map((item) =>
            matchesTargetLine(item, lineIdOrDishId) ? { ...item, note } : item
          ),
        }));
      },

      setNotes: (notes) => set({ customerNotes: notes }),

      setTableAllergyNote: (note) => set({ tableAllergyNote: note }),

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

      clearCart: () => set({ items: [], customerNotes: '', tableAllergyNote: '', currentIdempotencyKey: null }),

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

        // Chuyển đổi giỏ hàng sang payload API theo chuẩn OrderDtos
        const reqItems: CreateCustomerOrderItemRequest[] = state.items.map((cartItem) => {
          const modifierText = cartItem.selectedModifiers
            .map((m) => `${m.name}: ${m.selected}${m.extraPrice > 0 ? ` (+${m.extraPrice}đ)` : ''}`)
            .join(', ');
          const fullNotes = [modifierText, cartItem.note].filter(Boolean).join(' | ');

          return {
            dishId: cartItem.dish.id,
            quantity: cartItem.quantity,
            notes: fullNotes || null,
            allergyNote: state.tableAllergyNote.trim() || null,
          };
        });

        const req: CreateCustomerOrderRequest = {
          tableId: state.tableId || '',
          items: reqItems,
          customerNotes: state.customerNotes || null,
          idempotencyKey: keyToUse,
        };

        const order = await customerMenuService.createOrder(req);

        // Đồng bộ kết quả tạo đơn thật từ DB vào placedBatches & activeOrderId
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
        return items.reduce((sum, item) => sum + item.dish.price * item.quantity, 0);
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
              (itemSum, item) => itemSum + item.unitPrice * item.quantity,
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
            batch.items.reduce((itemSum, item) => itemSum + item.quantity, 0),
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
        items: state.items,
        customerNotes: state.customerNotes,
        tableAllergyNote: state.tableAllergyNote,
        placedBatches: state.placedBatches,
        currentIdempotencyKey: state.currentIdempotencyKey,
        lastIdempotencyKey: state.lastIdempotencyKey,
        hasMemberPromo: state.hasMemberPromo,
        lastPaymentMethod: state.lastPaymentMethod,
        lastPaidTotal: state.lastPaidTotal,
        dishImageMap: state.dishImageMap,
      }),
    }
  )
);
