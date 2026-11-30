import { describe, it, expect, beforeEach, vi } from 'vitest';
import { useCartStore, getCartLineId } from '../useCartStore';
import { Dish } from '@/types';
import { customerMenuService } from '../../services/customerMenuService';

const MOCK_DISH: Dish = {
  id: 'dish-test-1',
  name: 'Phở Bò Đặc Biệt',
  price: 75000,
  category: 'MAIN',
  isAvailable: true,
};

describe('useCartStore - Quản lý giỏ hàng & Tính tiền nguyên VND', () => {
  beforeEach(() => {
    useCartStore.getState().clearCart();
    useCartStore.getState().clearPlacedBatches();
  });

  it('phải thêm món vào giỏ và tính đúng tổng tiền VND', () => {
    const store = useCartStore.getState();
    store.addItem(MOCK_DISH);

    expect(useCartStore.getState().items.length).toBe(1);
    expect(useCartStore.getState().getTotalItemCount()).toBe(1);
    expect(useCartStore.getState().getTotalAmount()).toBe(75000);
  });

  it('phải tăng số lượng khi thêm cùng một món', () => {
    const store = useCartStore.getState();
    store.addItem(MOCK_DISH);
    store.addItem(MOCK_DISH);

    expect(useCartStore.getState().items.length).toBe(1);
    expect(useCartStore.getState().items[0].quantity).toBe(2);
    expect(useCartStore.getState().getTotalAmount()).toBe(150000);
  });

  it('phải tính đúng tổng tiền món theo giá portion và không tính gộp extraPrice tách rời', () => {
    const store = useCartStore.getState();
    store.addItem(MOCK_DISH, [
      { name: 'Topping', selected: 'Thịt bò thêm', extraPrice: 20000 },
    ]);

    // Tổng tiền giỏ hàng tính theo giá món (portion), phụ thu hiển thị dạng ghi chú
    expect(useCartStore.getState().getTotalAmount()).toBe(75000);
  });

  it('phải giữ nguyên idempotencyKey khi retry sau lỗi và chỉ sinh mới khi giỏ thay đổi', () => {
    const store = useCartStore.getState();
    store.addItem(MOCK_DISH);

    const key1 = store.getOrGenerateIdempotencyKey();
    expect(key1).toBeTruthy();
    // Gọi lại lần 2 khi chưa đổi giỏ phải giữ nguyên key
    const key2 = store.getOrGenerateIdempotencyKey();
    expect(key2).toBe(key1);

    // Khi thêm món hoặc thay đổi số lượng, key phải được reset để sinh key mới
    store.updateQuantity(MOCK_DISH.id, 1);
    const key3 = store.getOrGenerateIdempotencyKey();
    expect(key3).toBeTruthy();
    expect(key3).not.toBe(key1);
  });

  it('phải gửi kèm allergyNote khi khách khai báo dị ứng', async () => {
    const store = useCartStore.getState();
    store.addItem(MOCK_DISH);
    store.setTableAllergyNote('Dị ứng lạc/đậu phộng');

    const mockOrderResponse = {
      id: '00000000-0000-0000-0000-000000000088',
      tableId: '00000000-0000-0000-0000-000000000001',
      orderCode: 'ORD-888',
      status: 'PLACED',
      totalAmount: 75000,
      createdAt: new Date().toISOString(),
      items: [
        {
          id: 'placed-item-allergy',
          dishId: MOCK_DISH.id,
          dishNameSnapshot: MOCK_DISH.name,
          quantity: 1,
          unitPrice: 75000,
          status: 'WAITING',
          allergyNote: 'Dị ứng lạc/đậu phộng',
          createdAt: new Date().toISOString(),
        },
      ],
    };

    const spy = vi.spyOn(customerMenuService, 'createOrder').mockResolvedValueOnce(mockOrderResponse);

    await store.submitOrderToKitchen();

    expect(spy).toHaveBeenCalledWith(
      expect.objectContaining({
        items: [
          expect.objectContaining({
            allergyNote: 'Dị ứng lạc/đậu phộng',
          }),
        ],
      })
    );
  });

  it('phải xóa sạch giỏ khi gọi clearCart', () => {
    const store = useCartStore.getState();
    store.addItem(MOCK_DISH);
    store.clearCart();

    expect(useCartStore.getState().items.length).toBe(0);
    expect(useCartStore.getState().getTotalAmount()).toBe(0);
  });

  it('phải tách dòng khi cùng món có modifier khác nhau và thao tác xóa/tăng giảm độc lập theo lineId', () => {
    const store = useCartStore.getState();
    const largeMod = [
      { name: 'Kích thước phần', selected: 'Phần lớn', extraPrice: 50000 },
    ];

    // Thêm dòng chuẩn (không modifier) và dòng phần lớn
    store.addItem(MOCK_DISH, []);
    store.addItem(MOCK_DISH, largeMod);

    expect(useCartStore.getState().items.length).toBe(2);
    expect(useCartStore.getState().getDishQuantityInCart(MOCK_DISH.id)).toBe(2);

    const standardLineId = getCartLineId(MOCK_DISH.id, []);
    const largeLineId = getCartLineId(MOCK_DISH.id, largeMod);

    // Tăng số lượng chỉ riêng dòng phần lớn
    store.updateQuantity(largeLineId, 2);
    expect(useCartStore.getState().items[0].quantity).toBe(1);
    expect(useCartStore.getState().items[1].quantity).toBe(3);

    // Cập nhật ghi chú chỉ riêng dòng chuẩn
    store.updateItemNote(standardLineId, 'Không hành');
    expect(useCartStore.getState().items[0].note).toBe('Không hành');
    expect(useCartStore.getState().items[1].note).toBe('');

    // Xóa dòng chuẩn không làm mất dòng phần lớn
    store.removeItem(standardLineId);
    expect(useCartStore.getState().items.length).toBe(1);
    expect(useCartStore.getState().items[0].selectedModifiers).toEqual(largeMod);
  });

  it('phải gửi đơn xuống bếp với trạng thái WAITING, lưu activeOrderId, idempotencyKey và làm trống giỏ', async () => {
    const store = useCartStore.getState();
    store.addItem(
      MOCK_DISH,
      [{ name: 'Món kèm', selected: 'Thêm quẩy', extraPrice: 10000 }],
      'Nước béo',
      2
    );

    const mockOrderResponse = {
      id: '00000000-0000-0000-0000-000000000099',
      tableId: '00000000-0000-0000-0000-000000000001',
      orderCode: 'ORD-999',
      status: 'PLACED',
      totalAmount: 170000,
      createdAt: new Date().toISOString(),
      items: [
        {
          id: 'placed-item-1',
          dishId: MOCK_DISH.id,
          dishNameSnapshot: MOCK_DISH.name,
          quantity: 2,
          unitPrice: 85000,
          status: 'WAITING',
          notes: 'Món kèm: Thêm quẩy (+10000đ) | Nước béo',
          createdAt: new Date().toISOString(),
        },
      ],
    };

    vi.spyOn(customerMenuService, 'createOrder').mockResolvedValueOnce(mockOrderResponse);

    const res = await store.submitOrderToKitchen('idem-uuid-123456');

    expect(res).toEqual(mockOrderResponse);
    const state = useCartStore.getState();
    expect(state.items.length).toBe(0);
    expect(state.activeOrderId).toBe('00000000-0000-0000-0000-000000000099');
    expect(state.lastIdempotencyKey).toBe('idem-uuid-123456');
    expect(state.placedBatches.length).toBe(1);
    expect(state.placedBatches[0].items[0].status).toBe('WAITING');
    expect(state.placedBatches[0].items[0].unitPrice).toBe(85000);
    expect(state.placedBatches[0].items[0].quantity).toBe(2);
    expect(state.getPlacedItemCount()).toBe(2);
    expect(state.getPlacedSubtotal()).toBe(170000);
  });

  it('phải giữ nguyên giỏ hàng khi gửi đơn xuống bếp thất bại (400 món tạm hết)', async () => {
    const store = useCartStore.getState();
    store.addItem(MOCK_DISH, [], '', 1);

    vi.spyOn(customerMenuService, 'createOrder').mockRejectedValueOnce(
      new Error('Món tạm hết: Phở Bò Đặc Biệt')
    );

    await expect(store.submitOrderToKitchen('idem-fail-1')).rejects.toThrow(
      'Món tạm hết: Phở Bò Đặc Biệt'
    );

    const state = useCartStore.getState();
    expect(state.items.length).toBe(1); // Giữ nguyên giỏ hàng không làm mất chọn món của khách
    expect(state.items[0].dish.id).toBe(MOCK_DISH.id);
  });

  it('phải đánh dấu giục món (expeditePlacedItem) chính xác', async () => {
    const store = useCartStore.getState();
    store.addItem(MOCK_DISH);

    const mockOrderResponse = {
      id: '00000000-0000-0000-0000-000000000099',
      tableId: '00000000-0000-0000-0000-000000000001',
      orderCode: 'ORD-999',
      status: 'PLACED',
      totalAmount: 75000,
      createdAt: new Date().toISOString(),
      items: [
        {
          id: 'placed-item-expedite',
          dishId: MOCK_DISH.id,
          dishNameSnapshot: MOCK_DISH.name,
          quantity: 1,
          unitPrice: 75000,
          status: 'WAITING',
          createdAt: new Date().toISOString(),
        },
      ],
    };

    vi.spyOn(customerMenuService, 'createOrder').mockResolvedValueOnce(mockOrderResponse);

    await store.submitOrderToKitchen('idem-expedite-001');

    const placedItemId =
      useCartStore.getState().placedBatches[0].items[0].id;
    expect(
      useCartStore.getState().placedBatches[0].items[0].expedited
    ).toBe(false);

    store.expeditePlacedItem(placedItemId);
    expect(
      useCartStore.getState().placedBatches[0].items[0].expedited
    ).toBe(true);
  });
});
