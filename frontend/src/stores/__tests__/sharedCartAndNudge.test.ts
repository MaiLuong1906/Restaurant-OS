import { describe, it, expect, beforeEach, vi } from 'vitest';
import { useCartStore } from '../useCartStore';
import { customerMenuService } from '../../services/customerMenuService';

describe('useCartStore - Giỏ Hàng Nhóm, Table Session & Customer Nudge', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    useCartStore.setState({
      tableToken: null,
      isTableHost: false,
      pinVerified: false,
    });
    useCartStore.getState().disconnectSharedCart();
    useCartStore.getState().clearCart();
    useCartStore.getState().clearPlacedBatches();
    useCartStore.setState({
      tableId: '00000000-0000-0000-0000-000000000004',
      tableNumber: 'Bàn 04',
      tableToken: 'qr-token-table-4',
      isTableHost: true,
      sessionPin: '8492',
      pinVerified: true,
      isSubmitLocked: false,
      submitLockedBy: null,
      submitLockExpiresAt: null,
      sharedCartVersion: 0,
      sharedCartError: null,
      lastSyncedAt: null,
    });
  });

  it('AC-03 & AC-04: applyRemoteCartSnapshot đồng bộ danh sách món, tên người thêm và tổng tiền nguyên VND', () => {
    const store = useCartStore.getState();

    store.applyRemoteCartSnapshot({
      tableId: '00000000-0000-0000-0000-000000000004',
      items: [
        {
          itemKey: 'dish-pho::[]',
          dishId: 'dish-pho',
          dishName: 'Phở Bò Tái Lăn',
          unitPrice: 75000,
          quantity: 2,
          notes: 'Ít hành',
          modifiers: '[]',
          addedByDeviceId: 'dev-member-2',
          addedByName: 'Mai Lượng',
          addedAt: '2026-12-01T12:00:00.000Z',
        },
      ],
      totalAmount: 150000,
      isSubmitLocked: false,
      submitLockedBy: null,
      submitLockExpiresAt: null,
      version: 3,
    });

    const next = useCartStore.getState();
    expect(next.items).toHaveLength(1);
    expect(next.items[0].dish.name).toBe('Phở Bò Tái Lăn');
    expect(next.items[0].addedByName).toBe('Mai Lượng');
    expect(next.getTotalAmount()).toBe(150000);
    expect(next.sharedCartVersion).toBe(3);
  });

  it('AC-05: applyRemoteCartSnapshot cập nhật trạng thái khóa gửi bếp LOCK_SUBMIT từ thành viên khác', () => {
    const store = useCartStore.getState();
    const expiresAt = new Date(Date.now() + 10_000).toISOString();

    store.applyRemoteCartSnapshot({
      tableId: '00000000-0000-0000-0000-000000000004',
      items: [],
      totalAmount: 0,
      isSubmitLocked: true,
      submitLockedBy: 'Khách 2',
      submitLockExpiresAt: expiresAt,
      version: 4,
    });

    const next = useCartStore.getState();
    expect(next.isSubmitLocked).toBe(true);
    expect(next.submitLockedBy).toBe('Khách 2');
    expect(next.submitLockExpiresAt).toBe(expiresAt);
  });

  it('AC-06: syncSharedCartFromRest gọi REST GET cart và reconcile state', async () => {
    const spy = vi.spyOn(customerMenuService, 'getSharedTableCart').mockResolvedValueOnce({
      tableId: '00000000-0000-0000-0000-000000000004',
      items: [
        {
          itemKey: 'dish-bun-cha::[]',
          dishId: 'dish-bun-cha',
          dishName: 'Bún Chả Than Hoa',
          unitPrice: 65000,
          quantity: 1,
          modifiers: '[]',
          addedByName: 'Chủ bàn',
        },
      ],
      totalAmount: 65000,
      isSubmitLocked: false,
      version: 2,
    });

    await useCartStore
      .getState()
      .syncSharedCartFromRest('00000000-0000-0000-0000-000000000004');

    expect(spy).toHaveBeenCalledWith('00000000-0000-0000-0000-000000000004');
    expect(useCartStore.getState().items).toHaveLength(1);
    expect(useCartStore.getState().getTotalAmount()).toBe(65000);
  });

  it('AC-01 & AC-02: Đổi bàn mới qua setTable tự động xóa sessionPin & trạng thái khóa cũ; giữ pinVerified nếu trùng bàn & token', () => {
    useCartStore
      .getState()
      .setTable('00000000-0000-0000-0000-000000000004', 'Bàn 04', 'qr-token-table-4');
    expect(useCartStore.getState().pinVerified).toBe(true);

    useCartStore
      .getState()
      .setTable('00000000-0000-0000-0000-000000000004', 'Bàn 04', null);
    expect(useCartStore.getState().pinVerified).toBe(false);
    expect(useCartStore.getState().tableToken).toBeNull();

    useCartStore
      .getState()
      .setTable('00000000-0000-0000-0000-000000000009', 'Bàn 09', 'qr-token-9');

    const state = useCartStore.getState();
    expect(state.tableNumber).toBe('Bàn 09');
    expect(state.sessionPin).toBeNull();
    expect(state.pinVerified).toBe(false);
    expect(state.isSubmitLocked).toBe(false);
  });

  it('updateItemNote cập nhật ghi chú cục bộ và gửi UPDATE_NOTE qua REST fallback', () => {
    useCartStore.setState({ isSharedCartConnected: true });
    useCartStore.getState().applyRemoteCartSnapshot({
      tableId: '00000000-0000-0000-0000-000000000004',
      items: [
        {
          itemKey: 'dish-wagyu::[]',
          dishId: 'dish-wagyu',
          dishName: 'Bò Lúc Lắc',
          unitPrice: 520000,
          quantity: 1,
          modifiers: '[]',
          addedByName: 'Khách 2',
        },
      ],
      totalAmount: 520000,
      isSubmitLocked: false,
      version: 1,
    });

    const spy = vi
      .spyOn(customerMenuService, 'applySharedCartAction')
      .mockResolvedValueOnce({
        tableId: '00000000-0000-0000-0000-000000000004',
        items: [],
        totalAmount: 0,
        isSubmitLocked: false,
        version: 2,
      });

    useCartStore.getState().updateItemNote('dish-wagyu::[]', 'Chín vừa medium rare');

    expect(useCartStore.getState().items[0].note).toBe('Chín vừa medium rare');
    expect(spy).toHaveBeenCalledWith(
      '00000000-0000-0000-0000-000000000004',
      expect.objectContaining({
        action: 'UPDATE_NOTE',
        itemKey: 'dish-wagyu::[]',
        notes: 'Chín vừa medium rare',
      })
    );
  });

  it('setNotes & setTableAllergyNote đồng bộ ghi chú chung và cảnh báo dị ứng qua REST fallback', () => {
    useCartStore.setState({ isSharedCartConnected: true });
    const spy = vi
      .spyOn(customerMenuService, 'applySharedCartAction')
      .mockResolvedValue({
        tableId: '00000000-0000-0000-0000-000000000004',
        items: [],
        totalAmount: 0,
        isSubmitLocked: false,
        version: 2,
      });

    useCartStore.getState().setNotes('Mang nước lên trước', true);
    useCartStore.getState().setTableAllergyNote('Dị ứng lạc', true);

    expect(spy).toHaveBeenCalledWith(
      '00000000-0000-0000-0000-000000000004',
      expect.objectContaining({
        action: 'UPDATE_CUSTOMER_NOTES',
        customerNotes: 'Mang nước lên trước',
      })
    );
    expect(spy).toHaveBeenCalledWith(
      '00000000-0000-0000-0000-000000000004',
      expect.objectContaining({
        action: 'UPDATE_ALLERGY_NOTE',
        tableAllergyNote: 'Dị ứng lạc',
      })
    );
  });

  it('applyRemoteCartSnapshot đồng bộ customerNotes & tableAllergyNote từ thành viên khác', () => {
    useCartStore.getState().applyRemoteCartSnapshot({
      tableId: '00000000-0000-0000-0000-000000000004',
      items: [],
      totalAmount: 0,
      isSubmitLocked: false,
      version: 5,
      customerNotes: 'Ít cay cho trẻ em',
      tableAllergyNote: 'Không hải sản',
    });

    const state = useCartStore.getState();
    expect(state.customerNotes).toBe('Ít cay cho trẻ em');
    expect(state.tableAllergyNote).toBe('Không hải sản');
  });

  it('AC-08: recordItemNudge cập nhật số lần nhắc và thời gian nhắc gần nhất cho đúng món', () => {
    useCartStore.setState({
      placedBatches: [
        {
          id: 'batch-1',
          batchNumber: 1,
          title: 'Đợt 1',
          submittedAt: '12:00',
          isCompleted: false,
          items: [
            {
              id: 'item-1',
              dishId: 'dish-1',
              dishName: 'Phở Bò',
              description: 'Nóng',
              imageUrl: '',
              unitLabel: '1 phần',
              quantity: 1,
              unitPrice: 70000,
              status: 'WAITING',
              nudgeCount: 0,
              lastNudgedAt: null,
            },
          ],
        },
      ],
    });

    const nudgedAt = '2026-12-01T12:20:00.000Z';
    useCartStore.getState().recordItemNudge('item-1', 1, nudgedAt);

    const updatedItem = useCartStore.getState().placedBatches[0].items[0];
    expect(updatedItem.nudgeCount).toBe(1);
    expect(updatedItem.lastNudgedAt).toBe(nudgedAt);
  });

  it('SF-5: submitOrderToKitchen gửi kèm cờ fromSharedCart = true để Backend chỉ xóa giỏ cho đơn từ khách', async () => {
    useCartStore.getState().applyRemoteCartSnapshot({
      tableId: '00000000-0000-0000-0000-000000000004',
      items: [
        {
          itemKey: 'dish-1::[]',
          dishId: '00000000-0000-0000-0000-000000000099',
          dishName: 'Phở Gà',
          unitPrice: 60000,
          quantity: 1,
          modifiers: '[]',
        },
      ],
      totalAmount: 60000,
      isSubmitLocked: false,
      version: 1,
    });

    const createOrderSpy = vi
      .spyOn(customerMenuService, 'createOrder')
      .mockResolvedValueOnce({
        id: '00000000-0000-0000-0000-000000000777',
        tableId: '00000000-0000-0000-0000-000000000004',
        orderCode: 'ORD-777',
        status: 'PLACED',
        totalAmount: 60000,
        createdAt: '2026-12-01T12:00:00.000Z',
        items: [],
      });

    await useCartStore.getState().submitOrderToKitchen('idem-shared-1');

    expect(createOrderSpy).toHaveBeenCalledWith(
      expect.objectContaining({
        tableId: '00000000-0000-0000-0000-000000000004',
        idempotencyKey: 'idem-shared-1',
        fromSharedCart: true,
      })
    );
  });

  it('SF-8: khi thao tác giỏ hàng bị từ chối 4xx sẽ ghi nhận sharedCartError và tự đồng bộ lại giỏ từ REST', async () => {
    useCartStore.setState({ isSharedCartConnected: true, sharedCartError: null });

    vi.spyOn(customerMenuService, 'applySharedCartAction').mockRejectedValueOnce({
      status: 423,
      message: 'Giỏ hàng đang được gửi xuống bếp bởi Khách 1.',
    });
    const syncSpy = vi
      .spyOn(customerMenuService, 'getSharedTableCart')
      .mockResolvedValueOnce({
        tableId: '00000000-0000-0000-0000-000000000004',
        items: [],
        totalAmount: 0,
        isSubmitLocked: true,
        submitLockedBy: 'Khách 1',
        version: 9,
      });

    useCartStore.getState().clearCart();

    // Đợi microtask xử lý catch bất đồng bộ
    await new Promise((r) => setTimeout(r, 10));

    expect(useCartStore.getState().sharedCartError).toContain('Khách 1');
    expect(syncSpy).toHaveBeenCalledWith('00000000-0000-0000-0000-000000000004');

    useCartStore.getState().clearSharedCartError();
    expect(useCartStore.getState().sharedCartError).toBeNull();
  });

  it('M2 & M3: PIN gate chặn gửi thao tác khi chưa xác thực PIN và không persist sessionPin/pinVerified', () => {
    useCartStore.setState({
      isTableHost: false,
      pinVerified: false,
      sessionPin: '4321',
      tableToken: 'qr-token-table-4',
    });

    const spy = vi.spyOn(customerMenuService, 'applySharedCartAction');
    useCartStore.getState().addItem(
      {
        id: 'dish-unverified',
        name: 'Nem Rán',
        price: 55000,
        category: 'APPETIZER',
        isAvailable: true,
      },
      [],
      '',
      1
    );

    expect(spy).not.toHaveBeenCalled();

    // Kiểm tra cấu hình persist partialize không lưu sessionPin/pinVerified/isTableHost
    const partialize = useCartStore.persist.getOptions().partialize;
    const persisted = partialize ? partialize(useCartStore.getState()) : {};
    expect(persisted).not.toHaveProperty('sessionPin');
    expect(persisted).not.toHaveProperty('pinVerified');
    expect(persisted).not.toHaveProperty('isTableHost');
  });

  it('S9: getOrGenerateIdempotencyKey giữ nguyên key qua nhiều lần retry submit khi lỗi mạng', async () => {
    useCartStore.getState().applyRemoteCartSnapshot({
      tableId: '00000000-0000-0000-0000-000000000004',
      items: [
        {
          itemKey: 'dish-retry::[]',
          dishId: '00000000-0000-0000-0000-000000000055',
          dishName: 'Bún Chả',
          unitPrice: 65000,
          quantity: 1,
          modifiers: '[]',
        },
      ],
      totalAmount: 65000,
      isSubmitLocked: false,
      version: 1,
    });

    const key1 = useCartStore.getState().getOrGenerateIdempotencyKey();
    const createSpy = vi
      .spyOn(customerMenuService, 'createOrder')
      .mockRejectedValueOnce(new Error('Network timeout'))
      .mockResolvedValueOnce({
        id: '00000000-0000-0000-0000-000000000888',
        tableId: '00000000-0000-0000-0000-000000000004',
        orderCode: 'ORD-888',
        status: 'PLACED',
        totalAmount: 65000,
        createdAt: '2026-12-01T12:00:00.000Z',
        items: [],
      });

    await expect(
      useCartStore.getState().submitOrderToKitchen(key1)
    ).rejects.toThrow('Network timeout');

    // Sau lần lỗi mạng, gọi lại getOrGenerateIdempotencyKey phải trả về đúng key cũ
    const key2 = useCartStore.getState().getOrGenerateIdempotencyKey();
    expect(key2).toBe(key1);

    await useCartStore.getState().submitOrderToKitchen(key2);
    expect(createSpy).toHaveBeenNthCalledWith(
      1,
      expect.objectContaining({ idempotencyKey: key1 })
    );
    expect(createSpy).toHaveBeenNthCalledWith(
      2,
      expect.objectContaining({ idempotencyKey: key1 })
    );
  });

  it('M4: reconnect đẩy hàng đợi món thêm lúc mất mạng trước khi áp snapshot và chặn snapshot version cũ', async () => {
    const tableId = '00000000-0000-0000-0000-000000000004';
    useCartStore.setState({
      tableId,
      tableToken: 'qr-token-table-4',
      isTableHost: true,
      pinVerified: true,
      sharedCartVersion: 5,
    });

    // 1. Chặn snapshot cũ (version 3 < 5)
    useCartStore.getState().applyRemoteCartSnapshot({
      tableId,
      items: [],
      totalAmount: 0,
      isSubmitLocked: false,
      version: 3,
    });
    expect(useCartStore.getState().sharedCartVersion).toBe(5);

    // 2. Thêm món khi mất mạng (REST fallback trả lỗi mạng status 0 -> xếp hàng đợi)
    const applySpy = vi
      .spyOn(customerMenuService, 'applySharedCartAction')
      .mockRejectedValueOnce({ status: 0, message: 'Network Error' })
      .mockResolvedValueOnce({
        tableId,
        items: [
          {
            itemKey: 'dish-offline::[]',
            dishId: 'dish-offline',
            dishName: 'Chả Cá Lã Vọng',
            unitPrice: 120000,
            quantity: 1,
            modifiers: '[]',
          },
        ],
        totalAmount: 120000,
        isSubmitLocked: false,
        version: 6,
      });

    useCartStore.getState().addItem(
      {
        id: 'dish-offline',
        name: 'Chả Cá Lã Vọng',
        price: 120000,
        category: 'MAIN',
        isAvailable: true,
      },
      [],
      '',
      1
    );

    await new Promise((r) => setTimeout(r, 15));
    expect(useCartStore.getState().items).toHaveLength(1);
    expect(useCartStore.getState().sharedCartError).toContain('mất kết nối');

    // 3. Reconnect sync: phải replay món offline lên server trước khi đọc snapshot
    vi.spyOn(customerMenuService, 'getSharedTableCart').mockResolvedValueOnce({
      tableId,
      items: [
        {
          itemKey: 'dish-offline::[]',
          dishId: 'dish-offline',
          dishName: 'Chả Cá Lã Vọng',
          unitPrice: 120000,
          quantity: 1,
          modifiers: '[]',
        },
      ],
      totalAmount: 120000,
      isSubmitLocked: false,
      version: 6,
    });

    await useCartStore.getState().syncSharedCartFromRest(tableId);
    expect(applySpy).toHaveBeenCalledTimes(2);
    expect(useCartStore.getState().items).toHaveLength(1);
    expect(useCartStore.getState().items[0].dish.name).toBe('Chả Cá Lã Vọng');
  });

  it('S2: trạng thái hết món (isAvailable: false) từ server được giữ nguyên sau khi sync snapshot', () => {
    useCartStore.getState().registerDishImages([
      { id: 'dish-sold-out', imageUrl: null, isAvailable: false },
    ]);

    useCartStore.getState().applyRemoteCartSnapshot({
      tableId: '00000000-0000-0000-0000-000000000004',
      items: [
        {
          itemKey: 'dish-sold-out::[]',
          dishId: 'dish-sold-out',
          dishName: 'Nem Lụi Nướng',
          unitPrice: 80000,
          quantity: 1,
          modifiers: '[]',
        },
      ],
      totalAmount: 80000,
      isSubmitLocked: false,
      version: 2,
    });

    expect(useCartStore.getState().items).toHaveLength(1);
    expect(useCartStore.getState().items[0].dish.isAvailable).toBe(false);
  });

  it('NEW-FE-MF-1: gọi syncSharedCartFromRest song song khi hàng đợi offline có 2 món [A, B] không làm rơi món B', async () => {
    const tableId = '00000000-0000-0000-0000-000000000004';
    const sentDishIds: string[] = [];

    const applySpy = vi
      .spyOn(customerMenuService, 'applySharedCartAction')
      .mockRejectedValueOnce({ status: 0, message: 'Offline' })
      .mockImplementation(async (_tid, req) => {
        // Trễ nhẹ để mô phỏng 2 tiến trình flush chạy chồng nhau
        await new Promise((r) => setTimeout(r, 15));
        if (req.item?.dishId) {
          sentDishIds.push(req.item.dishId);
        }
        return {
          tableId,
          items: [],
          totalAmount: 0,
          isSubmitLocked: false,
          version: 2,
        };
      });

    // Thêm món A khi mất mạng -> vào hàng đợi [A]
    useCartStore.getState().addItem(
      { id: 'dish-A', name: 'Món A', price: 50000, category: 'MAIN', isAvailable: true },
      [],
      '',
      1
    );
    await new Promise((r) => setTimeout(r, 10));

    // Thêm món B khi hàng đợi chưa trống -> vào hàng đợi [A, B]
    useCartStore.getState().addItem(
      { id: 'dish-B', name: 'Món B', price: 60000, category: 'MAIN', isAvailable: true },
      [],
      '',
      1
    );

    vi.spyOn(customerMenuService, 'getSharedTableCart').mockResolvedValue({
      tableId,
      items: [
        { itemKey: 'dish-A::[]', dishId: 'dish-A', dishName: 'Món A', unitPrice: 50000, quantity: 1, modifiers: '[]' },
        { itemKey: 'dish-B::[]', dishId: 'dish-B', dishName: 'Món B', unitPrice: 60000, quantity: 1, modifiers: '[]' },
      ],
      totalAmount: 110000,
      isSubmitLocked: false,
      version: 3,
    });

    // Gọi sync song song 2 lần (mô phỏng connectSharedCart + onConnect chạy gần nhau)
    await Promise.all([
      useCartStore.getState().syncSharedCartFromRest(tableId),
      useCartStore.getState().syncSharedCartFromRest(tableId),
    ]);

    // 1 lần fail ban đầu của A + đúng 2 lần replay [A, B] = 3 lần gọi, KHÔNG rơi món B!
    expect(applySpy).toHaveBeenCalledTimes(3);
    expect(sentDishIds).toEqual(['dish-A', 'dish-B']);
    expect(useCartStore.getState().items).toHaveLength(2);
  });
});
