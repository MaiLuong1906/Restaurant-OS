package com.restaurantos.service;

import com.restaurantos.controller.TableCartStompController;
import com.restaurantos.dto.CartDtos;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.dto.TableSessionDtos;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
    private SimpMessagingTemplate messagingTemplate;
    @Mock
    private ObjectProvider<TableCartService> tableCartServiceProvider;
    @Mock
    private TableSessionRepository tableSessionRepository;

    private OrderService orderService;
    private TableSessionService tableSessionService;
    private TableCartService tableCartService;
    private TableCartStompController tableCartStompController;

    @BeforeEach
    void setUp() {
        tableCartService = new TableCartService(
                messagingTemplateProvider,
                dishRepository,
                dishPortionRepository
        );
        lenient().when(tableCartServiceProvider.getIfAvailable()).thenReturn(tableCartService);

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

        tableSessionService = new TableSessionService(
                tableRepository,
                tableSessionRepository,
                tableCartServiceProvider
        );

        tableCartStompController = new TableCartStompController(
                tableCartService,
                messagingTemplateProvider
        );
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
        @DisplayName("AC-07 & MF-4: Giục bếp thành công với khóa bi quan findByIdForUpdate khi món WAITING >= SLA")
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

            when(orderItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(orderItemRepository.save(any(OrderItemEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            OrderDtos.CustomerNudgeResponse response = orderService.nudgeOrderItem(itemId, tableToken);

            assertThat(response).isNotNull();
            assertThat(response.orderItemId()).isEqualTo(itemId);
            assertThat(response.nudgeCount()).isEqualTo(1);
            assertThat(response.cooldownSecondsLeft()).isEqualTo(300L);
            verify(orderItemRepository).findByIdForUpdate(itemId);
            verify(orderItemRepository).save(item);
            assertThat(item.getNudgeCount()).isEqualTo(1);
            assertThat(item.getLastNudgedAt()).isNotNull();
        }

        @Test
        @DisplayName("AC-07: Từ chối giục bếp khi món chưa vượt SLA (< 15 phút)")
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

            when(orderItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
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

            when(orderItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

            assertThatThrownBy(() -> orderService.nudgeOrderItem(itemId, tableToken))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.TOO_MANY_REQUESTS)
                    .hasMessageContaining("Bạn vừa nhắc bếp cho món này");

            verify(orderItemRepository, never()).save(any());
        }

        @Test
        @DisplayName("SF-6: Món đồ uống (slaDeadline = 5p) được nhắc bếp thành công sau 6 phút")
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

            when(orderItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(drinkItem));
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

            when(orderItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

            assertThatThrownBy(() -> orderService.nudgeOrderItem(itemId, tableToken))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST)
                    .hasMessageContaining("Chỉ có thể nhắc bếp cho món đang ở trạng thái chờ chế biến");
        }

        @Test
        @DisplayName("SF-9(a): Từ chối giục bếp với 403 Forbidden khi X-Table-Token không khớp bàn của đơn")
        void testNudgeRejected_WhenInvalidTableToken_Throws403() {
            Instant created20MinAgo = Instant.now().minus(20, ChronoUnit.MINUTES);
            OrderItemEntity item = OrderItemEntity.builder()
                    .id(itemId)
                    .orderId(orderId)
                    .dishNameSnapshot("Phở Bò")
                    .quantity(1)
                    .status("WAITING")
                    .createdAt(created20MinAgo)
                    .build();

            when(orderItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
            doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Mã QR bàn không khớp"))
                    .when(customerTableAuthService)
                    .verifyCanViewOrder(tableId, "wrong-table-token", null);

            assertThatThrownBy(() -> orderService.nudgeOrderItem(itemId, "wrong-table-token"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.FORBIDDEN);

            verify(orderItemRepository, never()).save(any());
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
        @DisplayName("AC-01: Quét đầu tiên khóa dòng bàn và tạo session mới, là Host kèm PIN 4 số")
        void testGetSessionStatus_FirstScannerIsHost() {
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.empty());
            when(tableSessionRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            TableSessionDtos.TableSessionStatusResponse response =
                    tableSessionService.getSessionStatus(tableId, "device-host-1", "token-qr-table-8");

            assertThat(response.hasActiveSession()).isTrue();
            assertThat(response.isHost()).isTrue();
            assertThat(response.requiresPin()).isFalse();
            assertThat(response.sessionPin()).hasSize(4);
            verify(tableSessionRepository).saveAndFlush(any(TableSessionEntity.class));
        }

        @Test
        @DisplayName("MF-1: Hai máy quét QR đầu tiên cùng lúc đụng uq_table_sessions_one_active tự đọc lại phiên đã tạo thay vì nổ 500")
        void testGetSessionStatus_ConcurrentCreation_RecoversOnUniqueConstraint() {
            TableSessionEntity winnerSession = TableSessionEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(tableId)
                    .sessionPin("4821")
                    .hostDeviceId("device-host-1")
                    .isActive(true)
                    .build();

            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId))
                    .thenReturn(Optional.empty())
                    .thenReturn(Optional.of(winnerSession));
            when(tableSessionRepository.saveAndFlush(any()))
                    .thenThrow(new DataIntegrityViolationException("uq_table_sessions_one_active"));

            TableSessionDtos.TableSessionStatusResponse response =
                    tableSessionService.getSessionStatus(tableId, "device-guest-2", "token-qr-table-8");

            assertThat(response.hasActiveSession()).isTrue();
            assertThat(response.isHost()).isFalse();
            assertThat(response.requiresPin()).isTrue();
            assertThat(response.sessionPin()).isNull();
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

            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.of(activeSession));

            TableSessionDtos.TableSessionStatusResponse response =
                    tableSessionService.getSessionStatus(tableId, "device-member-2", "token-qr-table-8");

            assertThat(response.hasActiveSession()).isTrue();
            assertThat(response.isHost()).isFalse();
            assertThat(response.requiresPin()).isTrue();
            assertThat(response.sessionPin()).isNull();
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
        @DisplayName("AC-02: Nhập sai PIN 3 lần liên tiếp trên cùng thiết bị bị khóa 30 giây")
        void testJoinSession_RateLimitingLockoutAfter3Failures() {
            TableSessionEntity activeSession = TableSessionEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(tableId)
                    .sessionPin("9999")
                    .hostDeviceId("device-host-1")
                    .isActive(true)
                    .build();

            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.of(activeSession));

            TableSessionDtos.JoinTableSessionRequest badRequest =
                    new TableSessionDtos.JoinTableSessionRequest("0000", "device-attacker", null);

            assertThatThrownBy(() -> tableSessionService.joinSession(tableId, badRequest, "token-qr-table-8"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);

            assertThatThrownBy(() -> tableSessionService.joinSession(tableId, badRequest, "token-qr-table-8"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);

            assertThatThrownBy(() -> tableSessionService.joinSession(tableId, badRequest, "token-qr-table-8"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.TOO_MANY_REQUESTS)
                    .hasMessageContaining("30 giây");

            TableSessionDtos.TableSessionStatusResponse statusAfterReload =
                    tableSessionService.getSessionStatus(tableId, "device-attacker", "token-qr-table-8");
            assertThat(statusAfterReload.requiresPin()).isTrue();
            assertThat(statusAfterReload.lockoutSecondsLeft()).isGreaterThan(0L).isLessThanOrEqualTo(30L);
        }

        @Test
        @DisplayName("Chặn 403 khi khách quét QR vào bàn chưa được nhân viên mở (VACANT / CLEANING / RESERVED)")
        void testGetSessionStatus_BlocksWhenTableNotOpen() {
            for (String blockedStatus : List.of("VACANT", "CLEANING", "RESERVED")) {
                TableEntity closedTable = TableEntity.builder()
                        .id(tableId)
                        .tableNumber("Bàn 02")
                        .qrCodeToken("token-qr-table-8")
                        .status(blockedStatus)
                        .build();
                when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(closedTable));

                assertThatThrownBy(() -> tableSessionService.getSessionStatus(tableId, "device-guest", "token-qr-table-8"))
                        .isInstanceOf(ResponseStatusException.class)
                        .hasFieldOrPropertyWithValue("status", HttpStatus.FORBIDDEN);
            }
            verify(tableSessionRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("MF-3: Kẻ tấn công xoay vòng deviceId mỗi lần thử vẫn bị khóa toàn bàn ở lần sai thứ 10")
        void testJoinSession_TableWideRateLimitBlocksRotatingDeviceIds() {
            TableSessionEntity activeSession = TableSessionEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(tableId)
                    .sessionPin("7777")
                    .hostDeviceId("device-host-1")
                    .isActive(true)
                    .build();

            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.of(activeSession));

            // 9 lần đầu với 9 deviceId khác nhau -> 400 BAD_REQUEST
            for (int i = 1; i <= 9; i++) {
                TableSessionDtos.JoinTableSessionRequest req =
                        new TableSessionDtos.JoinTableSessionRequest("0000", "rotating-dev-" + i, null);
                assertThatThrownBy(() -> tableSessionService.joinSession(tableId, req, "token-qr-table-8"))
                        .isInstanceOf(ResponseStatusException.class)
                        .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);
            }

            // Lần thứ 10 với deviceId mới tinh -> Bị bộ đếm tổng cấp bàn chặn 429 TOO_MANY_REQUESTS
            TableSessionDtos.JoinTableSessionRequest tenthReq =
                    new TableSessionDtos.JoinTableSessionRequest("0000", "rotating-dev-10", null);
            assertThatThrownBy(() -> tableSessionService.joinSession(tableId, tenthReq, "token-qr-table-8"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.TOO_MANY_REQUESTS)
                    .hasMessageContaining("30 giây");

            // Lần thứ 11 đổi deviceId khác vẫn tiếp tục bị khóa ở tầng bàn
            TableSessionDtos.JoinTableSessionRequest eleventhReq =
                    new TableSessionDtos.JoinTableSessionRequest("7777", "rotating-dev-11", null);
            assertThatThrownBy(() -> tableSessionService.joinSession(tableId, eleventhReq, "token-qr-table-8"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.TOO_MANY_REQUESTS);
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

        @Test
        @DisplayName("MF-6: Đóng phiên bàn khi về VACANT chỉ vô hiệu hóa session và xóa giỏ, giữ nguyên qr_code_token")
        void testCloseSession_KeepsQrCodeTokenUnchanged() {
            TableSessionEntity activeSession = TableSessionEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(tableId)
                    .sessionPin("1234")
                    .hostDeviceId("device-host-1")
                    .isActive(true)
                    .build();

            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.of(activeSession));

            tableSessionService.closeSession(tableId);

            assertThat(activeSession.getIsActive()).isFalse();
            assertThat(activeSession.getClosedAt()).isNotNull();
            assertThat(table.getQrCodeToken()).isEqualTo("token-qr-table-8");
            verify(tableSessionRepository).save(activeSession);
            verify(tableRepository, never()).save(any());
        }

        @Test
        @DisplayName("Bàn BILLING không có phiên active -> Chặn 403 không cho người lạ mở phiên mới làm Chủ bàn")
        void testGetSessionStatus_BillingWithoutActiveSession_Throws403() {
            table.setStatus("BILLING");
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> tableSessionService.getSessionStatus(tableId, "stranger-device", "token-qr-table-8"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.FORBIDDEN)
                    .hasMessageContaining("thanh toán");

            verify(tableSessionRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Bàn BILLING đang có phiên active -> Chủ bàn vẫn đọc được trạng thái phiên (không bị văng giữa chừng khi thanh toán)")
        void testGetSessionStatus_BillingWithActiveSession_AllowsExistingHost() {
            table.setStatus("BILLING");
            TableSessionEntity activeSession = TableSessionEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(tableId)
                    .sessionPin("9988")
                    .hostDeviceId("device-host-1")
                    .isActive(true)
                    .build();
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.of(activeSession));

            TableSessionDtos.TableSessionStatusResponse res =
                    tableSessionService.getSessionStatus(tableId, "device-host-1", "token-qr-table-8");

            assertThat(res.tableStatus()).isEqualTo("BILLING");
            assertThat(res.hasActiveSession()).isTrue();
            assertThat(res.isHost()).isTrue();
            assertThat(res.sessionPin()).isEqualTo("9988");
        }

        @Test
        @DisplayName("joinSession chặn 403 khi bàn ở trạng thái VACANT, RESERVED hoặc CLEANING")
        void testJoinSession_BlocksWhenTableNotOpen() {
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            TableSessionDtos.JoinTableSessionRequest req =
                    new TableSessionDtos.JoinTableSessionRequest("1234", "dev-guest", "Khách lạ");

            for (String blockedStatus : List.of("VACANT", "RESERVED", "CLEANING")) {
                table.setStatus(blockedStatus);
                assertThatThrownBy(() -> tableSessionService.joinSession(tableId, req, "token-qr-table-8"))
                        .as("joinSession phải chặn 403 khi bàn %s", blockedStatus)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasFieldOrPropertyWithValue("status", HttpStatus.FORBIDDEN);
            }
        }
    }

    @Nested
    @DisplayName("Bài toán 3: Giỏ hàng nhóm Realtime & Idempotency (STOMP Shared Cart)")
    class TableCartTests {

        private UUID tableId;
        private UUID dishId;
        private UUID portionId;

        @BeforeEach
        void initCartData() {
            tableId = UUID.randomUUID();
            dishId = UUID.randomUUID();
            portionId = UUID.randomUUID();

            DishEntity validDish = DishEntity.builder()
                    .id(dishId)
                    .name("Phở Bò Tái")
                    .price(65000L)
                    .category("MAIN")
                    .isAvailable(true)
                    .isCombo(false)
                    .build();
            DishPortionEntity validPortion = DishPortionEntity.builder()
                    .id(portionId)
                    .dishId(dishId)
                    .portionName("Bát Lớn")
                    .price(65000L)
                    .isDefault(true)
                    .build();

            lenient().when(dishRepository.findById(dishId)).thenReturn(Optional.of(validDish));
            lenient().when(dishPortionRepository.findById(portionId)).thenReturn(Optional.of(validPortion));
            lenient().when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(validPortion));
        }

        @Test
        @DisplayName("AC-03, AC-04 & SF-1: Thêm món lấy đúng giá chuẩn từ DB (bỏ qua giá giả mạo 1đ từ client) và cập nhật ghi chú")
        void testCartAddOverridesClientUnitPriceAndUpdatesItem() {
            // Client cố tình gửi unitPrice = 1L nhưng DB có giá 65.000đ
            CartDtos.CartItemDto spoofedClientItem = new CartDtos.CartItemDto(
                    "dish-1-portion-1",
                    dishId,
                    "Tên giả",
                    portionId,
                    "Phần giả",
                    1L,
                    2,
                    "Không hành tây",
                    "[]",
                    "device-1",
                    "Mai Lượng",
                    Instant.now()
            );

            CartDtos.CartActionRequest addReq = new CartDtos.CartActionRequest(
                    "ADD_ITEM", "dish-1-portion-1", spoofedClientItem, 2, "device-1", "Mai Lượng", "idemp-1");

            CartDtos.TableCartDto cart = tableCartService.applyAction(tableId, addReq);

            assertThat(cart.items()).hasSize(1);
            assertThat(cart.items().get(0).dishName()).isEqualTo("Phở Bò Tái");
            assertThat(cart.items().get(0).unitPrice()).isEqualTo(65000L);
            assertThat(cart.totalAmount()).isEqualTo(130000L); // 65.000 * 2 (không phải 2đ!)

            // Tăng số lượng thêm 1
            CartDtos.CartActionRequest updateReq = new CartDtos.CartActionRequest(
                    "UPDATE_QTY", "dish-1-portion-1", null, 1, "device-2", "Khách 2", "idemp-2");

            CartDtos.TableCartDto updatedCart = tableCartService.applyAction(tableId, updateReq);
            assertThat(updatedCart.items().get(0).quantity()).isEqualTo(3);
            assertThat(updatedCart.totalAmount()).isEqualTo(195000L);

            // Cập nhật ghi chú món & ghi chú bàn
            CartDtos.CartActionRequest noteReq = new CartDtos.CartActionRequest(
                    "UPDATE_NOTE", "dish-1-portion-1", null, null, "device-2", "Khách 2", "idemp-note-1", "Thêm nhiều nước béo");
            CartDtos.TableCartDto notedCart = tableCartService.applyAction(tableId, noteReq);
            assertThat(notedCart.items().get(0).notes()).isEqualTo("Thêm nhiều nước béo");

            CartDtos.CartActionRequest customerNoteReq = new CartDtos.CartActionRequest(
                    "UPDATE_CUSTOMER_NOTES", null, null, null, "device-1", "Chủ bàn", "idemp-cn-1", null, "Mang nước lên trước", null);
            CartDtos.TableCartDto withGeneralNote = tableCartService.applyAction(tableId, customerNoteReq);
            assertThat(withGeneralNote.customerNotes()).isEqualTo("Mang nước lên trước");

            CartDtos.CartActionRequest allergyReq = new CartDtos.CartActionRequest(
                    "UPDATE_ALLERGY_NOTE", null, null, null, "device-1", "Chủ bàn", "idemp-an-1", null, null, "Dị ứng lạc");
            CartDtos.TableCartDto withAllergy = tableCartService.applyAction(tableId, allergyReq);
            assertThat(withAllergy.tableAllergyNote()).isEqualTo("Dị ứng lạc");

            UUID orderId = UUID.randomUUID();
            tableCartService.clearCartOnOrderPlaced(tableId, orderId);
            CartDtos.TableCartDto afterSubmit = tableCartService.getCart(tableId);
            assertThat(afterSubmit.items()).isEmpty();
            assertThat(afterSubmit.lastSubmittedOrderId()).isEqualTo(orderId);
        }

        @Test
        @DisplayName("MF-5: Chặn ADD_ITEM với số lượng <= 0 hoặc > 99 (400 Bad Request)")
        void testCartAddItem_RejectsNegativeZeroOrExcessiveQuantity() {
            CartDtos.CartItemDto negativeQtyItem = new CartDtos.CartItemDto(
                    "k1", dishId, "Phở", portionId, "Lớn", 65000L, -5, null, "[]", "dev-1", "Khách", Instant.now());
            CartDtos.CartActionRequest negReq = new CartDtos.CartActionRequest(
                    "ADD_ITEM", "k1", negativeQtyItem, -5, "dev-1", "Khách", "idemp-neg");

            assertThatThrownBy(() -> tableCartService.applyAction(tableId, negReq))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);

            CartDtos.CartItemDto overLimitItem = new CartDtos.CartItemDto(
                    "k1", dishId, "Phở", portionId, "Lớn", 65000L, 100, null, "[]", "dev-1", "Khách", Instant.now());
            CartDtos.CartActionRequest overReq = new CartDtos.CartActionRequest(
                    "ADD_ITEM", "k1", overLimitItem, 100, "dev-1", "Khách", "idemp-over");

            assertThatThrownBy(() -> tableCartService.applyAction(tableId, overReq))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);
        }

        @Test
        @DisplayName("SF-1: Chặn ADD_ITEM khi món tạm hết hàng hoặc portion không thuộc món (400 Bad Request)")
        void testCartAddItem_RejectsSoldOutDishOrMismatchedPortion() {
            UUID soldOutDishId = UUID.randomUUID();
            when(dishRepository.findById(soldOutDishId)).thenReturn(Optional.of(
                    DishEntity.builder().id(soldOutDishId).name("Gỏi Cuốn").isAvailable(false).build()
            ));

            CartDtos.CartItemDto soldOutItem = new CartDtos.CartItemDto(
                    "k-sold", soldOutDishId, "Gỏi Cuốn", null, null, 40000L, 1, null, "[]", "dev-1", "Khách", Instant.now());
            assertThatThrownBy(() -> tableCartService.applyAction(tableId,
                    new CartDtos.CartActionRequest("ADD_ITEM", "k-sold", soldOutItem, 1, "dev-1", "Khách", "idemp-so")))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);

            UUID foreignPortionId = UUID.randomUUID();
            when(dishPortionRepository.findById(foreignPortionId)).thenReturn(Optional.of(
                    DishPortionEntity.builder().id(foreignPortionId).dishId(UUID.randomUUID()).portionName("Nhỏ").price(10000L).build()
            ));
            CartDtos.CartItemDto wrongPortionItem = new CartDtos.CartItemDto(
                    "k-wp", dishId, "Phở", foreignPortionId, "Nhỏ", 10000L, 1, null, "[]", "dev-1", "Khách", Instant.now());
            assertThatThrownBy(() -> tableCartService.applyAction(tableId,
                    new CartDtos.CartActionRequest("ADD_ITEM", "k-wp", wrongPortionItem, 1, "dev-1", "Khách", "idemp-wp")))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);
        }

        @Test
        @DisplayName("AC-05: Khóa gửi đơn LOCK_SUBMIT ngăn ngừa trùng đơn (Race Condition)")
        void testSubmitLockPreventsConcurrentSubmit() {
            CartDtos.CartActionRequest lockReq1 = new CartDtos.CartActionRequest(
                    "LOCK_SUBMIT", null, null, null, "device-1", "Khách 1", "idemp-lock-1");

            CartDtos.TableCartDto lockedCart = tableCartService.applyAction(tableId, lockReq1);
            assertThat(lockedCart.isSubmitLocked()).isTrue();
            assertThat(lockedCart.submitLockedBy()).isEqualTo("Khách 1");

            CartDtos.CartActionRequest lockReq2 = new CartDtos.CartActionRequest(
                    "LOCK_SUBMIT", null, null, null, "device-2", "Khách 2", "idemp-lock-2");

            assertThatThrownBy(() -> tableCartService.applyAction(tableId, lockReq2))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.CONFLICT)
                    .hasMessageContaining("Giỏ hàng đang được gửi bởi Khách 1");
        }

        @Test
        @DisplayName("SF-4: Gửi lại LOCK_SUBMIT với cùng idempotencyKey không làm tăng version hay kéo dài submitLockExpiresAt")
        void testSubmitLockIdempotencyDoesNotExtendExpiry() {
            CartDtos.CartActionRequest lockReq = new CartDtos.CartActionRequest(
                    "LOCK_SUBMIT", null, null, null, "device-1", "Khách 1", "idemp-lock-replay");

            CartDtos.TableCartDto firstLock = tableCartService.applyAction(tableId, lockReq);
            CartDtos.TableCartDto replayedLock = tableCartService.applyAction(tableId, lockReq);

            assertThat(replayedLock.version()).isEqualTo(firstLock.version());
            assertThat(replayedLock.submitLockExpiresAt()).isEqualTo(firstLock.submitLockExpiresAt());

            CartDtos.CartActionRequest unlockReq = new CartDtos.CartActionRequest(
                    "UNLOCK_SUBMIT", null, null, null, "device-1", "Khách 1", "idemp-unlock-replay");
            CartDtos.TableCartDto unlocked = tableCartService.applyAction(tableId, unlockReq);
            CartDtos.TableCartDto replayedUnlock = tableCartService.applyAction(tableId, unlockReq);
            assertThat(replayedUnlock.version()).isEqualTo(unlocked.version());
        }

        @Test
        @DisplayName("Idempotency: Gửi trùng idempotencyKey không cộng dồn món lần 2")
        void testCartIdempotencyPreventsDuplicateAdd() {
            CartDtos.CartItemDto item1 = new CartDtos.CartItemDto(
                    "dish-idemp-1",
                    dishId,
                    "Phở Bò Tái",
                    portionId,
                    "Bát Lớn",
                    65000L,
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
            assertThat(duplicate.totalAmount()).isEqualTo(65000L);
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
        @DisplayName("SF-8: TableCartStompController phát frame báo lỗi tới /topic/table/{id}/cart/errors khi thao tác giỏ bị từ chối")
        @SuppressWarnings("unchecked")
        void testStompController_PublishesErrorFrameOnClientError() {
            when(messagingTemplateProvider.getIfAvailable()).thenReturn(messagingTemplate);

            // Khóa giỏ bởi Khách 1
            tableCartService.applyAction(tableId,
                    new CartDtos.CartActionRequest("LOCK_SUBMIT", null, null, null, "dev-1", "Khách 1", "idemp-l1"));
            reset(messagingTemplate);

            // Khách 2 gửi CLEAR qua STOMP khi giỏ đang bị khóa (423 LOCKED)
            CartDtos.CartActionRequest blockedAction =
                    new CartDtos.CartActionRequest("CLEAR", null, null, null, "dev-2", "Khách 2", "idemp-c2");
            tableCartStompController.handleCartAction(tableId.toString(), blockedAction);

            ArgumentCaptor<Map<String, Object>> errorCaptor = ArgumentCaptor.forClass(Map.class);
            verify(messagingTemplate).convertAndSend(
                    eq("/topic/table/" + tableId + "/cart/errors"),
                    errorCaptor.capture()
            );
            assertThat(errorCaptor.getValue()).containsEntry("action", "CLEAR");
            assertThat(errorCaptor.getValue()).containsEntry("deviceId", "dev-2");
            assertThat(errorCaptor.getValue()).containsEntry("status", 423);
        }

        @Test
        @DisplayName("SF-9(b): Món hết hàng trả đúng details.unavailableItems và tuyệt đối không lưu đơn dở dang")
        @SuppressWarnings("unchecked")
        void testCreateOrder_ReturnsUnavailableDishDetailsAndNeverSavesPartialOrder() {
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

            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(dishRepository.findById(soldOutDishId)).thenReturn(Optional.of(soldOutDish));

            OrderDtos.CreateOrderRequest req = new OrderDtos.CreateOrderRequest(
                    tableId.toString(),
                    List.of(new OrderDtos.OrderItemRequest(soldOutDishId.toString(), 1, null, null, null)),
                    null,
                    "idemp-sold-out-1",
                    true
            );

            assertThatThrownBy(() -> orderService.createOrder(req))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getErrorCode()).isEqualTo("DISH_SOLD_OUT");
                        assertThat(be.getMessage()).contains("Nem Lụi Nướng");
                        assertThat(be.getDetails()).isInstanceOf(Map.class);
                        var details = (Map<String, Object>) be.getDetails();
                        var items = (List<Map<String, String>>) details.get("unavailableItems");
                        assertThat(items).hasSize(1);
                        assertThat(items.get(0).get("dishId")).isEqualTo(soldOutDishId.toString());
                        assertThat(items.get(0).get("dishName")).isEqualTo("Nem Lụi Nướng");
                    });

            verify(orderRepository, never()).save(any());
            verify(orderItemRepository, never()).saveAll(any());
        }

        @Test
        @DisplayName("SF-2 & SF-3: Chặn 409 khi dùng lại idempotencyKey của bàn khác hoặc xung đột UNIQUE đồng thời")
        void testCreateOrder_IdempotencyTableMismatchAndConcurrentDuplicateThrows409() {
            UUID otherTableId = UUID.randomUUID();
            OrderEntity otherTableOrder = OrderEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(otherTableId)
                    .orderCode("ORD-OTHER")
                    .status("PLACED")
                    .totalAmount(65000L)
                    .idempotencyKey("shared-key-1")
                    .build();

            when(orderRepository.findByIdempotencyKey("shared-key-1")).thenReturn(Optional.of(otherTableOrder));

            OrderDtos.CreateOrderRequest mismatchReq = new OrderDtos.CreateOrderRequest(
                    tableId.toString(),
                    List.of(new OrderDtos.OrderItemRequest(dishId.toString(), 1, null, null, portionId.toString())),
                    null,
                    "shared-key-1"
            );

            assertThatThrownBy(() -> orderService.createOrder(mismatchReq))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(be.getErrorCode()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
                    });

            // Xung đột UNIQUE đồng thời khi flush -> Trả 409 thay vì 500
            TableEntity table = TableEntity.builder().id(tableId).tableNumber("Bàn 02").status("SERVING").build();
            when(orderRepository.findByIdempotencyKey("race-key-2")).thenReturn(Optional.empty());
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of());
            when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
            doThrow(new DataIntegrityViolationException("uq_orders_idempotency_key")).when(orderRepository).flush();

            OrderDtos.CreateOrderRequest raceReq = new OrderDtos.CreateOrderRequest(
                    tableId.toString(),
                    List.of(new OrderDtos.OrderItemRequest(dishId.toString(), 1, null, null, portionId.toString())),
                    null,
                    "race-key-2"
            );

            assertThatThrownBy(() -> orderService.createOrder(raceReq))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        }

        @Test
        @DisplayName("SF-5: Đơn do nhân viên tạo (fromSharedCart = null/false) không xóa giỏ nhóm khách đang chọn")
        void testCreateOrder_StaffOrderDoesNotClearSharedCart() {
            // Khách đang có 1 món trong giỏ nhóm
            CartDtos.CartItemDto customerDraftItem = new CartDtos.CartItemDto(
                    "draft-1", dishId, "Phở Bò Tái", portionId, "Bát Lớn", 65000L, 1, null, "[]", "dev-1", "Khách 1", Instant.now());
            tableCartService.applyAction(tableId,
                    new CartDtos.CartActionRequest("ADD_ITEM", "draft-1", customerDraftItem, 1, "dev-1", "Khách 1", "idemp-draft"));
            assertThat(tableCartService.getCart(tableId).items()).hasSize(1);

            TableEntity table = TableEntity.builder().id(tableId).tableNumber("Bàn 03").status("SERVING").build();
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of());
            when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
            when(orderItemRepository.findByOrderId(any())).thenReturn(List.of());

            // Nhân viên tạo đơn qua POS (fromSharedCart = null)
            OrderDtos.CreateOrderRequest staffOrderReq = new OrderDtos.CreateOrderRequest(
                    tableId.toString(),
                    List.of(new OrderDtos.OrderItemRequest(dishId.toString(), 1, null, null, portionId.toString())),
                    "Khách gọi qua phục vụ",
                    "staff-idemp-1"
            );
            orderService.createOrder(staffOrderReq);

            // Giỏ nhóm của khách vẫn còn nguyên 1 món!
            assertThat(tableCartService.getCart(tableId).items()).hasSize(1);

            // Ngược lại, khi khách bấm gửi đơn từ giỏ nhóm (fromSharedCart = true) -> Giỏ được xóa sạch
            OrderDtos.CreateOrderRequest customerOrderReq = new OrderDtos.CreateOrderRequest(
                    tableId.toString(),
                    List.of(new OrderDtos.OrderItemRequest(dishId.toString(), 1, null, null, portionId.toString())),
                    null,
                    "customer-idemp-2",
                    true
            );
            orderService.createOrder(customerOrderReq);
            assertThat(tableCartService.getCart(tableId).items()).isEmpty();
        }

        @Test
        @DisplayName("NEW-MF-1: Chặn khởi tạo phiên bàn khi deviceId null/rỗng và chuẩn hóa trim khi nhận diện Host")
        void testGetSessionStatus_RejectsBlankDeviceIdOnCreateAndTrimsHostId() {
            TableEntity table = TableEntity.builder()
                    .id(tableId)
                    .tableNumber("Bàn 10")
                    .qrCodeToken("token-10")
                    .status("SERVING")
                    .build();

            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.empty());

            // 1. deviceId null hoặc rỗng -> 400 Bad Request, tuyệt đối không lưu phiên mồ côi
            assertThatThrownBy(() -> tableSessionService.getSessionStatus(tableId, null, "token-10"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);

            assertThatThrownBy(() -> tableSessionService.getSessionStatus(tableId, "   ", "token-10"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);

            verify(tableSessionRepository, never()).saveAndFlush(any());

            // 2. Tạo phiên với deviceId có khoảng trắng -> lưu bản đã trim và reload có khoảng trắng vẫn nhận đúng Host
            when(tableSessionRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
            TableSessionDtos.TableSessionStatusResponse created =
                    tableSessionService.getSessionStatus(tableId, "  host-dev-10  ", "token-10");
            assertThat(created.isHost()).isTrue();

            TableSessionEntity savedSession = TableSessionEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(tableId)
                    .sessionPin(created.sessionPin())
                    .hostDeviceId("host-dev-10")
                    .isActive(true)
                    .build();
            when(tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.of(savedSession));

            // Người lạ gửi deviceId="" KHÔNG bao giờ được coi là Host và bị ẩn PIN
            TableSessionDtos.TableSessionStatusResponse emptyCaller =
                    tableSessionService.getSessionStatus(tableId, "", "token-10");
            assertThat(emptyCaller.isHost()).isFalse();
            assertThat(emptyCaller.sessionPin()).isNull();
            assertThat(emptyCaller.requiresPin()).isTrue();
        }

        @Test
        @DisplayName("NEW-MF-2: Món Combo chưa có định lượng (portion) bị từ chối 400 ngay lúc thêm vào giỏ, đồng nhất OrderService")
        void testCartAddItem_RejectsComboWithoutPortion() {
            UUID comboDishId = UUID.randomUUID();
            DishEntity comboWithoutPortion = DishEntity.builder()
                    .id(comboDishId)
                    .name("Combo Gia Đình")
                    .price(299000L)
                    .category("COMBO")
                    .isAvailable(true)
                    .isCombo(true)
                    .build();

            when(dishRepository.findById(comboDishId)).thenReturn(Optional.of(comboWithoutPortion));
            when(dishPortionRepository.findByDishIdAndIsDefaultTrue(comboDishId)).thenReturn(Optional.empty());
            when(dishPortionRepository.findByDishId(comboDishId)).thenReturn(List.of());

            CartDtos.CartItemDto comboItem = new CartDtos.CartItemDto(
                    "combo-key", comboDishId, "Combo Gia Đình", null, null, 299000L, 1, null, "[]", "dev-1", "Chủ bàn", Instant.now());

            assertThatThrownBy(() -> tableCartService.applyAction(tableId,
                    new CartDtos.CartActionRequest("ADD_ITEM", "combo-key", comboItem, 1, "dev-1", "Chủ bàn", "idemp-combo")))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST)
                    .hasMessageContaining("định lượng");
        }

        @Test
        @DisplayName("NEW-MF-3: Chặn ghi đè món khác qua itemKey trùng và chặn người khác mở khóa UNLOCK_SUBMIT")
        void testCartAddItem_RejectsItemKeySpoofingAndForeignUnlock() {
            // 1. Thêm 2 tô Phở vào itemKey "shared-line"
            CartDtos.CartItemDto phoItem = new CartDtos.CartItemDto(
                    "shared-line", dishId, "Phở Bò Tái", portionId, "Bát Lớn", 65000L, 2, null, "[]", "dev-1", "Khách 1", Instant.now());
            tableCartService.applyAction(tableId,
                    new CartDtos.CartActionRequest("ADD_ITEM", "shared-line", phoItem, 2, "dev-1", "Khách 1", "idemp-pho-1"));

            // 2. Client khác gửi trùng itemKey "shared-line" nhưng với dishId Trà Đá (5.000đ) -> 400 Bad Request
            UUID teaDishId = UUID.randomUUID();
            UUID teaPortionId = UUID.randomUUID();
            when(dishRepository.findById(teaDishId)).thenReturn(Optional.of(
                    DishEntity.builder().id(teaDishId).name("Trà Đá").price(5000L).category("DRINK").isAvailable(true).isCombo(false).build()));
            when(dishPortionRepository.findById(teaPortionId)).thenReturn(Optional.of(
                    DishPortionEntity.builder().id(teaPortionId).dishId(teaDishId).portionName("Ly").price(5000L).isDefault(true).build()));

            CartDtos.CartItemDto spoofedTea = new CartDtos.CartItemDto(
                    "shared-line", teaDishId, "Trà Đá", teaPortionId, "Ly", 5000L, 1, null, "[]", "dev-2", "Khách 2", Instant.now());
            assertThatThrownBy(() -> tableCartService.applyAction(tableId,
                    new CartDtos.CartActionRequest("ADD_ITEM", "shared-line", spoofedTea, 1, "dev-2", "Khách 2", "idemp-spoof-tea")))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);

            // Giỏ vẫn giữ nguyên 2 tô Phở (130.000đ)
            assertThat(tableCartService.getCart(tableId).totalAmount()).isEqualTo(130000L);

            // 3. dev-1 khóa LOCK_SUBMIT; dev-2 (kể cả trùng tên "Khách 1") gọi UNLOCK_SUBMIT -> 409 Conflict
            tableCartService.applyAction(tableId,
                    new CartDtos.CartActionRequest("LOCK_SUBMIT", null, null, null, "dev-1", "Khách 1", "idemp-lock-owner"));

            assertThatThrownBy(() -> tableCartService.applyAction(tableId,
                    new CartDtos.CartActionRequest("UNLOCK_SUBMIT", null, null, null, "dev-2", "Khách 1", "idemp-foreign-unlock")))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasFieldOrPropertyWithValue("status", HttpStatus.CONFLICT);
            assertThat(tableCartService.getCart(tableId).isSubmitLocked()).isTrue();

            // 4. Đúng dev-1 gọi UNLOCK_SUBMIT -> Mở khóa thành công
            CartDtos.TableCartDto unlocked = tableCartService.applyAction(tableId,
                    new CartDtos.CartActionRequest("UNLOCK_SUBMIT", null, null, null, "dev-1", "Khách 1", "idemp-owner-unlock"));
            assertThat(unlocked.isSubmitLocked()).isFalse();
        }
    }
}
