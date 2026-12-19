package com.restaurantos.service;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.CompleteBatchRequest;
import com.restaurantos.dto.CustomerSupportDtos.CallStaffRequest;
import com.restaurantos.dto.CustomerSupportDtos.CallStaffResponse;
import com.restaurantos.dto.TableOrderRealtimeEvent;
import com.restaurantos.dto.UpdateItemStatusRequest;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.exception.GlobalExceptionHandler;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderItemVoidRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.TableRepository;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerRealtimeOrdersAndCallStaffTest {

    /**
     * Đồng hồ giả lập có thể tịnh tiến thời gian tức thì để kiểm thử Cooldown 60s & TTL 5 phút không cần sleep.
     */
    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advanceSeconds(long seconds) {
            this.current = this.current.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OrderItemRepository orderItemRepository;
    @Mock
    private OrderItemVoidRepository orderItemVoidRepository;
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

    private KdsService kdsService;
    private OrderService orderService;
    private CustomerSupportService customerSupportService;
    private MutableClock clock;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-02T07:00:00Z"));
        lenient().when(messagingTemplateProvider.getIfAvailable()).thenReturn(messagingTemplate);

        kdsService = new KdsService(
                orderRepository,
                orderItemRepository,
                orderItemVoidRepository,
                messagingTemplate
        );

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

        customerSupportService = new CustomerSupportService(
                tableRepository,
                customerTableAuthService,
                messagingTemplateProvider,
                clock
        );
    }

    @Nested
    @DisplayName("Slice 1 — STOMP Realtime ORDER_ITEM_STATUS_UPDATED (/topic/table/{tableId}/orders)")
    class Slice1RealtimeOrderStatusTests {

        private UUID tableId;
        private UUID orderId;
        private OrderEntity order;

        @BeforeEach
        void initOrder() {
            tableId = UUID.randomUUID();
            orderId = UUID.randomUUID();
            order = OrderEntity.builder()
                    .id(orderId)
                    .tableId(tableId)
                    .orderCode("ORD-1001")
                    .status("PLACED")
                    .totalAmount(150000L)
                    .createdAt(clock.instant())
                    .updatedAt(clock.instant())
                    .build();
        }

        @Test
        @DisplayName("KDS updateItemStatus (WAITING -> READY & REJECTED) chỉ phát STOMP tới bàn khách sau afterCommit")
        void kdsUpdateItemStatus_publishesToCustomerTableTopicAfterCommit() {
            OrderItemEntity item = OrderItemEntity.builder()
                    .id(UUID.randomUUID())
                    .orderId(orderId)
                    .order(order)
                    .dishId(UUID.randomUUID())
                    .dishNameSnapshot("Phở Bò Tái Lăn")
                    .quantity(1)
                    .unitPrice(75000L)
                    .status("WAITING")
                    .build();

            when(orderItemRepository.findById(item.getId())).thenReturn(Optional.of(item));
            when(orderItemRepository.save(any(OrderItemEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            TransactionSynchronizationManager.initSynchronization();
            try {
                kdsService.updateItemStatus(item.getId(), new UpdateItemStatusRequest("READY", null));

                // Chưa commit -> không được phát STOMP
                verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));

                List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
                assertThat(syncs).hasSize(1);
                syncs.get(0).afterCommit();

                ArgumentCaptor<TableOrderRealtimeEvent> captor = ArgumentCaptor.forClass(TableOrderRealtimeEvent.class);
                verify(messagingTemplate).convertAndSend(
                        eq("/topic/table/" + tableId + "/orders"),
                        captor.capture()
                );

                TableOrderRealtimeEvent event = captor.getValue();
                assertThat(event.type()).isEqualTo("ORDER_ITEM_STATUS_UPDATED");
                assertThat(event.tableId()).isEqualTo(tableId);
                assertThat(event.orderId()).isEqualTo(orderId);
                assertThat(event.orderCode()).isEqualTo("ORD-1001");
                assertThat(event.itemId()).isEqualTo(item.getId());
                assertThat(event.status()).isEqualTo("READY");
                assertThat(event.timestamp()).isNotNull();
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }

            // Chuyển tiếp READY -> REJECTED: phải trừ tiền món bị từ chối khỏi order.totalAmount và gửi finalAmount mới qua STOMP
            OrderItemEntity remainingItem = OrderItemEntity.builder()
                    .id(UUID.randomUUID())
                    .orderId(orderId)
                    .dishNameSnapshot("Trà Sen")
                    .quantity(1)
                    .unitPrice(45000L)
                    .status("WAITING")
                    .build();
            when(orderItemRepository.findByOrderIdOrderByCreatedAtAsc(orderId))
                    .thenReturn(List.of(item, remainingItem));
            when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            kdsService.updateItemStatus(item.getId(), new UpdateItemStatusRequest("REJECTED", "Hết gân bò tươi"));
            assertThat(order.getTotalAmount()).isEqualTo(45000L);
            verify(orderRepository).save(order);

            ArgumentCaptor<TableOrderRealtimeEvent> rejectedCaptor = ArgumentCaptor.forClass(TableOrderRealtimeEvent.class);
            verify(messagingTemplate, times(2)).convertAndSend(
                    eq("/topic/table/" + tableId + "/orders"),
                    rejectedCaptor.capture()
            );
            assertThat(rejectedCaptor.getAllValues().get(1).status()).isEqualTo("REJECTED");
            assertThat(rejectedCaptor.getAllValues().get(1).finalAmount()).isEqualTo(45000L);
        }

        @Test
        @DisplayName("KDS completeTicket & completeBatch phát đầy đủ ORDER_ITEM_STATUS_UPDATED cho từng bàn tương ứng")
        void kdsCompleteTicketAndBatch_publishesForAllTransitionedItems() {
            OrderItemEntity item1 = OrderItemEntity.builder()
                    .id(UUID.randomUUID())
                    .orderId(orderId)
                    .dishNameSnapshot("Bún Chả")
                    .quantity(1)
                    .unitPrice(75000L)
                    .status("WAITING")
                    .build();
            OrderItemEntity item2AlreadyReady = OrderItemEntity.builder()
                    .id(UUID.randomUUID())
                    .orderId(orderId)
                    .dishNameSnapshot("Trà Đá")
                    .quantity(1)
                    .unitPrice(10000L)
                    .status("READY")
                    .build();

            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
            when(orderItemRepository.findByOrderIdOrderByCreatedAtAsc(orderId))
                    .thenReturn(List.of(item1, item2AlreadyReady));

            kdsService.completeTicket(orderId, null);

            ArgumentCaptor<TableOrderRealtimeEvent> ticketCaptor = ArgumentCaptor.forClass(TableOrderRealtimeEvent.class);
            verify(messagingTemplate, times(1)).convertAndSend(
                    eq("/topic/table/" + tableId + "/orders"),
                    ticketCaptor.capture()
            );
            assertThat(ticketCaptor.getValue().itemId()).isEqualTo(item1.getId());
            assertThat(ticketCaptor.getValue().status()).isEqualTo("READY");

            // Kiểm tra completeBatch cho bàn thứ 2
            UUID table2Id = UUID.randomUUID();
            UUID order2Id = UUID.randomUUID();
            OrderEntity order2 = OrderEntity.builder()
                    .id(order2Id)
                    .tableId(table2Id)
                    .orderCode("ORD-1002")
                    .status("PLACED")
                    .build();
            OrderItemEntity batchItem = OrderItemEntity.builder()
                    .id(UUID.randomUUID())
                    .orderId(order2Id)
                    .dishNameSnapshot("Nem Cua Bể")
                    .quantity(2)
                    .unitPrice(65000L)
                    .status("WAITING")
                    .build();

            when(orderItemRepository.findAllById(List.of(batchItem.getId()))).thenReturn(List.of(batchItem));
            when(orderRepository.findAllById(List.of(order2Id))).thenReturn(List.of(order2));
            when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order2Id)))
                    .thenReturn(List.of(batchItem));

            kdsService.completeBatch(new CompleteBatchRequest(List.of(batchItem.getId())));

            ArgumentCaptor<TableOrderRealtimeEvent> batchCaptor = ArgumentCaptor.forClass(TableOrderRealtimeEvent.class);
            verify(messagingTemplate).convertAndSend(
                    eq("/topic/table/" + table2Id + "/orders"),
                    batchCaptor.capture()
            );
            assertThat(batchCaptor.getValue().orderCode()).isEqualTo("ORD-1002");
            assertThat(batchCaptor.getValue().itemId()).isEqualTo(batchItem.getId());
            assertThat(batchCaptor.getValue().status()).isEqualTo("READY");
        }

        @Test
        @DisplayName("Waiter serveOrderItem (READY -> SERVED) phát ORDER_ITEM_STATUS_UPDATED tới bàn khách sau afterCommit")
        void waiterServeOrderItem_publishesServedToCustomerTableTopicAfterCommit() {
            OrderItemEntity readyItem = OrderItemEntity.builder()
                    .id(UUID.randomUUID())
                    .orderId(orderId)
                    .dishId(UUID.randomUUID())
                    .dishNameSnapshot("Phở Gà Ta")
                    .portionNameSnapshot("Tô Lớn")
                    .quantity(1)
                    .unitPrice(75000L)
                    .status("READY")
                    .createdAt(clock.instant())
                    .updatedAt(clock.instant())
                    .build();

            when(orderItemRepository.findById(readyItem.getId())).thenReturn(Optional.of(readyItem));
            when(orderItemRepository.markAsServedIfReady(eq(readyItem.getId()), any(Instant.class))).thenReturn(1);
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
            when(orderItemRepository.findByOrderId(orderId)).thenReturn(List.of(
                    OrderItemEntity.builder().id(readyItem.getId()).orderId(orderId).status("SERVED").build()
            ));

            TransactionSynchronizationManager.initSynchronization();
            try {
                orderService.serveOrderItem(readyItem.getId());

                verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));

                for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
                    sync.afterCommit();
                }

                ArgumentCaptor<TableOrderRealtimeEvent> captor = ArgumentCaptor.forClass(TableOrderRealtimeEvent.class);
                verify(messagingTemplate).convertAndSend(
                        eq("/topic/table/" + tableId + "/orders"),
                        captor.capture()
                );

                TableOrderRealtimeEvent event = captor.getValue();
                assertThat(event.type()).isEqualTo("ORDER_ITEM_STATUS_UPDATED");
                assertThat(event.tableId()).isEqualTo(tableId);
                assertThat(event.orderId()).isEqualTo(orderId);
                assertThat(event.orderCode()).isEqualTo("ORD-1001");
                assertThat(event.itemId()).isEqualTo(readyItem.getId());
                assertThat(event.status()).isEqualTo("SERVED");
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        }
    }

    @Nested
    @DisplayName("Slice 2 — Khách Gọi Nhân Viên Hỗ Trợ Realtime (CallStaffSheet)")
    class Slice2CallStaffTests {

        private UUID tableId;
        private String validToken;
        private TableEntity table;

        @BeforeEach
        void initTable() {
            tableId = UUID.randomUUID();
            validToken = "qr-token-ban-06";
            table = TableEntity.builder()
                    .id(tableId)
                    .tableNumber("Bàn 06")
                    .qrCodeToken(validToken)
                    .status("SERVING")
                    .build();
        }

        @Test
        @DisplayName("AC-2: Gọi nhân viên thành công -> phát CUSTOMER_CALL_STAFF tới /topic/waiter/alerts & lưu cooldown 60s")
        @SuppressWarnings("unchecked")
        void callStaff_success_broadcastsWaiterAlertAndReturns60sCooldown() {
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            String idemKey = UUID.randomUUID().toString();

            CallStaffRequest req = new CallStaffRequest(
                    List.of("Thêm bát đũa, khăn giấy", "Châm thêm trà đá"),
                    "Xin thêm 1 ghế trẻ em",
                    idemKey
            );

            CallStaffResponse res = customerSupportService.callStaff(tableId, validToken, idemKey, req);

            assertThat(res.tableId()).isEqualTo(tableId);
            assertThat(res.tableNumber()).isEqualTo("Bàn 06");
            assertThat(res.cooldownSecondsLeft()).isEqualTo(60L);
            assertThat(res.summary()).contains("Thêm bát đũa, khăn giấy", "Châm thêm trà đá", "Xin thêm 1 ghế trẻ em");

            ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
            verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/waiter/alerts"), payloadCaptor.capture());

            Map<String, Object> payload = payloadCaptor.getValue();
            assertThat(payload.get("action")).isEqualTo("CUSTOMER_CALL_STAFF");
            assertThat(payload.get("tableId")).isEqualTo(tableId.toString());
            assertThat(payload.get("tableNumber")).isEqualTo("Bàn 06");
            assertThat(payload.get("message").toString()).contains("Bàn 06", "Xin thêm 1 ghế trẻ em");
        }

        @Test
        @DisplayName("AC-2 Idempotency Replay: Gửi lại cùng idempotencyKey trong TTL trả 200 OK (không trả 429, không phát trùng STOMP)")
        void callStaff_sameIdempotencyKeyReplay_returns200WithoutDuplicateBroadcast() {
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            String idemKey = UUID.randomUUID().toString();
            CallStaffRequest req = new CallStaffRequest(List.of("Xin khăn ướt"), null, idemKey);

            CallStaffResponse first = customerSupportService.callStaff(tableId, validToken, idemKey, req);
            assertThat(first.cooldownSecondsLeft()).isEqualTo(60L);

            // Tịnh tiến 18 giây (vẫn trong 60s cooldown) nhưng replay cùng idempotencyKey
            clock.advanceSeconds(18);
            CallStaffResponse replayed = customerSupportService.callStaff(tableId, validToken, idemKey, req);

            assertThat(replayed.summary()).isEqualTo(first.summary());
            assertThat(replayed.requestedAt()).isEqualTo(first.requestedAt());
            assertThat(replayed.cooldownSecondsLeft()).isEqualTo(42L);

            // Chỉ phát STOMP đúng 1 lần duy nhất
            verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/waiter/alerts"), any(Object.class));
        }

        @Test
        @DisplayName("AC-2 Cooldown 60s: Gửi key mới khi chưa hết 60s trả 429 kèm Retry-After; sau 60s cho phép gọi lại")
        void callStaff_newKeyWithin60s_throws429WithRetryAfter_andAllowsAfter60s() {
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            String key1 = UUID.randomUUID().toString();
            String key2 = UUID.randomUUID().toString();

            customerSupportService.callStaff(
                    tableId, validToken, key1, new CallStaffRequest(List.of("Thêm ớt tươi"), null, key1));

            clock.advanceSeconds(20); // Còn 40s cooldown

            assertThatThrownBy(() -> customerSupportService.callStaff(
                    tableId, validToken, key2, new CallStaffRequest(List.of("Thêm chanh"), null, key2)))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                        assertThat(be.getErrorCode()).isEqualTo("CALL_STAFF_COOLDOWN");

                        GlobalExceptionHandler advice = new GlobalExceptionHandler();
                        ResponseEntity<ApiResponse<Void>> httpRes = advice.handleBusinessException(be);
                        assertThat(httpRes.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                        assertThat(httpRes.getHeaders().getFirst("Retry-After")).isEqualTo("40");
                    });

            // Không được phát STOMP lần 2 khi bị chặn 429
            verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/waiter/alerts"), any(Object.class));

            // Tịnh tiến thêm 41s (tổng 61s > 60s cooldown) -> gọi key2 thành công
            clock.advanceSeconds(41);
            CallStaffResponse afterCooldown = customerSupportService.callStaff(
                    tableId, validToken, key2, new CallStaffRequest(List.of("Thêm chanh"), null, key2));
            assertThat(afterCooldown.cooldownSecondsLeft()).isEqualTo(60L);
            verify(messagingTemplate, times(2)).convertAndSend(eq("/topic/waiter/alerts"), any(Object.class));
        }

        @Test
        @DisplayName("Bảo mật & Ràng buộc: Chặn sai X-Table-Token (401/403), thiếu key (400) và dùng chéo key sang bàn khác (409)")
        void callStaff_securityAndValidationGuards() {
            // 1. Sai/thiếu X-Table-Token
            doThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Thiếu X-Table-Token"))
                    .when(customerTableAuthService).verifyCanViewOrder(tableId, null, null);

            assertThatThrownBy(() -> customerSupportService.callStaff(
                    tableId, null, UUID.randomUUID().toString(), null))
                    .isInstanceOf(ResponseStatusException.class)
                    .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                            .isEqualTo(HttpStatus.UNAUTHORIZED));

            verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));

            // 2. Thiếu idempotencyKey
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            assertThatThrownBy(() -> customerSupportService.callStaff(
                    tableId, validToken, "   ", new CallStaffRequest(List.of(), null, null)))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getStatus())
                            .isEqualTo(HttpStatus.BAD_REQUEST));

            // 3. Dùng lại idempotencyKey của bàn 06 sang bàn 08 -> 409 CONFLICT
            String sharedKey = UUID.randomUUID().toString();
            customerSupportService.callStaff(tableId, validToken, sharedKey, null);

            UUID otherTableId = UUID.randomUUID();
            TableEntity otherTable = TableEntity.builder()
                    .id(otherTableId).tableNumber("Bàn 08").qrCodeToken("token-08").status("SERVING").build();
            when(tableRepository.findById(otherTableId)).thenReturn(Optional.of(otherTable));

            assertThatThrownBy(() -> customerSupportService.callStaff(otherTableId, "token-08", sharedKey, null))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(be.getErrorCode()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
                    });

            // Sau khi hết hạn TTL 5 phút (301s), key cũ được dọn dẹp sạch
            clock.advanceSeconds(Duration.ofMinutes(5).getSeconds() + 1);
            CallStaffResponse fresh = customerSupportService.callStaff(otherTableId, "token-08", sharedKey, null);
            assertThat(fresh.tableId()).isEqualTo(otherTableId);
        }

        @Test
        @DisplayName("Chặn spam chuông gọi nhân viên (403) khi bàn chưa mở (VACANT/RESERVED/CLEANING)")
        void callStaff_blockedWhenTableNotOpenForAssistance() {
            TableEntity vacantTable = TableEntity.builder()
                    .id(tableId)
                    .tableNumber("Bàn 06")
                    .qrCodeToken(validToken)
                    .status("VACANT")
                    .build();
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(vacantTable));
            doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Bàn chưa được mở"))
                    .when(customerTableAuthService).verifyTableOpenForAssistance(vacantTable);

            assertThatThrownBy(() -> customerSupportService.callStaff(
                    tableId, validToken, UUID.randomUUID().toString(), null))
                    .isInstanceOf(ResponseStatusException.class)
                    .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                            .isEqualTo(HttpStatus.FORBIDDEN));

            verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
        }
    }
}
