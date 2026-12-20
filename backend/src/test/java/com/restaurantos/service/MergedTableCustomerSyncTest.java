package com.restaurantos.service;

import com.restaurantos.dto.CartDtos;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.OrderTableEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.OrderTableRepository;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.security.CustomerTableAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Đồng bộ đặt món, xem đơn & giỏ hàng nhóm cho bàn phụ sau khi gộp bàn")
class MergedTableCustomerSyncTest {

    @Mock private TableRepository tableRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private OrderTableRepository orderTableRepository;
    @Mock private DishRepository dishRepository;
    @Mock private DishPortionRepository dishPortionRepository;
    @Mock private DishRecipeRepository dishRecipeRepository;
    @Mock private InventoryItemRepository inventoryItemRepository;
    @Mock private SimpMessagingTemplate messagingTemplate;
    @Mock private ObjectProvider<OrderTableRepository> orderTableRepoProvider;
    @Mock private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    @Mock private ObjectProvider<TableCartService> tableCartServiceProvider;

    private UUID memberTableId;
    private UUID masterTableId;
    private UUID masterOrderId;
    private TableEntity memberTable;
    private TableEntity masterTable;
    private OrderEntity masterOrder;
    private OrderTableEntity primaryLink;
    private OrderTableEntity memberLink;

    @BeforeEach
    void setUp() {
        memberTableId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        masterTableId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        masterOrderId = UUID.fromString("33333333-3333-3333-3333-333333333333");

        memberTable = TableEntity.builder()
                .id(memberTableId)
                .tableNumber("B01")
                .capacity(4)
                .status("SERVING")
                .qrCodeToken("token-b01")
                .build();

        masterTable = TableEntity.builder()
                .id(masterTableId)
                .tableNumber("B02")
                .capacity(4)
                .status("SERVING")
                .qrCodeToken("token-b02")
                .build();

        masterOrder = OrderEntity.builder()
                .id(masterOrderId)
                .tableId(masterTableId)
                .orderCode("ORD-MASTER-01")
                .status("PLACED")
                .totalAmount(50000L)
                .openedAt(Instant.now())
                .build();

        primaryLink = OrderTableEntity.builder()
                .id(UUID.randomUUID())
                .orderId(masterOrderId)
                .tableId(masterTableId)
                .isPrimary(true)
                .isActive(true)
                .build();

        memberLink = OrderTableEntity.builder()
                .id(UUID.randomUUID())
                .orderId(masterOrderId)
                .tableId(memberTableId)
                .isPrimary(false)
                .isActive(true)
                .build();

        lenient().when(orderTableRepoProvider.getIfAvailable()).thenReturn(orderTableRepository);
        lenient().when(messagingTemplateProvider.getIfAvailable()).thenReturn(messagingTemplate);
        lenient().when(orderTableRepository.findByTableIdAndIsActiveTrue(memberTableId)).thenReturn(Optional.of(memberLink));
        lenient().when(orderTableRepository.findByTableIdAndIsActiveTrue(masterTableId)).thenReturn(Optional.of(primaryLink));
        lenient().when(orderTableRepository.findByOrderIdAndIsActiveTrue(masterOrderId)).thenReturn(List.of(primaryLink, memberLink));
    }

    @Test
    @DisplayName("GET table by ID cho bàn phụ phải trả về currentOrderId của đơn chung & thông tin bàn chính")
    void getTableById_memberTableReturnsMergedOrderAndMasterInfo() {
        TableService tableService = new TableService(
                tableRepository,
                orderRepository,
                orderItemRepository,
                orderTableRepoProvider,
                null,
                null,
                messagingTemplateProvider,
                null,
                null,
                tableCartServiceProvider
        );

        when(tableRepository.findById(memberTableId)).thenReturn(Optional.of(memberTable));
        when(tableRepository.findById(masterTableId)).thenReturn(Optional.of(masterTable));
        when(orderRepository.findByTableIdAndStatusIn(eq(memberTableId), any())).thenReturn(List.of());
        when(orderRepository.findById(masterOrderId)).thenReturn(Optional.of(masterOrder));

        Optional<OrderDtos.TableResponse> result = tableService.getTableById(memberTableId);

        assertTrue(result.isPresent());
        assertEquals(masterOrderId, result.get().currentOrderId());
        assertEquals(masterTableId, result.get().mergedIntoTableId());
        assertEquals("B02", result.get().mergedIntoTableNumber());
    }

