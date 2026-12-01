package com.restaurantos.service;

import com.restaurantos.dto.pos.PosSettlementDtos;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.CashShiftEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.OrderTableEntity;
import com.restaurantos.entity.PaymentEntity;
import com.restaurantos.entity.RestaurantTableEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.TableReservationEntity;
import com.restaurantos.enums.ReservationStatus;
import com.restaurantos.repository.BillItemRepository;
import com.restaurantos.repository.BillRepository;
import com.restaurantos.repository.CashShiftRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.OrderTableRepository;
import com.restaurantos.repository.PaymentRepository;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.repository.TableReservationRepository;
import com.restaurantos.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PosSettlementServiceTest {

    @Mock
    private TableRepository tableRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OrderItemRepository orderItemRepository;
    @Mock
    private OrderTableRepository orderTableRepository;
    @Mock
    private BillRepository billRepository;
    @Mock
    private BillItemRepository billItemRepository;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private CashShiftRepository cashShiftRepository;
    @Mock
    private TableReservationRepository tableReservationRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private SimpMessagingTemplate messagingTemplate;
    @Mock
    private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    private PosSettlementService settlementService;

    @BeforeEach
    void setUp() {
        lenient().when(messagingTemplateProvider.getIfAvailable()).thenReturn(messagingTemplate);
        settlementService = new PosSettlementService(
                tableRepository,
                orderRepository,
                orderItemRepository,
                orderTableRepository,
                billRepository,
                billItemRepository,
                paymentRepository,
                cashShiftRepository,
                tableReservationRepository,
                userRepository,
                messagingTemplateProvider
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void settleTable_cashWithDiscountAndDeposit_computesVatAfterDiscountAndUpdatesShiftAndStomp() {
        UUID tableId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID cashierId = UUID.randomUUID();
        UUID shiftId = UUID.randomUUID();
        Instant openedAt = Instant.now().minusSeconds(1800);

        TableEntity table = TableEntity.builder()
                .id(tableId)
                .tableNumber("Bàn 04")
                .capacity(6)
                .status("BILLING")
                .zoneId(UUID.randomUUID())
                .occupiedAt(openedAt)
                .build();

        OrderEntity order = OrderEntity.builder()
                .id(orderId)
                .tableId(tableId)
                .status("SERVED")
                .totalAmount(285000L)
                .openedAt(openedAt)
                .createdAt(openedAt)
                .updatedAt(openedAt)
                .build();

        OrderItemEntity servedItem = OrderItemEntity.builder()
                .id(UUID.randomUUID())
                .orderId(orderId)
                .dishId(UUID.randomUUID())
                .dishNameSnapshot("Phở Bò Đặc Biệt")
                .portionId(UUID.randomUUID())
                .portionNameSnapshot("Tiêu Chuẩn")
                .quantity(2)
                .unitPrice(100000L)
                .status("SERVED")
                .isExpedited(false)
                .createdAt(openedAt)
                .updatedAt(openedAt)
                .build();

        // Món bị hủy phải bị loại khỏi subtotal & bill_items
        OrderItemEntity rejectedItem = OrderItemEntity.builder()
                .id(UUID.randomUUID())
                .orderId(orderId)
                .dishId(UUID.randomUUID())
                .dishNameSnapshot("Nem Rán")
                .portionId(UUID.randomUUID())
                .portionNameSnapshot("Tiêu Chuẩn")
                .quantity(1)
                .unitPrice(85000L)
                .status("REJECTED")
                .isExpedited(false)
                .createdAt(openedAt)
                .updatedAt(openedAt)
                .build();

        RestaurantTableEntity resTable = RestaurantTableEntity.builder().id(tableId).tableNumber("Bàn 04").build();
        TableReservationEntity seatedRes = TableReservationEntity.builder()
                .id(UUID.randomUUID())
                .table(resTable)
                .depositAmount(50000L)
                .status(ReservationStatus.SEATED)
                .checkedInAt(openedAt)
                .build();

        CashShiftEntity openShift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(cashierId)
                .startTime(openedAt)
                .openingCash(5000000L)
                .closingCashSystem(5000000L)
                .totalVietqrSales(0L)
                .totalCardSales(0L)
                .status("OPEN")
                .createdAt(openedAt)
                .updatedAt(openedAt)
                .build();

        when(paymentRepository.findByIdempotencyKey("idem-settle-01")).thenReturn(Optional.empty());
        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
        when(orderTableRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.empty());
        when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdIn(List.of(orderId))).thenReturn(List.of(servedItem, rejectedItem));
        when(tableReservationRepository.findRecentByTableIdsAndStatus(any(), eq(ReservationStatus.SEATED), any()))
                .thenReturn(List.of(seatedRes));
        when(billRepository.save(any(BillEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(paymentRepository.save(any(PaymentEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderTableRepository.findByOrderIdInAndIsActiveTrue(any())).thenReturn(List.of());
        when(cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN")).thenReturn(Optional.of(openShift));

        PosSettlementDtos.SettleTableRequest request = new PosSettlementDtos.SettleTableRequest(
                "CASH",
                200000L,
                20000L,
                "Thẻ thành viên VIP (-10%)",
                null,
                true,
                true,
                "idem-settle-01"
        );

        PosSettlementDtos.SettlementResponse result = settlementService.settleTable(
                tableId, request, "idem-settle-01", cashierId);

        // Kiểm tra công thức V3: subtotal=200k, discount=20k -> taxable=180k -> VAT 8%=14,400 -> final=194,400
        assertThat(result.subtotal()).isEqualTo(200000L);
        assertThat(result.discountAmount()).isEqualTo(20000L);
        assertThat(result.taxAmount()).isEqualTo(14400L);
        assertThat(result.finalAmount()).isEqualTo(194400L);
        assertThat(result.finalAmount()).isEqualTo((result.subtotal() - result.discountAmount()) + result.taxAmount() + result.serviceCharge());
        // Trừ cọc 50k -> cần trả 144,400; khách đưa 200k -> tiền thừa 55,600
        assertThat(result.depositDeducted()).isEqualTo(50000L);
        assertThat(result.amountPaid()).isEqualTo(144400L);
        assertThat(result.tenderedAmount()).isEqualTo(200000L);
        assertThat(result.changeAmount()).isEqualTo(55600L);
        assertThat(result.items()).hasSize(1);

        // Đơn hàng đóng & Bàn chuyển sang CLEANING & Ca thu ngân cộng doanh thu tiền mặt
        assertThat(order.getStatus()).isEqualTo("COMPLETED");
        assertThat(order.getFinalAmount()).isEqualTo(194400L);
        assertThat(table.getStatus()).isEqualTo("CLEANING");
        assertThat(openShift.getClosingCashSystem()).isEqualTo(5144400L);

        ArgumentCaptor<Map<String, Object>> eventCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/pos/tables"), eventCaptor.capture());
        assertThat(eventCaptor.getValue()).containsEntry("type", "TABLE_SETTLED");
        assertThat(eventCaptor.getValue()).containsEntry("tableStatus", "CLEANING");
    }

    @Test
    void settleTable_mergedGroup_closesBothOrdersDeactivatesOrderTablesAndCleansAllTables() {
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID masterOrderId = UUID.randomUUID();
        UUID memberOrderId = UUID.randomUUID();
        UUID cashierId = UUID.randomUUID();
        Instant now = Instant.now();

        TableEntity masterTable = TableEntity.builder().id(masterId).tableNumber("Bàn 04").capacity(6).status("BILLING").zoneId(UUID.randomUUID()).build();
        TableEntity memberTable = TableEntity.builder().id(memberId).tableNumber("Bàn 06").capacity(4).status("SERVING").zoneId(UUID.randomUUID()).build();

        OrderTableEntity primaryLink = OrderTableEntity.builder().id(UUID.randomUUID()).orderId(masterOrderId).tableId(masterId).isPrimary(true).isActive(true).mergedAt(now).build();
        OrderTableEntity memberLink = OrderTableEntity.builder().id(UUID.randomUUID()).orderId(masterOrderId).tableId(memberId).isPrimary(false).isActive(true).mergedAt(now).build();

        OrderEntity masterOrder = OrderEntity.builder().id(masterOrderId).tableId(masterId).status("SERVED").totalAmount(100000L).openedAt(now).createdAt(now).updatedAt(now).build();
        OrderEntity memberOrder = OrderEntity.builder().id(memberOrderId).tableId(memberId).status("SERVED").totalAmount(150000L).openedAt(now).createdAt(now).updatedAt(now).build();

        OrderItemEntity item1 = OrderItemEntity.builder().id(UUID.randomUUID()).orderId(masterOrderId).dishId(UUID.randomUUID()).dishNameSnapshot("Phở").portionId(UUID.randomUUID()).portionNameSnapshot("Tiêu Chuẩn").quantity(1).unitPrice(100000L).status("SERVED").isExpedited(false).createdAt(now).updatedAt(now).build();
        OrderItemEntity item2 = OrderItemEntity.builder().id(UUID.randomUUID()).orderId(memberOrderId).dishId(UUID.randomUUID()).dishNameSnapshot("Bún Chả").portionId(UUID.randomUUID()).portionNameSnapshot("Tiêu Chuẩn").quantity(1).unitPrice(150000L).status("SERVED").isExpedited(false).createdAt(now).updatedAt(now).build();

        when(paymentRepository.findByIdempotencyKey("idem-merge-settle")).thenReturn(Optional.empty());
        when(tableRepository.findById(masterId)).thenReturn(Optional.of(masterTable));
        when(tableRepository.findById(memberId)).thenReturn(Optional.of(memberTable));
        when(orderTableRepository.findByTableIdAndIsActiveTrue(masterId)).thenReturn(Optional.of(primaryLink));
        when(orderTableRepository.findByOrderIdAndIsActiveTrue(masterOrderId)).thenReturn(List.of(primaryLink, memberLink));
        when(orderRepository.findByTableIdAndStatusIn(eq(masterId), any())).thenReturn(List.of(masterOrder));
        when(orderRepository.findByTableIdAndStatusIn(eq(memberId), any())).thenReturn(List.of(memberOrder));
        when(orderItemRepository.findByOrderIdIn(any())).thenReturn(List.of(item1, item2));
        when(tableReservationRepository.findRecentByTableIdsAndStatus(any(), eq(ReservationStatus.SEATED), any())).thenReturn(List.of());
        when(billRepository.save(any(BillEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(paymentRepository.save(any(PaymentEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderTableRepository.findByOrderIdInAndIsActiveTrue(any())).thenReturn(List.of(primaryLink, memberLink));
        when(cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN")).thenReturn(Optional.empty());

        PosSettlementDtos.SettleTableRequest request = new PosSettlementDtos.SettleTableRequest(
                "VIETQR", null, 0L, null, null, true, false, "idem-merge-settle"
        );

        PosSettlementDtos.SettlementResponse result = settlementService.settleTable(
                masterId, request, "idem-merge-settle", cashierId);

        assertThat(result.subtotal()).isEqualTo(250000L);
        assertThat(result.taxAmount()).isEqualTo(20000L);
        assertThat(result.finalAmount()).isEqualTo(270000L);
        assertThat(result.paymentMethod()).isEqualTo("VIETQR");
        assertThat(result.settledTableIds()).containsExactlyInAnyOrder(masterId, memberId);

        assertThat(masterOrder.getStatus()).isEqualTo("COMPLETED");
        assertThat(memberOrder.getStatus()).isEqualTo("COMPLETED");
        assertThat(primaryLink.getIsActive()).isFalse();
        assertThat(memberLink.getIsActive()).isFalse();
        assertThat(masterTable.getStatus()).isEqualTo("CLEANING");
        assertThat(memberTable.getStatus()).isEqualTo("CLEANING");
    }

    @Test
    void settleTable_idempotentReplay_returnsExistingWithoutCreatingDuplicate() {
        UUID tableId = UUID.randomUUID();
        UUID billId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Instant now = Instant.now();

        PaymentEntity existingPayment = PaymentEntity.builder()
                .id(UUID.randomUUID())
                .billId(billId)
                .paymentMethod("VIETQR")
                .amount(108000L)
                .tenderedAmount(108000L)
                .changeAmount(0L)
                .idempotencyKey("idem-dup-01")
                .status("COMPLETED")
                .createdAt(now)
                .build();

        BillEntity existingBill = BillEntity.builder()
                .id(billId)
                .orderId(orderId)
                .billCode("HD-20261201-ABCD")
                .subtotal(100000L)
                .discountAmount(0L)
                .taxAmount(8000L)
                .serviceCharge(0L)
                .finalAmount(108000L)
                .status("PAID")
                .cashierId(UUID.randomUUID())
                .paidAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();

        when(paymentRepository.findByIdempotencyKey("idem-dup-01")).thenReturn(Optional.of(existingPayment));
        when(billRepository.findById(billId)).thenReturn(Optional.of(existingBill));
        when(orderRepository.findById(orderId)).thenReturn(Optional.empty());
        when(tableRepository.findById(tableId)).thenReturn(Optional.empty());
        when(billItemRepository.findByBillId(billId)).thenReturn(List.of());

        PosSettlementDtos.SettleTableRequest req = new PosSettlementDtos.SettleTableRequest(
                "VIETQR", null, 0L, null, null, false, false, "idem-dup-01"
        );

        PosSettlementDtos.SettlementResponse res = settlementService.settleTable(tableId, req, "idem-dup-01", UUID.randomUUID());

        assertThat(res.billCode()).isEqualTo("HD-20261201-ABCD");
        assertThat(res.amountPaid()).isEqualTo(108000L);
        verify(billRepository, never()).save(any());
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void settleTable_insufficientCash_throwsBadRequest() {
        UUID tableId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Instant now = Instant.now();

        TableEntity table = TableEntity.builder().id(tableId).tableNumber("Bàn 02").capacity(4).status("BILLING").zoneId(UUID.randomUUID()).build();
        OrderEntity order = OrderEntity.builder().id(orderId).tableId(tableId).status("SERVED").totalAmount(100000L).openedAt(now).createdAt(now).updatedAt(now).build();
        OrderItemEntity item = OrderItemEntity.builder().id(UUID.randomUUID()).orderId(orderId).dishId(UUID.randomUUID()).dishNameSnapshot("Phở").portionId(UUID.randomUUID()).portionNameSnapshot("Tiêu Chuẩn").quantity(1).unitPrice(100000L).status("SERVED").isExpedited(false).createdAt(now).updatedAt(now).build();

        when(paymentRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
        when(orderTableRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.empty());
        when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdIn(List.of(orderId))).thenReturn(List.of(item));
        when(tableReservationRepository.findRecentByTableIdsAndStatus(any(), eq(ReservationStatus.SEATED), any())).thenReturn(List.of());

        PosSettlementDtos.SettleTableRequest req = new PosSettlementDtos.SettleTableRequest(
                "CASH", 50000L, 0L, null, null, false, false, "idem-low-cash"
        );

        assertThatThrownBy(() -> settlementService.settleTable(tableId, req, "idem-low-cash", UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void settleTable_vacantTable_throwsConflict() {
        UUID tableId = UUID.randomUUID();
        TableEntity vacantTable = TableEntity.builder().id(tableId).tableNumber("Bàn 01").capacity(4).status("VACANT").zoneId(UUID.randomUUID()).build();

        when(tableRepository.findById(tableId)).thenReturn(Optional.of(vacantTable));

        PosSettlementDtos.SettleTableRequest req = new PosSettlementDtos.SettleTableRequest(
                "CASH", 100000L, 0L, null, null, false, false, null
        );

        assertThatThrownBy(() -> settlementService.settleTable(tableId, req, null, UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }
}
