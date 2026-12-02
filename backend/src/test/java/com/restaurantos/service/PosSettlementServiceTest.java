package com.restaurantos.service;

import com.restaurantos.common.enums.Permission;
import com.restaurantos.common.enums.UserRole;
import com.restaurantos.dto.pos.PosSettlementDtos;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.CashShiftEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.OrderTableEntity;
import com.restaurantos.entity.PaymentEntity;
import com.restaurantos.entity.RestaurantTableEntity;
import com.restaurantos.entity.RoleEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.TableReservationEntity;
import com.restaurantos.entity.UserEntity;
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
import com.restaurantos.security.JwtTokenProvider;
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
import static org.mockito.Mockito.times;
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

    private JwtTokenProvider jwtTokenProvider;
    private PosSettlementService settlementService;

    private UUID cashierId;
    private UUID managerId;
    private UUID ownerId;
    private UserEntity cashierUser;
    private UserEntity managerUser;
    private UserEntity ownerUser;

    @BeforeEach
    void setUp() {
        jwtTokenProvider = new JwtTokenProvider(
                "RestaurantOS-Unit-Test-Secret-Key-At-Least-64-Chars-Long-2026-XYZ!",
                28800, 43200, 60
        );
        lenient().when(messagingTemplateProvider.getIfAvailable()).thenReturn(messagingTemplate);
        lenient().when(billRepository.existsByBillCode(any())).thenReturn(false);
        lenient().when(billRepository.save(any(BillEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(paymentRepository.save(any(PaymentEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(orderTableRepository.findByOrderIdInAndIsActiveTrue(any())).thenReturn(List.of());
        lenient().when(cashShiftRepository.findByCashierIdAndStatusOrderByStartTimeDescForUpdate(any(), eq("OPEN"))).thenReturn(List.of());
        lenient().when(cashShiftRepository.findByStatusOrderByStartTimeDescForUpdate(eq("OPEN"))).thenReturn(List.of());

        cashierId = UUID.randomUUID();
        managerId = UUID.randomUUID();
        ownerId = UUID.randomUUID();

        cashierUser = buildUser(cashierId, "CASHIER", "Thu ngân A");
        managerUser = buildUser(managerId, "MANAGER", "Quản lý B");
        ownerUser = buildUser(ownerId, "OWNER", "Chủ quán C");

        lenient().when(userRepository.findById(cashierId)).thenReturn(Optional.of(cashierUser));
        lenient().when(userRepository.findById(managerId)).thenReturn(Optional.of(managerUser));
        lenient().when(userRepository.findById(ownerId)).thenReturn(Optional.of(ownerUser));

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
                jwtTokenProvider,
                messagingTemplateProvider
        );
    }

    private UserEntity buildUser(UUID id, String roleCode, String fullName) {
        RoleEntity role = RoleEntity.builder().id(UUID.randomUUID()).code(roleCode).name(roleCode).build();
        return UserEntity.builder()
                .id(id)
                .username(roleCode.toLowerCase())
                .fullName(fullName)
                .role(role)
                .build();
    }

    @Test
    @SuppressWarnings("unchecked")
    void settleTable_cashWith5PercentCashierDiscountAndDeposit_writesTwoPaymentsMatchingFinalAmountAndMarksReservationApplied() {
        UUID tableId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID shiftId = UUID.randomUUID();
        Instant openedAt = Instant.now().minusSeconds(1800);

        TableEntity table = TableEntity.builder()
                .id(tableId).tableNumber("Bàn 04").capacity(6).status("BILLING").zoneId(UUID.randomUUID()).occupiedAt(openedAt).build();
        OrderEntity order = OrderEntity.builder()
                .id(orderId).tableId(tableId).status("SERVED").totalAmount(285000L).openedAt(openedAt).createdAt(openedAt).updatedAt(openedAt).build();
        OrderItemEntity servedItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(orderId).dishId(UUID.randomUUID()).dishNameSnapshot("Phở Bò Đặc Biệt")
                .portionId(UUID.randomUUID()).portionNameSnapshot("Tiêu Chuẩn").quantity(2).unitPrice(100000L)
                .status("SERVED").isExpedited(false).createdAt(openedAt).updatedAt(openedAt).build();
        OrderItemEntity rejectedItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(orderId).dishId(UUID.randomUUID()).dishNameSnapshot("Nem Rán")
                .portionId(UUID.randomUUID()).portionNameSnapshot("Tiêu Chuẩn").quantity(1).unitPrice(85000L)
                .status("REJECTED").isExpedited(false).createdAt(openedAt).updatedAt(openedAt).build();

        RestaurantTableEntity resTable = RestaurantTableEntity.builder().id(tableId).tableNumber("Bàn 04").build();
        TableReservationEntity seatedRes = TableReservationEntity.builder()
                .id(UUID.randomUUID()).table(resTable).depositAmount(50000L).status(ReservationStatus.SEATED).checkedInAt(openedAt).build();

        CashShiftEntity openShift = CashShiftEntity.builder()
                .id(shiftId).cashierId(cashierId).startTime(openedAt).openingCash(5000000L)
                .closingCashSystem(5000000L).totalVietqrSales(0L).totalCardSales(0L).status("OPEN")
                .createdAt(openedAt).updatedAt(openedAt).build();

        when(paymentRepository.findByIdempotencyKey("idem-settle-01")).thenReturn(Optional.empty());
        when(orderTableRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.empty());
        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(table));
        when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of(order));
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderIdIn(List.of(orderId))).thenReturn(List.of(servedItem, rejectedItem));
        when(tableReservationRepository.findRecentByTableIdsAndStatus(any(), eq(ReservationStatus.SEATED), any()))
                .thenReturn(List.of(seatedRes));
        when(cashShiftRepository.findByCashierIdAndStatusOrderByStartTimeDescForUpdate(cashierId, "OPEN"))
                .thenReturn(List.of(openShift));

        // 5% của 200,000 = 10,000 VND (trong trần 5% của CASHIER -> không cần PIN quản lý)
        PosSettlementDtos.SettleTableRequest request = new PosSettlementDtos.SettleTableRequest(
                "CASH", 200000L, 10000L, "Ưu đãi khách quen (-5%)", null, true, true, "idem-settle-01"
        );

        PosSettlementDtos.SettlementResponse result = settlementService.settleTable(
                tableId, request, "idem-settle-01", cashierId);

        // subtotal=200k, discount=10k -> taxable=190k -> VAT 8%=15,200 -> final=205,200
        // Trừ cọc 50k -> amountPaid=155,200; khách đưa 200k -> tiền thừa 44,800
        assertThat(result.subtotal()).isEqualTo(200000L);
        assertThat(result.discountAmount()).isEqualTo(10000L);
        assertThat(result.taxAmount()).isEqualTo(15200L);
        assertThat(result.finalAmount()).isEqualTo(205200L);
        assertThat(result.depositDeducted()).isEqualTo(50000L);
        assertThat(result.amountPaid()).isEqualTo(155200L);
        assertThat(result.changeAmount()).isEqualTo(44800L);

        // MF-1: Phải ghi 2 dòng payment (CASH 155,200 + DEPOSIT 50,000) có tổng = 205,200 == bills.finalAmount
        ArgumentCaptor<PaymentEntity> paymentCaptor = ArgumentCaptor.forClass(PaymentEntity.class);
        verify(paymentRepository, times(2)).save(paymentCaptor.capture());
        List<PaymentEntity> savedPayments = paymentCaptor.getAllValues();
        long sumPayments = savedPayments.stream().mapToLong(PaymentEntity::getAmount).sum();
        assertThat(sumPayments).isEqualTo(result.finalAmount());
        assertThat(savedPayments).anyMatch(p -> "CASH".equals(p.getPaymentMethod()) && p.getAmount().equals(155200L) && "idem-settle-01".equals(p.getIdempotencyKey()));
        assertThat(savedPayments).anyMatch(p -> "DEPOSIT".equals(p.getPaymentMethod()) && p.getAmount().equals(50000L) && p.getIdempotencyKey() == null);

        // SF-5: Bill persist tường minh depositDeducted & amountPaid
        ArgumentCaptor<BillEntity> billCaptor = ArgumentCaptor.forClass(BillEntity.class);
        verify(billRepository).save(billCaptor.capture());
        assertThat(billCaptor.getValue().getDepositDeducted()).isEqualTo(50000L);
        assertThat(billCaptor.getValue().getAmountPaid()).isEqualTo(155200L);

        // MF-6: Đơn đặt bàn đã được đánh dấu depositAppliedBillId -> không bao giờ trừ cọc 2 lần
        assertThat(seatedRes.getDepositAppliedBillId()).isEqualTo(result.billId());
        assertThat(seatedRes.getDepositAppliedAt()).isNotNull();
        verify(tableReservationRepository).save(seatedRes);

        // SF-1: Ca thu ngân của chính cashierId được khóa và cộng 155,200
        assertThat(openShift.getClosingCashSystem()).isEqualTo(5155200L);
        assertThat(order.getStatus()).isEqualTo("COMPLETED");
        assertThat(table.getStatus()).isEqualTo("CLEANING");

        ArgumentCaptor<Map<String, Object>> eventCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/pos/tables"), eventCaptor.capture());
        assertThat(eventCaptor.getValue()).containsEntry("type", "TABLE_SETTLED");
    }

    @Test
    void settleTable_discountExceedsCashierCeilingWithoutToken_throwsForbidden() {
        UUID tableId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        stubSimpleServedTable(tableId, orderId, 200000L);

        // 10% (20,000 / 200,000) vượt trần 5% của CASHIER, không có managerApprovalToken -> 403
        PosSettlementDtos.SettleTableRequest req = new PosSettlementDtos.SettleTableRequest(
                "CASH", 200000L, 20000L, "VIP 10%", managerId, null, false, false, "idem-no-token"
        );

        assertThatThrownBy(() -> settlementService.settleTable(tableId, req, "idem-no-token", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(billRepository, never()).save(any());
    }

    @Test
    void settleTable_discountExceedsCashierCeilingWithValidManagerAndOwnerToken_enforcesApproverCeiling() {
        UUID tableId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        stubSimpleServedTable(tableId, orderId, 200000L);

        // 1. MANAGER duyệt 15% (<= trần 20% của MANAGER) -> 200 OK và lưu verified approvedDiscountBy
        String managerToken15 = jwtTokenProvider.generateManagerApprovalToken(
                managerUser, UserRole.MANAGER, Permission.POS_DISCOUNT_OVERRIDE_APPROVE, 15);
        PosSettlementDtos.SettleTableRequest req15 = new PosSettlementDtos.SettleTableRequest(
                "VIETQR", null, 30000L, "VIP 15%", managerId, managerToken15, false, false, "idem-mgr-15"
        );
        PosSettlementDtos.SettlementResponse res15 = settlementService.settleTable(tableId, req15, "idem-mgr-15", cashierId);
        assertThat(res15.discountAmount()).isEqualTo(30000L);
        ArgumentCaptor<BillEntity> billCaptor = ArgumentCaptor.forClass(BillEntity.class);
        verify(billRepository).save(billCaptor.capture());
        assertThat(billCaptor.getValue().getApprovedDiscountBy()).isEqualTo(managerId);

        // 2. Dùng token 15% của MANAGER để xin giảm 30% -> 403 FORBIDDEN
        stubSimpleServedTable(tableId, orderId, 200000L);
        PosSettlementDtos.SettleTableRequest req30Bad = new PosSettlementDtos.SettleTableRequest(
                "VIETQR", null, 60000L, "VIP 30%", managerId, managerToken15, false, false, "idem-mgr-30-bad"
        );
        assertThatThrownBy(() -> settlementService.settleTable(tableId, req30Bad, "idem-mgr-30-bad", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        // 3. OWNER duyệt 100% (<= trần 100% của OWNER) -> 200 OK
        String ownerToken100 = jwtTokenProvider.generateManagerApprovalToken(
                ownerUser, UserRole.OWNER, Permission.POS_DISCOUNT_OVERRIDE_APPROVE, 100);
        PosSettlementDtos.SettleTableRequest req100 = new PosSettlementDtos.SettleTableRequest(
                "CASH", 0L, 200000L, "Mời khách đối tác", ownerId, ownerToken100, false, false, "idem-owner-100"
        );
        PosSettlementDtos.SettlementResponse res100 = settlementService.settleTable(tableId, req100, "idem-owner-100", cashierId);
        assertThat(res100.finalAmount()).isEqualTo(0L);
        assertThat(res100.amountPaid()).isEqualTo(0L);
    }

    @Test
    void settleTable_voucherPaymentMethod_throwsBadRequest() {
        PosSettlementDtos.SettleTableRequest req = new PosSettlementDtos.SettleTableRequest(
                "VOUCHER", null, 0L, null, null, false, false, "idem-voucher-400"
        );

        assertThatThrownBy(() -> settlementService.settleTable(UUID.randomUUID(), req, "idem-voucher-400", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void settleTable_orderHasWaitingOrReadyItem_throwsConflict() {
        UUID tableId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Instant now = Instant.now();

        TableEntity table = TableEntity.builder().id(tableId).tableNumber("Bàn 05").status("BILLING").build();
        OrderEntity order = OrderEntity.builder().id(orderId).tableId(tableId).status("PLACED").totalAmount(100000L).openedAt(now).build();
        OrderItemEntity waitingItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(orderId).dishNameSnapshot("Lẩu Riêu Cua").quantity(1).unitPrice(100000L).status("WAITING").build();

        when(paymentRepository.findByIdempotencyKey("idem-waiting")).thenReturn(Optional.empty());
        when(orderTableRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.empty());
        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(table));
        when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of(order));
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderIdIn(List.of(orderId))).thenReturn(List.of(waitingItem));

        PosSettlementDtos.SettleTableRequest req = new PosSettlementDtos.SettleTableRequest(
                "CASH", 150000L, 0L, null, null, false, false, "idem-waiting"
        );

        assertThatThrownBy(() -> settlementService.settleTable(tableId, req, "idem-waiting", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void settleTable_depositCoversFullBill_writesDepositPaymentMatchingFinalAmount() {
        UUID tableId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Instant now = Instant.now();
        stubSimpleServedTable(tableId, orderId, 100000L); // final = 108,000

        RestaurantTableEntity resTable = RestaurantTableEntity.builder().id(tableId).tableNumber("Bàn 04").build();
        TableReservationEntity bigDepositRes = TableReservationEntity.builder()
                .id(UUID.randomUUID()).table(resTable).depositAmount(200000L).status(ReservationStatus.SEATED).checkedInAt(now).build();
        when(tableReservationRepository.findRecentByTableIdsAndStatus(any(), eq(ReservationStatus.SEATED), any()))
                .thenReturn(List.of(bigDepositRes));

        PosSettlementDtos.SettleTableRequest req = new PosSettlementDtos.SettleTableRequest(
                "CASH", 0L, 0L, null, null, false, false, "idem-full-dep"
        );

        PosSettlementDtos.SettlementResponse res = settlementService.settleTable(tableId, req, "idem-full-dep", cashierId);
        assertThat(res.finalAmount()).isEqualTo(108000L);
        assertThat(res.depositDeducted()).isEqualTo(108000L);
        assertThat(res.amountPaid()).isEqualTo(0L);

        ArgumentCaptor<PaymentEntity> paymentCaptor = ArgumentCaptor.forClass(PaymentEntity.class);
        verify(paymentRepository, times(2)).save(paymentCaptor.capture());
        long totalPayments = paymentCaptor.getAllValues().stream().mapToLong(PaymentEntity::getAmount).sum();
        assertThat(totalPayments).isEqualTo(108000L);
    }

    @Test
    void settleTable_mergedGroup_allocatesOrderFinalAmountsAndCleansAllTables() {
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID masterOrderId = UUID.randomUUID();
        UUID memberOrderId = UUID.randomUUID();
        Instant now = Instant.now();

        TableEntity masterTable = TableEntity.builder().id(masterId).tableNumber("Bàn 04").capacity(6).status("BILLING").build();
        TableEntity memberTable = TableEntity.builder().id(memberId).tableNumber("Bàn 06").capacity(4).status("SERVING").build();

        OrderTableEntity primaryLink = OrderTableEntity.builder().id(UUID.randomUUID()).orderId(masterOrderId).tableId(masterId).isPrimary(true).isActive(true).mergedAt(now).build();
        OrderTableEntity memberLink = OrderTableEntity.builder().id(UUID.randomUUID()).orderId(masterOrderId).tableId(memberId).isPrimary(false).isActive(true).mergedAt(now).build();

        OrderEntity masterOrder = OrderEntity.builder().id(masterOrderId).tableId(masterId).status("SERVED").totalAmount(100000L).openedAt(now).build();
        OrderEntity memberOrder = OrderEntity.builder().id(memberOrderId).tableId(memberId).status("SERVED").totalAmount(150000L).openedAt(now).build();

        OrderItemEntity item1 = OrderItemEntity.builder().id(UUID.randomUUID()).orderId(masterOrderId).dishNameSnapshot("Phở").quantity(1).unitPrice(100000L).status("SERVED").build();
        OrderItemEntity item2 = OrderItemEntity.builder().id(UUID.randomUUID()).orderId(memberOrderId).dishNameSnapshot("Bún Chả").quantity(1).unitPrice(150000L).status("SERVED").build();

        when(paymentRepository.findByIdempotencyKey("idem-merge-settle")).thenReturn(Optional.empty());
        when(orderTableRepository.findByTableIdAndIsActiveTrue(masterId)).thenReturn(Optional.of(primaryLink));
        when(orderTableRepository.findByOrderIdAndIsActiveTrue(masterOrderId)).thenReturn(List.of(primaryLink, memberLink));
        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(masterTable, memberTable));
        when(orderRepository.findByTableIdAndStatusIn(eq(masterId), any())).thenReturn(List.of(masterOrder));
        when(orderRepository.findByTableIdAndStatusIn(eq(memberId), any())).thenReturn(List.of(memberOrder));
        when(orderRepository.findByIdForUpdate(masterOrderId)).thenReturn(Optional.of(masterOrder));
        when(orderRepository.findByIdForUpdate(memberOrderId)).thenReturn(Optional.of(memberOrder));
        when(orderItemRepository.findByOrderIdIn(any())).thenReturn(List.of(item1, item2));
        when(tableReservationRepository.findRecentByTableIdsAndStatus(any(), eq(ReservationStatus.SEATED), any())).thenReturn(List.of());
        when(orderTableRepository.findByOrderIdInAndIsActiveTrue(any())).thenReturn(List.of(primaryLink, memberLink));

        PosSettlementDtos.SettleTableRequest request = new PosSettlementDtos.SettleTableRequest(
                "VIETQR", null, 0L, null, null, true, false, "idem-merge-settle"
        );

        PosSettlementDtos.SettlementResponse result = settlementService.settleTable(
                masterId, request, "idem-merge-settle", cashierId);

        assertThat(result.subtotal()).isEqualTo(250000L);
        assertThat(result.taxAmount()).isEqualTo(20000L);
        assertThat(result.finalAmount()).isEqualTo(270000L);
        assertThat(result.settledTableIds()).containsExactlyInAnyOrder(masterId, memberId);

        // SF-8: Tổng finalAmount phân bổ cho 2 đơn = đúng 270,000 VND (memberOrder không bị 0 vô lý)
        assertThat(masterOrder.getFinalAmount()).isEqualTo(108000L);
        assertThat(memberOrder.getFinalAmount()).isEqualTo(162000L);
        assertThat(masterOrder.getFinalAmount() + memberOrder.getFinalAmount()).isEqualTo(270000L);
        assertThat(masterTable.getStatus()).isEqualTo("CLEANING");
        assertThat(memberTable.getStatus()).isEqualTo("CLEANING");
    }

    @Test
    void settleTable_idempotentReplay_validatesTableMatchAndReturnsFullGroupIds() {
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID unrelatedTableId = UUID.randomUUID();
        UUID billId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Instant now = Instant.now();

        PaymentEntity existingPayment = PaymentEntity.builder()
                .id(UUID.randomUUID()).billId(billId).paymentMethod("VIETQR").amount(108000L)
                .tenderedAmount(108000L).changeAmount(0L).idempotencyKey("idem-dup-01").status("COMPLETED").createdAt(now).build();
        BillEntity existingBill = BillEntity.builder()
                .id(billId).orderId(orderId).billCode("HD-20261201-ABCD1234").subtotal(100000L).discountAmount(0L)
                .taxAmount(8000L).serviceCharge(0L).finalAmount(108000L).depositDeducted(0L).amountPaid(108000L)
                .status("PAID").cashierId(cashierId).paidAt(now).createdAt(now).updatedAt(now).build();
        OrderEntity existingOrder = OrderEntity.builder().id(orderId).tableId(masterId).status("COMPLETED").build();

        when(paymentRepository.findByIdempotencyKey("idem-dup-01")).thenReturn(Optional.of(existingPayment));
        when(billRepository.findById(billId)).thenReturn(Optional.of(existingBill));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(existingOrder));
        when(orderTableRepository.findByOrderId(orderId)).thenReturn(List.of(
                OrderTableEntity.builder().orderId(orderId).tableId(masterId).isPrimary(true).isActive(false).build(),
                OrderTableEntity.builder().orderId(orderId).tableId(memberId).isPrimary(false).isActive(false).build()
        ));
        when(tableRepository.findById(masterId)).thenReturn(Optional.of(TableEntity.builder().id(masterId).tableNumber("Bàn 04").build()));
        when(billItemRepository.findByBillId(billId)).thenReturn(List.of());
        when(orderItemRepository.findByOrderId(orderId)).thenReturn(List.of());

        PosSettlementDtos.SettleTableRequest req = new PosSettlementDtos.SettleTableRequest(
                "VIETQR", null, 0L, null, null, false, false, "idem-dup-01"
        );

        // Replay đúng bàn trong nhóm -> 200 OK kèm đủ cả 2 settledTableIds
        PosSettlementDtos.SettlementResponse res = settlementService.settleTable(masterId, req, "idem-dup-01", cashierId);
        assertThat(res.billCode()).isEqualTo("HD-20261201-ABCD1234");
        assertThat(res.settledTableIds()).containsExactlyInAnyOrder(masterId, memberId);
        verify(billRepository, never()).save(any());

        // SF-3: Tái dùng key cho bàn khác không thuộc nhóm -> 409 CONFLICT
        assertThatThrownBy(() -> settlementService.settleTable(unrelatedTableId, req, "idem-dup-01", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void settleTable_unauthenticatedCashier_throwsUnauthorizedFailClosed() {
        PosSettlementDtos.SettleTableRequest req = new PosSettlementDtos.SettleTableRequest(
                "CASH", 100000L, 0L, null, null, false, false, "idem-no-auth"
        );

        assertThatThrownBy(() -> settlementService.settleTable(UUID.randomUUID(), req, "idem-no-auth", null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void settleTable_vatRoundingBoundary_computesExactIntegerVnd() {
        UUID tableId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        // 123,456 VND * 8% = 9876.48 -> Math.round = 9,876; final = 133,332
        stubSimpleServedTable(tableId, orderId, 123456L);

        PosSettlementDtos.SettleTableRequest req = new PosSettlementDtos.SettleTableRequest(
                "CARD", null, 0L, null, null, false, false, "idem-vat-round"
        );
        PosSettlementDtos.SettlementResponse res = settlementService.settleTable(tableId, req, "idem-vat-round", cashierId);
        assertThat(res.taxAmount()).isEqualTo(9876L);
        assertThat(res.finalAmount()).isEqualTo(133332L);
        assertThat(res.paymentMethod()).isEqualTo("POS_CARD");
    }

    @Test
    void settleTable_insufficientCashOrVacantTable_throwsExpectedStatus() {
        UUID tableId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        stubSimpleServedTable(tableId, orderId, 100000L);

        PosSettlementDtos.SettleTableRequest lowCashReq = new PosSettlementDtos.SettleTableRequest(
                "CASH", 50000L, 0L, null, null, false, false, "idem-low-cash"
        );
        assertThatThrownBy(() -> settlementService.settleTable(tableId, lowCashReq, "idem-low-cash", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        UUID vacantId = UUID.randomUUID();
        TableEntity vacantTable = TableEntity.builder().id(vacantId).tableNumber("Bàn 01").status("VACANT").build();
        when(paymentRepository.findByIdempotencyKey("idem-vacant")).thenReturn(Optional.empty());
        when(orderTableRepository.findByTableIdAndIsActiveTrue(vacantId)).thenReturn(Optional.empty());
        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(vacantTable));

        PosSettlementDtos.SettleTableRequest vacantReq = new PosSettlementDtos.SettleTableRequest(
                "CASH", 100000L, 0L, null, null, false, false, "idem-vacant"
        );
        assertThatThrownBy(() -> settlementService.settleTable(vacantId, vacantReq, "idem-vacant", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    private void stubSimpleServedTable(UUID tableId, UUID orderId, long itemPrice) {
        Instant now = Instant.now();
        TableEntity table = TableEntity.builder().id(tableId).tableNumber("Bàn 04").capacity(4).status("BILLING").build();
        OrderEntity order = OrderEntity.builder().id(orderId).tableId(tableId).status("SERVED").totalAmount(itemPrice).openedAt(now).build();
        OrderItemEntity item = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(orderId).dishNameSnapshot("Phở Bò").quantity(1).unitPrice(itemPrice).status("SERVED").build();

        when(paymentRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(orderTableRepository.findByTableIdAndIsActiveTrue(tableId)).thenReturn(Optional.empty());
        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(table));
        when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of(order));
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderIdIn(List.of(orderId))).thenReturn(List.of(item));
        lenient().when(tableReservationRepository.findRecentByTableIdsAndStatus(any(), eq(ReservationStatus.SEATED), any()))
                .thenReturn(List.of());
    }
}