    @Test
    @DisplayName("Token QR của bàn phụ được phép xem đơn chung của bàn chính")
    void verifyCanViewOrder_allowsMemberTableTokenForMasterOrder() {
        CustomerTableAuthService authService = new CustomerTableAuthService(tableRepository, orderTableRepoProvider);

        when(tableRepository.findById(masterTableId)).thenReturn(Optional.of(masterTable));
        when(tableRepository.findAllById(List.of(masterTableId, memberTableId)))
                .thenReturn(List.of(masterTable, memberTable));

        assertDoesNotThrow(() -> authService.verifyCanViewOrder(masterTableId, "token-b01", null));
    }

    @Test
    @DisplayName("Đặt thêm món từ bàn phụ phải cộng vào masterOrder và gắn sourceTableId, không tạo đơn mới")
    void createOrder_fromMergedMemberTableAppendsToMasterOrder() {
        UUID dishId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Phở bò")
                .price(65000L)
                .isAvailable(true)
                .build();

        CustomerTableAuthService authService = new CustomerTableAuthService(tableRepository, orderTableRepoProvider);
        OrderService orderService = new OrderService(
                orderRepository,
                orderItemRepository,
                tableRepository,
                dishRepository,
                dishPortionRepository,
                authService,
                messagingTemplateProvider,
                tableCartServiceProvider,
                dishRecipeRepository,
                inventoryItemRepository,
                orderTableRepoProvider
        );

        when(orderRepository.findById(masterOrderId)).thenReturn(Optional.of(masterOrder));
        when(orderRepository.findByIdempotencyKey("idem-member-01")).thenReturn(Optional.empty());
        when(tableRepository.findByIdForUpdate(memberTableId)).thenReturn(Optional.of(memberTable));
        when(tableRepository.findByIdForUpdate(masterTableId)).thenReturn(Optional.of(masterTable));
        when(tableRepository.findById(memberTableId)).thenReturn(Optional.of(memberTable));
        when(tableRepository.findById(masterTableId)).thenReturn(Optional.of(masterTable));
        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        DishPortionEntity defaultPortion = DishPortionEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .portionName("Tô thường")
                .price(65000L)
                .isDefault(true)
                .availablePortions(50)
                .build();
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(defaultPortion));
        when(dishRecipeRepository.findByDishIdIn(any())).thenReturn(List.of());
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.findByOrderId(masterOrderId)).thenReturn(List.of());

        OrderDtos.CreateOrderRequest req = new OrderDtos.CreateOrderRequest(
                memberTableId.toString(),
                List.of(new OrderDtos.OrderItemRequest(dishId.toString(), 2, null, null)),
                null,
                "idem-member-01",
                true
        );

        OrderDtos.OrderResponse res = orderService.createOrder(req);

        assertEquals(masterOrderId, res.id());
        assertEquals(masterTableId, res.tableId());
        assertEquals(50000L + 130000L, masterOrder.getTotalAmount());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OrderItemEntity>> itemsCaptor = ArgumentCaptor.forClass(List.class);
        verify(orderItemRepository).saveAll(itemsCaptor.capture());
        List<OrderItemEntity> savedItems = itemsCaptor.getValue();
        assertEquals(1, savedItems.size());
        assertEquals(masterOrderId, savedItems.get(0).getOrderId());
        assertEquals(memberTableId, savedItems.get(0).getSourceTableId());
    }

    @Test
    @DisplayName("Giỏ hàng nhóm của bàn phụ và bàn chính phải dùng chung 1 giỏ và broadcast tới cả 2 bàn")
    void sharedCart_syncsBetweenMergedMemberAndMasterTable() {
        UUID dishId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Trà đào")
                .price(35000L)
                .isAvailable(true)
                .build();
        DishPortionEntity drinkPortion = DishPortionEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .portionName("Ly tiêu chuẩn")
                .price(35000L)
                .isDefault(true)
                .availablePortions(50)
                .build();
        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(drinkPortion));

        TableCartService cartService = new TableCartService(
                messagingTemplateProvider,
                dishRepository,
                dishPortionRepository,
                orderTableRepoProvider
        );

        CartDtos.CartActionRequest addReq = new CartDtos.CartActionRequest(
                "ADD_ITEM",
                null,
                new CartDtos.CartItemDto(
                        null, dishId, "Trà đào", null, null, 35000L, 1, null, null, "dev-a", "Khách A", null
                ),
                null,
                "dev-a",
                "Khách A",
                "cart-idem-1"
        );

        // Khách ở Bàn phụ (B01) thêm món -> lưu vào giỏ chung của Bàn chính (B02) và giữ đúng addedByTableId = B01
        CartDtos.TableCartDto updated = cartService.applyAction(memberTableId, addReq);
        assertEquals(masterTableId, updated.tableId());
        assertEquals(1, updated.items().size());
        assertEquals(memberTableId, updated.items().get(0).addedByTableId());
        assertEquals(35000L, updated.totalAmount());

        // Khách ở Bàn chính (B02) gọi getCart -> thấy đúng món Bàn phụ vừa thêm
        CartDtos.TableCartDto masterSnapshot = cartService.getCart(masterTableId);
        assertEquals(1, masterSnapshot.items().size());
        assertEquals(35000L, masterSnapshot.totalAmount());

        // Cả 2 kênh STOMP của B02 và B01 đều nhận được bản cập nhật
        verify(messagingTemplate).convertAndSend(eq("/topic/table/" + masterTableId + "/cart"), any(CartDtos.TableCartDto.class));
        verify(messagingTemplate).convertAndSend(eq("/topic/table/" + memberTableId + "/cart"), any(CartDtos.TableCartDto.class));
    }

    @Test
    @DisplayName("Token QR của bàn không thuộc nhóm gộp phải bị chặn 403 FORBIDDEN khi xem đơn chung")
    void verifyCanViewOrder_rejectsForeignTableTokenWith403() {
        CustomerTableAuthService authService = new CustomerTableAuthService(tableRepository, orderTableRepoProvider);

        when(tableRepository.findById(masterTableId)).thenReturn(Optional.of(masterTable));
        when(tableRepository.findAllById(List.of(masterTableId, memberTableId)))
                .thenReturn(List.of(masterTable, memberTable));

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> authService.verifyCanViewOrder(masterTableId, "token-foreign-b99", null)
        );
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    @DisplayName("Race tách bàn trước khi lấy khóa: createOrder phải reset về bàn gốc, không cộng nhầm vào masterOrder cũ")
    void createOrder_resetsToOwnTableIfSplitOccurredBeforeLock() {
        UUID dishId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Bún chả")
                .price(55000L)
                .isAvailable(true)
                .build();
        DishPortionEntity defaultPortion = DishPortionEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .portionName("Suất thường")
                .price(55000L)
                .isDefault(true)
                .availablePortions(20)
                .build();

        CustomerTableAuthService authService = new CustomerTableAuthService(tableRepository, orderTableRepoProvider);
        OrderService orderService = new OrderService(
                orderRepository,
                orderItemRepository,
                tableRepository,
                dishRepository,
                dishPortionRepository,
                authService,
                messagingTemplateProvider,
                tableCartServiceProvider,
                dishRecipeRepository,
                inventoryItemRepository,
                orderTableRepoProvider
        );

        // Lần 1 (trước khóa): bàn phụ còn nằm trong nhóm gộp; Lần 2 (sau khóa): POS vừa tách bàn nên không còn link active
        when(orderTableRepository.findByTableIdAndIsActiveTrue(memberTableId))
                .thenReturn(Optional.of(memberLink))
                .thenReturn(Optional.empty());
        when(orderRepository.findById(masterOrderId)).thenReturn(Optional.of(masterOrder));
        when(orderRepository.findByIdempotencyKey("idem-split-race")).thenReturn(Optional.empty());
        when(tableRepository.findByIdForUpdate(memberTableId)).thenReturn(Optional.of(memberTable));
        when(tableRepository.findByIdForUpdate(masterTableId)).thenReturn(Optional.of(masterTable));
        when(tableRepository.findById(memberTableId)).thenReturn(Optional.of(memberTable));
        when(tableRepository.findById(masterTableId)).thenReturn(Optional.of(masterTable));
        when(orderRepository.findByTableIdAndStatusIn(eq(memberTableId), any())).thenReturn(List.of());
        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(defaultPortion));
        when(dishRecipeRepository.findByDishIdIn(any())).thenReturn(List.of());
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.findByOrderId(any())).thenReturn(List.of());

        OrderDtos.CreateOrderRequest req = new OrderDtos.CreateOrderRequest(
                memberTableId.toString(),
                List.of(new OrderDtos.OrderItemRequest(dishId.toString(), 1, null, null)),
                null,
                "idem-split-race",
                false
        );

        OrderDtos.OrderResponse res = orderService.createOrder(req);

        assertNotEquals(masterOrderId, res.id());
        assertEquals(memberTableId, res.tableId());
        assertEquals(50000L, masterOrder.getTotalAmount());
    }

    @Test
    @DisplayName("mergeCartsOnTableMerge: cộng dồn món trùng key, giữ ghi chú dị ứng, không tụt version và broadcast cả bàn phụ cũ")
    void mergeCartsOnTableMerge_combinesItemsPreservesNotesMonotonicVersionAndBroadcastsChainedMembers() {
        UUID newMemberTableId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        OrderTableEntity newMemberLink = OrderTableEntity.builder()
                .id(UUID.randomUUID())
                .orderId(masterOrderId)
                .tableId(newMemberTableId)
                .isPrimary(false)
                .isActive(true)
                .build();

        UUID dishId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Trà chanh")
                .price(25000L)
                .isAvailable(true)
                .build();
        DishPortionEntity portion = DishPortionEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .portionName("Ly")
                .price(25000L)
                .isDefault(true)
                .availablePortions(50)
                .build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findById(portion.getId())).thenReturn(Optional.of(portion));

        // Trước khi gộp C vào B: C đứng độc lập, chọn 2 ly + ghi chú dị ứng + ghi chú bàn (tạo version cao hơn B)
        when(orderTableRepository.findByTableIdAndIsActiveTrue(newMemberTableId)).thenReturn(Optional.empty());

        TableCartService cartService = new TableCartService(
                messagingTemplateProvider,
                dishRepository,
                dishPortionRepository,
                orderTableRepoProvider
        );

        CartDtos.CartItemDto itemC = new CartDtos.CartItemDto(
                "item-key-1", dishId, "Trà chanh", portion.getId(), "Ly", 25000L, 2, null, null, "dev-c", "Khách C", null
        );
        cartService.applyAction(newMemberTableId, new CartDtos.CartActionRequest("ADD_ITEM", null, itemC, null, "dev-c", "Khách C", "c-1"));
        cartService.applyAction(newMemberTableId, new CartDtos.CartActionRequest("UPDATE_ALLERGY_NOTE", null, null, null, "dev-c", "Khách C", "c-2", null, null, "Dị ứng đậu phộng"));
        cartService.applyAction(newMemberTableId, new CartDtos.CartActionRequest("UPDATE_CUSTOMER_NOTES", null, null, null, "dev-c", "Khách C", "c-3", null, "Ít đá", null));
        long versionBeforeMerge = cartService.getCart(newMemberTableId).version();

        // Bàn chính B đã có sẵn 1 ly cùng item-key-1
        CartDtos.CartItemDto itemB = new CartDtos.CartItemDto(
                "item-key-1", dishId, "Trà chanh", portion.getId(), "Ly", 25000L, 1, null, null, "dev-b", "Khách B", null
        );
        cartService.applyAction(masterTableId, new CartDtos.CartActionRequest("ADD_ITEM", null, itemB, null, "dev-b", "Khách B", "b-1"));

        // Sau khi gộp dây chuyền: nhóm của B gồm B (master), A (cũ), C (mới)
        when(orderTableRepository.findByOrderIdAndIsActiveTrue(masterOrderId))
                .thenReturn(List.of(primaryLink, memberLink, newMemberLink));
        reset(messagingTemplate);

        cartService.mergeCartsOnTableMerge(masterTableId, List.of(newMemberTableId), masterOrderId);

        CartDtos.TableCartDto merged = cartService.getCart(masterTableId);
        assertEquals(1, merged.items().size());
        assertEquals(3, merged.items().get(0).quantity());
        assertEquals(75000L, merged.totalAmount());
        assertEquals("Dị ứng đậu phộng", merged.tableAllergyNote());
        assertEquals("Ít đá", merged.customerNotes());
        assertTrue(merged.version() > versionBeforeMerge);

        // Broadcast đủ tới cả 3 bàn: B (master), A (bàn phụ cũ) và C (bàn phụ mới)
        verify(messagingTemplate).convertAndSend(eq("/topic/table/" + masterTableId + "/cart"), any(CartDtos.TableCartDto.class));
        verify(messagingTemplate).convertAndSend(eq("/topic/table/" + memberTableId + "/cart"), any(CartDtos.TableCartDto.class));
        verify(messagingTemplate).convertAndSend(eq("/topic/table/" + newMemberTableId + "/cart"), any(CartDtos.TableCartDto.class));
    }

    @Test
    @DisplayName("clearCartOnOrderPlaced: broadcast ORDER_SUBMITTED tới cả bàn chính và bàn phụ trong nhóm gộp")
    void clearCartOnOrderPlaced_broadcastsOrderSubmittedToAllMergedTables() {
        TableCartService cartService = new TableCartService(
                messagingTemplateProvider,
                dishRepository,
                dishPortionRepository,
                orderTableRepoProvider
        );

        cartService.clearCartOnOrderPlaced(memberTableId, masterOrderId);

        verify(messagingTemplate).convertAndSend(eq("/topic/table/" + masterTableId + "/cart"), any(Map.class));
        verify(messagingTemplate).convertAndSend(eq("/topic/table/" + memberTableId + "/cart"), any(Map.class));
    }

    @Test
    @DisplayName("Bàn chính bấm Gửi bếp nhưng giỏ có cả món do bàn phụ thêm -> từng món giữ đúng sourceTableId của bàn đã thêm")
    void createOrder_preservesPerItemSourceTableIdRegardlessOfWhoSubmits() {
        UUID dishMemberId = UUID.randomUUID();
        UUID dishMasterId = UUID.randomUUID();
        DishEntity dishMember = DishEntity.builder().id(dishMemberId).name("Phở bò").price(65000L).isAvailable(true).build();
        DishEntity dishMaster = DishEntity.builder().id(dishMasterId).name("Trà đào").price(35000L).isAvailable(true).build();
        DishPortionEntity portionMember = DishPortionEntity.builder()
                .id(UUID.randomUUID()).dishId(dishMemberId).portionName("Tô").price(65000L).isDefault(true).availablePortions(20).build();
        DishPortionEntity portionMaster = DishPortionEntity.builder()
                .id(UUID.randomUUID()).dishId(dishMasterId).portionName("Ly").price(35000L).isDefault(true).availablePortions(20).build();

        CustomerTableAuthService authService = new CustomerTableAuthService(tableRepository, orderTableRepoProvider);
        OrderService orderService = new OrderService(
                orderRepository,
                orderItemRepository,
                tableRepository,
                dishRepository,
                dishPortionRepository,
                authService,
                messagingTemplateProvider,
                tableCartServiceProvider,
                dishRecipeRepository,
                inventoryItemRepository,
                orderTableRepoProvider
        );

        when(orderRepository.findById(masterOrderId)).thenReturn(Optional.of(masterOrder));
        when(orderRepository.findByIdempotencyKey("idem-per-item-src")).thenReturn(Optional.empty());
        when(tableRepository.findByIdForUpdate(masterTableId)).thenReturn(Optional.of(masterTable));
        when(dishRepository.findById(dishMemberId)).thenReturn(Optional.of(dishMember));
        when(dishRepository.findById(dishMasterId)).thenReturn(Optional.of(dishMaster));
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishMemberId)).thenReturn(Optional.of(portionMember));
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishMasterId)).thenReturn(Optional.of(portionMaster));
        when(dishRecipeRepository.findByDishIdIn(any())).thenReturn(List.of());
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.findByOrderId(masterOrderId)).thenReturn(List.of());

        // Bàn chính B02 bấm Gửi bếp, nhưng món 1 do bàn phụ B01 thêm và món 2 do bàn chính B02 thêm
        OrderDtos.CreateOrderRequest req = new OrderDtos.CreateOrderRequest(
                masterTableId.toString(),
                List.of(
                        new OrderDtos.OrderItemRequest(dishMemberId.toString(), 1, null, null, null, null, memberTableId.toString()),
                        new OrderDtos.OrderItemRequest(dishMasterId.toString(), 1, null, null, null, null, masterTableId.toString())
                ),
                null,
                "idem-per-item-src",
                true
        );

        orderService.createOrder(req);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OrderItemEntity>> itemsCaptor = ArgumentCaptor.forClass(List.class);
        verify(orderItemRepository).saveAll(itemsCaptor.capture());
        List<OrderItemEntity> saved = itemsCaptor.getValue();
        assertEquals(2, saved.size());
        assertEquals(memberTableId, saved.get(0).getSourceTableId());
        assertNull(saved.get(1).getSourceTableId());
    }

    @Test
    @DisplayName("Bàn phụ gửi sourceTableId sai UUID hoặc ngoài nhóm gộp -> fallback chính xác về bàn phụ gửi đơn")
    void createOrder_invalidOrForeignSourceTableIdFallsBackToSubmittingMemberTable() {
        UUID dishId = UUID.randomUUID();
        UUID foreignTableId = UUID.fromString("99999999-9999-9999-9999-999999999999");
        DishEntity dish = DishEntity.builder().id(dishId).name("Nem rán").price(45000L).isAvailable(true).build();
        DishPortionEntity portion = DishPortionEntity.builder()
                .id(UUID.randomUUID()).dishId(dishId).portionName("Đĩa").price(45000L).isDefault(true).availablePortions(20).build();

        CustomerTableAuthService authService = new CustomerTableAuthService(tableRepository, orderTableRepoProvider);
        OrderService orderService = new OrderService(
                orderRepository,
                orderItemRepository,
                tableRepository,
                dishRepository,
                dishPortionRepository,
                authService,
                messagingTemplateProvider,
                tableCartServiceProvider,
                dishRecipeRepository,
                inventoryItemRepository,
                orderTableRepoProvider
        );

        when(orderRepository.findById(masterOrderId)).thenReturn(Optional.of(masterOrder));
        when(orderRepository.findByIdempotencyKey("idem-fallback-src")).thenReturn(Optional.empty());
        when(tableRepository.findByIdForUpdate(memberTableId)).thenReturn(Optional.of(memberTable));
        when(tableRepository.findByIdForUpdate(masterTableId)).thenReturn(Optional.of(masterTable));
        when(tableRepository.findById(memberTableId)).thenReturn(Optional.of(memberTable));
        when(tableRepository.findById(masterTableId)).thenReturn(Optional.of(masterTable));
        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(portion));
        when(dishRecipeRepository.findByDishIdIn(any())).thenReturn(List.of());
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.findByOrderId(masterOrderId)).thenReturn(List.of());

        OrderDtos.CreateOrderRequest req = new OrderDtos.CreateOrderRequest(
                memberTableId.toString(),
                List.of(
                        new OrderDtos.OrderItemRequest(dishId.toString(), 1, null, null, null, null, "not-a-valid-uuid"),
                        new OrderDtos.OrderItemRequest(dishId.toString(), 1, null, null, null, null, foreignTableId.toString())
                ),
                null,
                "idem-fallback-src",
                true
        );

        orderService.createOrder(req);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OrderItemEntity>> itemsCaptor = ArgumentCaptor.forClass(List.class);
        verify(orderItemRepository).saveAll(itemsCaptor.capture());
        List<OrderItemEntity> saved = itemsCaptor.getValue();
        assertEquals(2, saved.size());
        assertEquals(memberTableId, saved.get(0).getSourceTableId());
        assertEquals(memberTableId, saved.get(1).getSourceTableId());
    }
}
