package com.restaurantos.service;

import com.restaurantos.dto.CartDtos;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.dto.TableSessionDtos;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.TableSessionEntity;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.repository.*;
import com.restaurantos.security.CustomerTableAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CustomerNudgeAndCollaborativeCartTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OrderItemRepository orderItemRepository;
    @Mock
    private TableRepository tableRepository;
    @Mock
    private DishRepository dishRepository;
    @Mock
    private DishPortionRepository dishPortionRepository;
    @Mock
    private CustomerTableAuthService customerTableAuthService;
    @Mock
    private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    @Mock
    private ObjectProvider<TableCartService> tableCartServiceProvider;
    @Mock
    private TableSessionRepository tableSessionRepository;

    private OrderService orderService;
    private TableSessionService tableSessionService;
    private TableCartService tableCartService;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(
                orderRepository,
                orderItemRepository,
                tableRepository,
                dishRepository,
                dishPortionRepository,
                customerTableAuthService,
                messagingTemplateProvider,
                tableCartServiceProvider
        );

        tableSessionService = new TableSessionService(tableRepository, tableSessionRepository);
        tableCartService = new TableCartService(messagingTemplateProvider);
    }

    @Nested
    @DisplayName("Bài toán 1: Khách giục bếp (Customer Order Item Nudge)")
    class CustomerNudgeTests {

        private UUID tableId;
        private UUID orderId;
        private UUID itemId;
        private String tableToken;
        private OrderEntity order;
        private TableEntity table;

        @BeforeEach
        void initNudgeData() {
            tableId = UUID.randomUUID();
            orderId = UUID.randomUUID();
            itemId = UUID.randomUUID();
            tableToken = "valid-qr-token-123";

            table = TableEntity.builder()
                    .id(tableId)
                    .tableNumber("Bàn 04")
                    .qrCodeToken(tableToken)
                    .status("SERVING")
                    .build();

            order = OrderEntity.builder()
                    .id(orderId)
                    .tableId(tableId)
                    .status("PLACED")
                    .build();
        }

        @Test
        @DisplayName("AC-07: Giục bếp thành công khi món WAITING và đã chờ >= 15 phút")
        void testNudgeSuccess_WhenWaitingMoreThan15Minutes() {
            Instant created16MinAgo = Instant.now().minus(16, ChronoUnit.MINUTES);
            OrderItemEntity item = OrderItemEntity.builder()
                    .id(itemId)
                    .orderId(orderId)
                    .dishNameSnapshot("Phở Bò Tái Lăn")
                    .quantity(2)
                    .status("WAITING")
                    .createdAt(created16MinAgo)
                    .updatedAt(created16MinAgo)
                    .nudgeCount(0)
                    .lastNudgedAt(null)
                    .build();

            when(orderItemRepository.findById(itemId)).thenReturn(Optional.of(item));
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(orderItemRepository.save(any(OrderItemEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            OrderDtos.CustomerNudgeResponse response = orderService.nudgeOrderItem(itemId, tableToken);

            assertThat(response).isNotNull();
            assertThat(response.orderItemId()).isEqualTo(itemId);
            assertThat(response.nudgeCount()).isEqualTo(1);
            assertThat(response.cooldownSecondsLeft()).isEqualTo(300L);
            verify(orderItemRepository).save(item);
            assertThat(item.getNudgeCount()).isEqualTo(1);
            assertThat(item.getLastNudgedAt()).isNotNull();
        }

        @Test
        @DisplayName("AC-07: Từ chối giục bếp khi món chưa đủ 15 phút (< 15 min)")
        void testNudgeRejected_WhenWaitingLessThan15Minutes() {
            Instant created5MinAgo = Instant.now().minus(5, ChronoUnit.MINUTES);
            OrderItemEntity item = OrderItemEntity.builder()
                    .id(itemId)
                    .orderId(orderId)
                    .dishNameSnapshot("Phở Bò Tái Lăn")
                    .quantity(1)
                    .status("WAITING")
                    .createdAt(created5MinAgo)
                    .nudgeCount(0)
                    .build();

            when(orderItemRepository.findById(itemId)).thenReturn(Optional.of(item));
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

            assertThatThrownBy(() -> orderService.nudgeOrderItem(itemId, tableToken))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST)
                    .hasMessageContaining("Bếp đang chế biến đúng giờ");

            verify(orderItemRepository, never()).save(any());
        }

        @Test
        @DisplayName("AC-08: Từ chối giục bếp khi đang trong Cooldown 5 phút (< 300s)")
        void testNudgeRejected_WhenIn5MinuteCooldown() {
            Instant created20MinAgo = Instant.now().minus(20, ChronoUnit.MINUTES);
            Instant nudged2MinAgo = Instant.now().minus(2, ChronoUnit.MINUTES);
            OrderItemEntity item = OrderItemEntity.builder()
                    .id(itemId)
                    .orderId(orderId)
                    .dishNameSnapshot("Cơm Rang Dưa Bò")
                    .quantity(1)
                    .status("WAITING")
                    .createdAt(created20MinAgo)
                    .nudgeCount(1)
                    .lastNudgedAt(nudged2MinAgo)
                    .build();

            when(orderItemRepository.findById(itemId)).thenReturn(Optional.of(item));
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

            assertThatThrownBy(() -> orderService.nudgeOrderItem(itemId, tableToken))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.TOO_MANY_REQUESTS)
                    .hasMessageContaining("Bạn vừa nhắc bếp cho món này");

            verify(orderItemRepository, never()).save(any());
        }

        @Test
        @DisplayName("SLA linh hoạt: Món đồ uống (slaDeadline = 5p) được nhắc bếp thành công sau 6 phút")
        void testNudgeSuccess_FlexibleSlaForDrink() {
            Instant created6MinAgo = Instant.now().minus(6, ChronoUnit.MINUTES);
            Instant sla5Min = created6MinAgo.plus(5, ChronoUnit.MINUTES);
            OrderItemEntity drinkItem = OrderItemEntity.builder()
                    .id(itemId)
                    .orderId(orderId)
                    .dishNameSnapshot("Trà Sen Vàng")
                    .quantity(1)
                    .status("WAITING")
                    .createdAt(created6MinAgo)
                    .slaDeadline(sla5Min)
                    .updatedAt(created6MinAgo)
                    .nudgeCount(0)
                    .build();

            when(orderItemRepository.findById(itemId)).thenReturn(Optional.of(drinkItem));
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(orderItemRepository.save(any(OrderItemEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            OrderDtos.CustomerNudgeResponse response = orderService.nudgeOrderItem(itemId, tableToken);
            assertThat(response.nudgeCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("Từ chối giục bếp khi món không ở trạng thái WAITING (ví dụ: SERVED)")
        void testNudgeRejected_WhenStatusNotWaiting() {
            Instant created20MinAgo = Instant.now().minus(20, ChronoUnit.MINUTES);
            OrderItemEntity item = OrderItemEntity.builder()
                    .id(itemId)
                    .orderId(orderId)
                    .dishNameSnapshot("Bún Bò Huế")
                    .quantity(1)
                    .status("SERVED")
                    .createdAt(created20MinAgo)
                    .build();

            when(orderItemRepository.findById(itemId)).thenReturn(Optional.of(item));
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

            assertThatThrownBy(() -> orderService.nudgeOrderItem(itemId, tableToken))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST)
                    .hasMessageContaining("Chỉ có thể nhắc bếp cho món đang ở trạng thái chờ chế biến");
        }
    }

    @Nested
    @DisplayName("Bài toán 2: Quản lý phiên bàn & Host PIN (Table Session)")
    class TableSessionTests {

        private UUID tableId;
        private TableEntity table;

        @BeforeEach
        void initTableData() {
            tableId = UUID.randomUUID();
            table = TableEntity.builder()
                    .id(tableId)
                    .tableNumber("Bàn 08")
                    .qrCodeToken("token-qr-table-8")
                    .status("SERVING")
                    .build();
        }

        @Test
        @DisplayName("AC-01: Quét đầu tiên tự động tạo session mới, là Host kèm PIN 4 số")
        void testGetSessionStatus_FirstScannerIsHost() {
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.empty());
            when(tableSessionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            TableSessionDtos.TableSessionStatusResponse response =
                    tableSessionService.getSessionStatus(tableId, "device-host-1", "token-qr-table-8");

            assertThat(response.hasActiveSession()).isTrue();
            assertThat(response.isHost()).isTrue();
            assertThat(response.requiresPin()).isFalse();
            assertThat(response.sessionPin()).hasSize(4);
            verify(tableSessionRepository).save(any(TableSessionEntity.class));
        }

        @Test
        @DisplayName("AC-02: Khách thứ 2 quét QR bị yêu cầu nhập PIN và bị ẩn mã PIN")
        void testGetSessionStatus_SecondScannerRequiresPin() {
            TableSessionEntity activeSession = TableSessionEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(tableId)
                    .sessionPin("9283")
                    .hostDeviceId("device-host-1")
                    .isActive(true)
                    .build();

            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.of(activeSession));

            TableSessionDtos.TableSessionStatusResponse response =
                    tableSessionService.getSessionStatus(tableId, "device-member-2", "token-qr-table-8");

            assertThat(response.hasActiveSession()).isTrue();
            assertThat(response.isHost()).isFalse();
            assertThat(response.requiresPin()).isTrue();
            assertThat(response.sessionPin()).isNull(); // Mã PIN bị giấu
        }

        @Test
        @DisplayName("AC-02: Nhập đúng PIN 4 số tham gia thành công, nhận sessionToken")
        void testJoinSession_Success() {
            TableSessionEntity activeSession = TableSessionEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(tableId)
                    .sessionPin("1234")
                    .hostDeviceId("device-host-1")
                    .isActive(true)
                    .build();

            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.of(activeSession));

            TableSessionDtos.JoinTableSessionRequest request =
                    new TableSessionDtos.JoinTableSessionRequest("1234", "device-member-3", "Mai Lượng");

            TableSessionDtos.JoinTableSessionResponse response =
                    tableSessionService.joinSession(tableId, request, "token-qr-table-8");

            assertThat(response.success()).isTrue();
            assertThat(response.tableId()).isEqualTo(tableId);
            assertThat(response.sessionToken()).isEqualTo("token-qr-table-8");
        }

        @Test
        @DisplayName("Bảo mật: Từ chối truy cập phiên bàn khi thiếu X-Table-Token (401)")
        void testGetSessionStatus_UnauthorizedWhenMissingToken() {
            assertThatThrownBy(() -> tableSessionService.getSessionStatus(tableId, "device-1", null))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.UNAUTHORIZED);
        }

        @Test
        @DisplayName("AC-02: Nhập sai PIN 3 lần liên tiếp bị khóa 30 giây (Rate Limiting)")
        void testJoinSession_RateLimitingLockoutAfter3Failures() {
            TableSessionEntity activeSession = TableSessionEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(tableId)
                    .sessionPin("9999")
                    .hostDeviceId("device-host-1")
                    .isActive(true)
                    .build();

            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.of(activeSession));

            TableSessionDtos.JoinTableSessionRequest badRequest =
                    new TableSessionDtos.JoinTableSessionRequest("0000", "device-attacker", null);

            // Lần 1: sai
            assertThatThrownBy(() -> tableSessionService.joinSession(tableId, badRequest, "token-qr-table-8"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);

            // Lần 2: sai
            assertThatThrownBy(() -> tableSessionService.joinSession(tableId, badRequest, "token-qr-table-8"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);

            // Lần 3: sai -> Bị khóa 30s
            assertThatThrownBy(() -> tableSessionService.joinSession(tableId, badRequest, "token-qr-table-8"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.TOO_MANY_REQUESTS)
                    .hasMessageContaining("30 giây");

            // Khi F5 gọi lại session-status -> Trả sẵn lockoutSecondsLeft > 0 để FE khóa ngay lập tức
            TableSessionDtos.TableSessionStatusResponse statusAfterReload =
                    tableSessionService.getSessionStatus(tableId, "device-attacker", "token-qr-table-8");
            assertThat(statusAfterReload.requiresPin()).isTrue();
            assertThat(statusAfterReload.lockoutSecondsLeft()).isGreaterThan(0L).isLessThanOrEqualTo(30L);
        }

        @Test
        @DisplayName("Tự động đặt tên ngắn gọn Khách 2, Khách 3 khi thành viên không nhập tên")
        void testJoinSession_AssignsShortDefaultNameWhenBlank() {
            TableSessionEntity activeSession = TableSessionEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(tableId)
                    .sessionPin("1234")
                    .hostDeviceId("device-host-1")
                    .isActive(true)
                    .build();

            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.of(activeSession));

            TableSessionDtos.JoinTableSessionResponse guest2 = tableSessionService.joinSession(
                    tableId,
                    new TableSessionDtos.JoinTableSessionRequest("1234", "dev-2", "  "),
                    "token-qr-table-8"
            );
            TableSessionDtos.JoinTableSessionResponse guest3 = tableSessionService.joinSession(
                    tableId,
                    new TableSessionDtos.JoinTableSessionRequest("1234", "dev-3", null),
                    "token-qr-table-8"
            );

            assertThat(guest2.assignedName()).isEqualTo("Khách 2");
            assertThat(guest3.assignedName()).isEqualTo("Khách 3");
        }
    }

    @Nested
    @DisplayName("Bài toán 3: Giỏ hàng nhóm Realtime (STOMP Shared Cart)")
    class TableCartTests {

        private UUID tableId;

        @BeforeEach
        void initCartData() {
            tableId = UUID.randomUUID();
        }

        @Test
        @DisplayName("AC-03 & AC-04: Thêm món và cập nhật số lượng, tính đúng tổng tiền số nguyên VND")
        void testCartAddAndUpdateItem() {
            CartDtos.CartItemDto item1 = new CartDtos.CartItemDto(
                    "dish-1-portion-1",
                    UUID.randomUUID(),
                    "Phở Bò Tái",
                    UUID.randomUUID(),
                    "Bát Lớn",
                    65000L,
                    2,
                    "Không hành tây",
                    "[]",
                    "device-1",
                    "Mai Lượng",
                    Instant.now()
            );

            CartDtos.CartActionRequest addReq = new CartDtos.CartActionRequest(
                    "ADD_ITEM", "dish-1-portion-1", item1, 2, "device-1", "Mai Lượng", "idemp-1");

            CartDtos.TableCartDto cart = tableCartService.applyAction(tableId, addReq);

            assertThat(cart.items()).hasSize(1);
            assertThat(cart.totalAmount()).isEqualTo(130000L); // 65.000 * 2

            // Tăng số lượng thêm 1
            CartDtos.CartActionRequest updateReq = new CartDtos.CartActionRequest(
                    "UPDATE_QTY", "dish-1-portion-1", null, 1, "device-2", "Khách 2", "idemp-2");

            CartDtos.TableCartDto updatedCart = tableCartService.applyAction(tableId, updateReq);
            assertThat(updatedCart.items().get(0).quantity()).isEqualTo(3);
            assertThat(updatedCart.totalAmount()).isEqualTo(195000L); // 65.000 * 3

            // Cập nhật ghi chú món -> Lưu bền vững trên server để không mất khi F5
            CartDtos.CartActionRequest noteReq = new CartDtos.CartActionRequest(
                    "UPDATE_NOTE", "dish-1-portion-1", null, null, "device-2", "Khách 2", "idemp-note-1", "Thêm nhiều nước béo");
            CartDtos.TableCartDto notedCart = tableCartService.applyAction(tableId, noteReq);
            assertThat(notedCart.items().get(0).notes()).isEqualTo("Thêm nhiều nước béo");
            assertThat(tableCartService.getCart(tableId).items().get(0).notes()).isEqualTo("Thêm nhiều nước béo");

            // Cập nhật ghi chú chung & dị ứng của cả bàn -> Đồng bộ tới các máy khác
            CartDtos.CartActionRequest customerNoteReq = new CartDtos.CartActionRequest(
                    "UPDATE_CUSTOMER_NOTES", null, null, null, "device-1", "Chủ bàn", "idemp-cn-1", null, "Mang nước lên trước", null);
            CartDtos.TableCartDto withGeneralNote = tableCartService.applyAction(tableId, customerNoteReq);
            assertThat(withGeneralNote.customerNotes()).isEqualTo("Mang nước lên trước");

            CartDtos.CartActionRequest allergyReq = new CartDtos.CartActionRequest(
                    "UPDATE_ALLERGY_NOTE", null, null, null, "device-1", "Chủ bàn", "idemp-an-1", null, null, "Dị ứng lạc");
            CartDtos.TableCartDto withAllergy = tableCartService.applyAction(tableId, allergyReq);
            assertThat(withAllergy.customerNotes()).isEqualTo("Mang nước lên trước");
            assertThat(withAllergy.tableAllergyNote()).isEqualTo("Dị ứng lạc");

            // Khi gửi đơn thành công -> xóa sạch món & ghi chú chung và ghi nhận lastSubmittedOrderId
            UUID orderId = UUID.randomUUID();
            tableCartService.clearCartOnOrderPlaced(tableId, orderId);
            CartDtos.TableCartDto afterSubmit = tableCartService.getCart(tableId);
            assertThat(afterSubmit.items()).isEmpty();
            assertThat(afterSubmit.customerNotes()).isEmpty();
            assertThat(afterSubmit.tableAllergyNote()).isEmpty();
            assertThat(afterSubmit.lastSubmittedOrderId()).isEqualTo(orderId);
        }

        @Test
        @DisplayName("AC-05: Khóa gửi đơn LOCK_SUBMIT ngăn ngừa trùng đơn (Race Condition)")
        void testSubmitLockPreventsConcurrentSubmit() {
            CartDtos.CartActionRequest lockReq1 = new CartDtos.CartActionRequest(
                    "LOCK_SUBMIT", null, null, null, "device-1", "Khách 1", "idemp-lock-1");

            CartDtos.TableCartDto lockedCart = tableCartService.applyAction(tableId, lockReq1);
            assertThat(lockedCart.isSubmitLocked()).isTrue();
            assertThat(lockedCart.submitLockedBy()).isEqualTo("Khách 1");

            // Khách 2 cố gắng gửi hoặc sửa giỏ hàng trong lúc đang khóa submit -> Bị từ chối
            CartDtos.CartActionRequest lockReq2 = new CartDtos.CartActionRequest(
                    "LOCK_SUBMIT", null, null, null, "device-2", "Khách 2", "idemp-lock-2");

            assertThatThrownBy(() -> tableCartService.applyAction(tableId, lockReq2))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.CONFLICT)
                    .hasMessageContaining("Giỏ hàng đang được gửi bởi Khách 1");
        }

        @Test
        @DisplayName("Idempotency: Gửi trùng idempotencyKey không cộng dồn món lần 2")
        void testCartIdempotencyPreventsDuplicateAdd() {
            CartDtos.CartItemDto item1 = new CartDtos.CartItemDto(
                    "dish-idemp-1",
                    UUID.randomUUID(),
                    "Trà Đào Cam Sả",
                    UUID.randomUUID(),
                    "Ly Lớn",
                    45000L,
                    1,
                    null,
                    "[]",
                    "device-1",
                    "Khách 1",
                    Instant.now()
            );

            CartDtos.CartActionRequest req = new CartDtos.CartActionRequest(
                    "ADD_ITEM", "dish-idemp-1", item1, 1, "device-1", "Khách 1", "uuid-idemp-999");

            CartDtos.TableCartDto first = tableCartService.applyAction(tableId, req);
            CartDtos.TableCartDto duplicate = tableCartService.applyAction(tableId, req);

            assertThat(first.items()).hasSize(1);
            assertThat(first.items().get(0).quantity()).isEqualTo(1);
            assertThat(duplicate.items().get(0).quantity()).isEqualTo(1);
            assertThat(duplicate.totalAmount()).isEqualTo(45000L);
        }

        @Test
        @DisplayName("AC-06: Reconnect REST Sync trả về đúng snapshot giỏ hàng")
        void testGetCartSnapshotForReconnectSync() {
            CartDtos.TableCartDto snapshot = tableCartService.getCart(tableId);
            assertThat(snapshot).isNotNull();
            assertThat(snapshot.tableId()).isEqualTo(tableId);
            assertThat(snapshot.items()).isEmpty();
            assertThat(snapshot.totalAmount()).isEqualTo(0L);
        }

        @Test
        @DisplayName("Trả về chính xác danh sách dishId & dishName trong details khi món hết hàng")
        @SuppressWarnings("unchecked")
        void testCreateOrder_ReturnsUnavailableDishDetails() {
            UUID soldOutDishId = UUID.randomUUID();
            TableEntity table = TableEntity.builder()
                    .id(tableId)
                    .tableNumber("Bàn 01")
                    .status("SERVING")
                    .build();
            DishEntity soldOutDish = DishEntity.builder()
                    .id(soldOutDishId)
                    .name("Nem Lụi Nướng")
                    .isAvailable(false)
                    .soldOutReason("Hết nguyên liệu trong ca")
                    .build();

            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(dishRepository.findById(soldOutDishId)).thenReturn(Optional.of(soldOutDish));

            OrderDtos.CreateOrderRequest req = new OrderDtos.CreateOrderRequest(
                    tableId.toString(),
                    List.of(new OrderDtos.OrderItemRequest(soldOutDishId.toString(), 1, null, null, null)),
                    null,
                    "idemp-sold-out-1"
            );

            assertThatThrownBy(() -> orderService.createOrder(req))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getErrorCode()).isEqualTo("DISH_SOLD_OUT");
                        assertThat(be.getMessage()).contains("Nem Lụi Nướng");
                        assertThat(be.getDetails()).isInstanceOf(java.util.Map.class);
                        var details = (java.util.Map<String, Object>) be.getDetails();
                        var items = (List<java.util.Map<String, String>>) details.get("unavailableItems");
                        assertThat(items).hasSize(1);
                        assertThat(items.get(0).get("dishId")).isEqualTo(soldOutDishId.toString());
                        assertThat(items.get(0).get("dishName")).isEqualTo("Nem Lụi Nướng");
                    });
        }
    }
}
