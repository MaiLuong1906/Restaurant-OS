package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.common.dto.auth.VerifyManagerPinResponse;
import com.restaurantos.common.enums.Permission;
import com.restaurantos.controller.AdminDashboardController;
import com.restaurantos.dto.admin.AdminBillDtos;
import com.restaurantos.dto.admin.AdminDashboardDtos;
import com.restaurantos.dto.pos.PosShiftDtos;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.CashShiftEntity;
import com.restaurantos.entity.CashShiftPayoutEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.PaymentEntity;
import com.restaurantos.entity.RoleEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.BillRepository;
import com.restaurantos.repository.CashDrawerEventRepository;
import com.restaurantos.repository.CashShiftPayoutRepository;
import com.restaurantos.security.JwtTokenProvider;
import com.restaurantos.repository.CashShiftRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.KitchenWastageRepository;
import com.restaurantos.repository.LeaveRequestRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderItemVoidRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.PaymentRepository;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminPhase1ServiceTest {

    @Mock private CashShiftRepository cashShiftRepository;
    @Mock private CashShiftPayoutRepository payoutRepository;
    @Mock private UserRepository userRepository;
    @Mock private AdminAuditLogRepository auditLogRepository;
    @Mock private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    @Mock private SimpMessagingTemplate messagingTemplate;

    @Mock private BillRepository billRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private OrderItemVoidRepository orderItemVoidRepository;
    @Mock private KitchenWastageRepository kitchenWastageRepository;
    @Mock private TableRepository tableRepository;
    @Mock private LeaveRequestRepository leaveRequestRepository;
    @Mock private InventoryItemRepository inventoryItemRepository;
    @Mock private AuthService authService;
    @Mock private CashDrawerEventRepository drawerEventRepository;
    @Mock private JwtTokenProvider jwtTokenProvider;

    private UserEntity mockUser(UUID id, String roleCode, String name) {
        RoleEntity role = RoleEntity.builder().id(UUID.randomUUID()).code(roleCode).name(roleCode).build();
        return UserEntity.builder()
                .id(id)
                .fullName(name)
                .username(roleCode.toLowerCase() + "1")
                .role(role)
                .isActive(true)
                .build();
    }

    private PosShiftService newPosShiftService() {
        return new PosShiftService(
                cashShiftRepository, payoutRepository, drawerEventRepository, billRepository, paymentRepository,
                tableRepository, userRepository, auditLogRepository, jwtTokenProvider,
                new ObjectMapper(), messagingTemplateProvider);
    }

    private AdminBillService newAdminBillService() {
        return new AdminBillService(
                billRepository, paymentRepository, orderRepository, orderItemRepository,
                orderItemVoidRepository, kitchenWastageRepository, tableRepository,
                userRepository, auditLogRepository, authService, new ObjectMapper(), messagingTemplateProvider);
    }

    private AdminDashboardService newAdminDashboardService() {
        return new AdminDashboardService(
                billRepository, paymentRepository, orderRepository, orderItemRepository,
                tableRepository, cashShiftRepository, leaveRequestRepository,
                inventoryItemRepository, messagingTemplateProvider);
    }

    @Test
    void reconcilePayout_refundsSurplusCashBackToDrawer() {
        UUID managerId = UUID.randomUUID();
        UUID shiftId = UUID.randomUUID();
        UUID payoutId = UUID.randomUUID();
        UserEntity manager = mockUser(managerId, "MANAGER", "Nguyễn Quản Lý");

        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(managerId)
                .startTime(Instant.now().minus(1, ChronoUnit.HOURS))
                .openingCash(2_000_000L)
                .closingCashSystem(1_500_000L)
                .totalPayouts(500_000L)
                .status("OPEN")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        CashShiftPayoutEntity payout = CashShiftPayoutEntity.builder()
                .id(payoutId)
                .shiftId(shiftId)
                .amount(500_000L)
                .note("Mua đá bi khẩn cấp")
                .createdBy(managerId)
                .receiptStatus("PENDING_RECEIPT")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(userRepository.findById(managerId)).thenReturn(Optional.of(manager));
        when(payoutRepository.findById(payoutId)).thenReturn(Optional.of(payout));
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(shift));
        when(paymentRepository.findByCreatedAtBetween(any(), any())).thenReturn(List.of());
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());
        when(payoutRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(cashShiftRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of(payout));
        when(userRepository.findAllById(any())).thenReturn(List.of(manager));

        PosShiftDtos.CashShiftResponse result = newPosShiftService().reconcilePayout(
                payoutId,
                new PosShiftDtos.ReconcilePayoutRequest(350_000L, "https://example.com/receipt.jpg", "RECONCILED"),
                managerId
        );

        assertThat(result.expectedCashInDrawer()).isEqualTo(1_650_000L);
        assertThat(result.cashRefundsOrPayouts()).isEqualTo(350_000L);
    }

    @Test
    void currentShiftAndSettleShift_computesLiveCashAndVietQrFromPayments() {
        UUID cashierId = UUID.randomUUID();
        UUID shiftId = UUID.randomUUID();
        UUID billId = UUID.randomUUID();
        UserEntity cashier = mockUser(cashierId, "CASHIER", "Trần Thu Ngân");
        Instant start = Instant.now().minus(2, ChronoUnit.HOURS);

        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(cashierId)
                .startTime(start)
                .openingCash(2_000_000L)
                .closingCashSystem(2_000_000L)
                .totalPayouts(0L)
                .status("OPEN")
                .createdAt(start)
                .updatedAt(start)
                .build();

        PaymentEntity cashPmt = PaymentEntity.builder()
                .id(UUID.randomUUID())
                .billId(billId)
                .paymentMethod("CASH")
                .amount(450_000L)
                .status("COMPLETED")
                .createdAt(start.plus(30, ChronoUnit.MINUTES))
                .build();
        PaymentEntity qrPmt = PaymentEntity.builder()
                .id(UUID.randomUUID())
                .billId(UUID.randomUUID())
                .paymentMethod("VIETQR")
                .amount(600_000L)
                .status("COMPLETED")
                .createdAt(start.plus(45, ChronoUnit.MINUTES))
                .build();

        when(cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN")).thenReturn(Optional.of(shift));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(cashier));
        when(paymentRepository.findByCreatedAtBetween(any(), any())).thenReturn(List.of(cashPmt, qrPmt));
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());

        PosShiftService service = newPosShiftService();
        PosShiftDtos.CashShiftResponse current = service.getCurrentShift();

        assertThat(current.cashSales()).isEqualTo(450_000L);
        assertThat(current.bankTransferSales()).isEqualTo(600_000L);
        assertThat(current.expectedCashInDrawer()).isEqualTo(2_450_000L);
        assertThat(current.totalOrdersSettled()).isEqualTo(2);

        // Chốt ca với đúng 2,450,000 VND -> discrepancy = 0, CLOSED
        when(userRepository.findById(cashierId)).thenReturn(Optional.of(cashier));
        when(cashShiftRepository.findBySettleIdempotencyKey("settle-exact")).thenReturn(Optional.empty());
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(shift));
        when(cashShiftRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PosShiftDtos.CashShiftResponse settled = service.settleShift(
                new PosShiftDtos.SettleShiftRequest(shiftId, 2_450_000L, null, "settle-exact"),
                "settle-exact",
                cashierId
        );

        assertThat(settled.status()).isEqualTo("CLOSED");
        assertThat(settled.discrepancy()).isZero();
        assertThat(settled.expectedCashInDrawer()).isEqualTo(2_450_000L);
    }

    @Test
    void settleShiftWithDiscrepancy_forcesPendingApprovalEvenForManagerAndBlocksSelfApproval() {
        UUID managerId = UUID.randomUUID();
        UUID shiftId = UUID.randomUUID();
        UserEntity manager = mockUser(managerId, "MANAGER", "Nguyễn Quản Lý");
        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(managerId)
                .startTime(Instant.now().minus(1, ChronoUnit.HOURS))
                .openingCash(1_000_000L)
                .closingCashSystem(1_000_000L)
                .totalPayouts(0L)
                .status("OPEN")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(userRepository.findById(managerId)).thenReturn(Optional.of(manager));
        when(cashShiftRepository.findBySettleIdempotencyKey("settle-diff")).thenReturn(Optional.empty());
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(shift));
        when(paymentRepository.findByCreatedAtBetween(any(), any())).thenReturn(List.of());
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());
        when(cashShiftRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(manager));

        PosShiftService service = newPosShiftService();
        PosShiftDtos.CashShiftResponse settled = service.settleShift(
                new PosShiftDtos.SettleShiftRequest(shiftId, 950_000L, "Thối nhầm 50k", "settle-diff"),
                "settle-diff",
                managerId
        );

        assertThat(settled.status()).isEqualTo("PENDING_APPROVAL");
        assertThat(settled.discrepancy()).isEqualTo(-50_000L);

        // Chặn tự ký duyệt ca của chính mình (403 Forbidden)
        assertThatThrownBy(() -> service.approveShift(shiftId, "Tự duyệt", managerId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void voidOrRefundBill_paidInsertsReversalPaymentAndUnpaidCancelsOrder() {
        UUID billId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID managerId = UUID.randomUUID();

        BillEntity paidBill = BillEntity.builder()
                .id(billId)
                .orderId(orderId)
                .billCode("BILL-001")
                .subtotal(500_000L)
                .finalAmount(500_000L)
                .status("PAID")
                .cashierId(managerId)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        PaymentEntity origPayment = PaymentEntity.builder()
                .id(UUID.randomUUID())
                .billId(billId)
                .paymentMethod("CASH")
                .amount(500_000L)
                .status("COMPLETED")
                .createdAt(Instant.now())
                .build();

        when(billRepository.findByVoidIdempotencyKey("key-1")).thenReturn(Optional.empty());
        when(authService.verifyManagerPin(any(), any())).thenReturn(new VerifyManagerPinResponse(
                true, managerId, "MGR01", "Nguyễn Quản Lý", "MANAGER", 20, "tok", 300));
        when(billRepository.findByIdForUpdate(billId)).thenReturn(Optional.of(paidBill));
        when(billRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(paymentRepository.findByBillId(billId)).thenReturn(List.of(origPayment));
        when(orderRepository.findAllById(any())).thenReturn(List.of());
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(any())).thenReturn(List.of());
        when(paymentRepository.findByBillIdIn(any())).thenReturn(List.of(origPayment));
        when(userRepository.findAllById(any())).thenReturn(List.of(mockUser(managerId, "MANAGER", "Nguyễn Quản Lý")));

        AdminBillService service = newAdminBillService();
        AdminBillDtos.AdminBillResponse res = service.voidOrRefundBill(
                billId,
                new AdminBillDtos.VoidOrRefundBillRequest("Khách phản hồi món nguội", "1234", 500_000L, true, "key-1"),
                "key-1",
                managerId
        );

        assertThat(res.status()).isEqualTo("REFUNDED");
        assertThat(res.refundAmount()).isEqualTo(500_000L);
        ArgumentCaptor<PaymentEntity> paymentCaptor = ArgumentCaptor.forClass(PaymentEntity.class);
        verify(paymentRepository).save(paymentCaptor.capture());
        assertThat(paymentCaptor.getValue().getAmount()).isEqualTo(-500_000L);
        assertThat(paymentCaptor.getValue().getStatus()).isEqualTo("REFUNDED");

        // Test UNPAID bill -> CANCELLED đồng thời đóng Order sang CANCELLED
        UUID unpaidBillId = UUID.randomUUID();
        UUID unpaidOrderId = UUID.randomUUID();
        BillEntity unpaidBill = BillEntity.builder()
                .id(unpaidBillId)
                .orderId(unpaidOrderId)
                .billCode("BILL-002")
                .subtotal(200_000L)
                .finalAmount(200_000L)
                .status("UNPAID")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        OrderEntity openOrder = OrderEntity.builder()
                .id(unpaidOrderId)
                .tableId(UUID.randomUUID())
                .status("SERVED")
                .totalAmount(200_000L)
                .openedAt(Instant.now())
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(billRepository.findByVoidIdempotencyKey("key-2")).thenReturn(Optional.empty());
        when(billRepository.findByIdForUpdate(unpaidBillId)).thenReturn(Optional.of(unpaidBill));
        when(orderRepository.findById(unpaidOrderId)).thenReturn(Optional.of(openOrder));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        AdminBillDtos.AdminBillResponse cancelledRes = service.voidOrRefundBill(
                unpaidBillId,
                new AdminBillDtos.VoidOrRefundBillRequest("Khách đổi bàn", "1234", 0L, false, "key-2"),
                "key-2",
                managerId
        );

        assertThat(cancelledRes.status()).isEqualTo("CANCELLED");
        assertThat(openOrder.getStatus()).isEqualTo("CANCELLED");
        assertThat(openOrder.getClosedAt()).isNotNull();
    }

    @Test
    void approveItemVoid_blocksServedItemAndPaidBillAndExcessQuantity() {
        UUID managerId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();

        when(orderItemVoidRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(authService.verifyManagerPin(any(), any())).thenReturn(new VerifyManagerPinResponse(
                true, managerId, "MGR01", "Nguyễn Quản Lý", "MANAGER", 20, "tok", 300));

        // 1) SERVED item -> 409 Conflict
        OrderItemEntity servedItem = OrderItemEntity.builder()
                .id(itemId).orderId(orderId).status("SERVED").quantity(2).unitPrice(100_000L).build();
        when(orderItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(servedItem));

        AdminBillService service = newAdminBillService();
        assertThatThrownBy(() -> service.approveItemVoid(
                itemId,
                new AdminBillDtos.ApproveItemVoidRequest(1, "Lý do", "1234", true, "v-1"),
                "v-1", managerId
        )).isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        // 2) WAITING item nhưng order đã có bill PAID -> 409 Conflict
        OrderItemEntity waitingItem = OrderItemEntity.builder()
                .id(itemId).orderId(orderId).status("WAITING").quantity(2).unitPrice(100_000L).build();
        when(orderItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(waitingItem));
        when(billRepository.findByOrderId(orderId)).thenReturn(List.of(
                BillEntity.builder().id(UUID.randomUUID()).orderId(orderId).status("PAID").build()));

        assertThatThrownBy(() -> service.approveItemVoid(
                itemId,
                new AdminBillDtos.ApproveItemVoidRequest(1, "Lý do", "1234", false, "v-2"),
                "v-2", managerId
        )).isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        // 3) Số lượng hủy > còn lại -> 400 Bad Request
        when(billRepository.findByOrderId(orderId)).thenReturn(List.of());
        when(orderItemVoidRepository.findByOrderItemId(itemId)).thenReturn(List.of());
        assertThatThrownBy(() -> service.approveItemVoid(
                itemId,
                new AdminBillDtos.ApproveItemVoidRequest(5, "Lý do", "1234", false, "v-3"),
                "v-3", managerId
        )).isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void kdsSlaMonitor_excludesReadyItemsFromRedAndPrioritizePublishesToKdsOrdersTopic() {
        UUID orderId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();
        Instant now = Instant.now();

        OrderEntity order = OrderEntity.builder()
                .id(orderId).tableId(tableId).orderCode("ORD-100").status("CONFIRMED")
                .totalAmount(300_000L).openedAt(now.minus(25, ChronoUnit.MINUTES))
                .createdAt(now.minus(25, ChronoUnit.MINUTES)).updatedAt(now).build();
        TableEntity table = TableEntity.builder().id(tableId).tableNumber("VIP-01").status("SERVING").build();

        OrderItemEntity redWaitingItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(orderId).dishId(UUID.randomUUID()).portionId(UUID.randomUUID())
                .dishNameSnapshot("Bò Wagyu").portionNameSnapshot("Tiêu chuẩn").quantity(1).unitPrice(300_000L)
                .status("WAITING").isExpedited(false).createdAt(now.minus(18, ChronoUnit.MINUTES)).updatedAt(now).build();

        OrderItemEntity oldReadyItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(orderId).dishId(UUID.randomUUID()).portionId(UUID.randomUUID())
                .dishNameSnapshot("Trà đào").portionNameSnapshot("Ly").quantity(2).unitPrice(50_000L)
                .status("READY").isExpedited(false)
                .createdAt(now.minus(22, ChronoUnit.MINUTES))
                .updatedAt(now.minus(18, ChronoUnit.MINUTES))
                .build();

        when(orderItemRepository.findActiveItems()).thenReturn(List.of(redWaitingItem, oldReadyItem));
        when(orderRepository.findAllById(any())).thenReturn(List.of(order));
        when(tableRepository.findAllById(any())).thenReturn(List.of(table));

        AdminDashboardService service = newAdminDashboardService();
        AdminDashboardDtos.KdsSlaMonitorResponse sla = service.getKdsSlaMonitor();
        assertThat(sla.totalActiveItems()).isEqualTo(2);
        assertThat(sla.redCount()).isEqualTo(1);
        assertThat(sla.items()).anyMatch(r -> r.orderItemId().equals(oldReadyItem.getId()) && "READY".equals(r.slaLevel()));

        // Verify prioritizeKdsItem publishes ITEM_NUDGED to /topic/kds/orders
        when(orderItemRepository.findByIdForUpdate(redWaitingItem.getId())).thenReturn(Optional.of(redWaitingItem));
        when(orderItemRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messagingTemplateProvider.getIfAvailable()).thenReturn(messagingTemplate);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));

        service.prioritizeKdsItem(redWaitingItem.getId());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/kds/orders"), payloadCaptor.capture());
        assertThat(payloadCaptor.getValue().get("action")).isEqualTo("ITEM_NUDGED");
        assertThat(payloadCaptor.getValue().get("isExpedited")).isEqualTo(true);
    }

    @Test
    void dashboardSummary_returnsZeroRevenueWhenNoPaidBillsExist() {
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());
        when(tableRepository.findAll()).thenReturn(List.of());
        when(cashShiftRepository.findByStatusOrderByStartTimeDesc("PENDING_APPROVAL")).thenReturn(List.of());
        when(leaveRequestRepository.findByStatusOrderByCreatedAtDesc("PENDING")).thenReturn(List.of());
        when(inventoryItemRepository.findAll()).thenReturn(List.of());
        when(orderRepository.findTop20ByOrderByCreatedAtDesc()).thenReturn(List.of());

        AdminDashboardDtos.DashboardSummaryResponse summary = newAdminDashboardService().getDashboardSummary("live");
        assertThat(summary.revenue()).isZero();
        assertThat(summary.orderCount()).isZero();
    }

    @Test
    void adminDashboardController_allPreAuthorizeAuthoritiesExistInPermissionEnum() {
        Pattern singleQuoted = Pattern.compile("'([^']+)'");
        for (Method m : AdminDashboardController.class.getDeclaredMethods()) {
            PreAuthorize ann = m.getAnnotation(PreAuthorize.class);
            if (ann != null) {
                Matcher matcher = singleQuoted.matcher(ann.value());
                while (matcher.find()) {
                    String authority = matcher.group(1);
                    assertThat(Permission.fromAuthority(authority))
                            .as("Authority %s on %s", authority, m.getName())
                            .isPresent();
                }
            }
        }
    }

    @Test
    void voidOrRefundBill_forwardsRealClientIpToManagerPinRateLimiter() {
        UUID billId = UUID.randomUUID();
        UUID managerId = UUID.randomUUID();
        BillEntity bill = BillEntity.builder()
                .id(billId).orderId(UUID.randomUUID()).billCode("BILL-IP")
                .subtotal(100_000L).finalAmount(100_000L).status("UNPAID")
                .createdAt(Instant.now()).updatedAt(Instant.now()).build();

        org.springframework.mock.web.MockHttpServletRequest httpRequest =
                new org.springframework.mock.web.MockHttpServletRequest();
        httpRequest.setRemoteAddr("10.1.2.3");
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(httpRequest));
        try {
            when(billRepository.findByVoidIdempotencyKey("ip-1")).thenReturn(Optional.empty());
            when(authService.verifyManagerPin(any(), eq("10.1.2.3"))).thenReturn(new VerifyManagerPinResponse(
                    true, managerId, "MGR01", "Quản lý", "MANAGER", 20, "tok", 300));
            when(billRepository.findByIdForUpdate(billId)).thenReturn(Optional.of(bill));
            when(billRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
            when(orderRepository.findById(any())).thenReturn(Optional.empty());
            when(orderRepository.findAllById(any())).thenReturn(List.of());
            when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(any())).thenReturn(List.of());
            when(paymentRepository.findByBillIdIn(any())).thenReturn(List.of());
            when(userRepository.findAllById(any())).thenReturn(List.of());

            newAdminBillService().voidOrRefundBill(
                    billId,
                    new AdminBillDtos.VoidOrRefundBillRequest("Khách đổi bàn", "1234", 0L, false, "ip-1"),
                    "ip-1", managerId);

            verify(authService).verifyManagerPin(any(), eq("10.1.2.3"));
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void settleShift_rejectsDiscrepancyWithoutReason() {
        UUID managerId = UUID.randomUUID();
        UUID shiftId = UUID.randomUUID();
        UserEntity manager = mockUser(managerId, "MANAGER", "Nguyễn Quản Lý");
        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(managerId)
                .startTime(Instant.now())
                .openingCash(1_000_000L)
                .closingCashSystem(1_000_000L)
                .status("OPEN")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(userRepository.findById(managerId)).thenReturn(Optional.of(manager));
        when(cashShiftRepository.findBySettleIdempotencyKey("settle-1")).thenReturn(Optional.empty());
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(shift));
        when(paymentRepository.findByCreatedAtBetween(any(), any())).thenReturn(List.of());
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());

        assertThatThrownBy(() -> newPosShiftService().settleShift(
                new PosShiftDtos.SettleShiftRequest(shiftId, 900_000L, "   ", "settle-1"),
                "settle-1",
                managerId
        )).isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo("DISCREPANCY_REASON_REQUIRED");
    }

    @Test
    void listBills_paginatesWhilePreservingFullSummaryTotals() {
        List<BillEntity> fiveBills = List.of(
                BillEntity.builder().id(UUID.randomUUID()).orderId(UUID.randomUUID()).billCode("BILL-05")
                        .subtotal(100_000L).finalAmount(100_000L).status("PAID").createdAt(Instant.now()).build(),
                BillEntity.builder().id(UUID.randomUUID()).orderId(UUID.randomUUID()).billCode("BILL-04")
                        .subtotal(200_000L).finalAmount(200_000L).status("PAID").createdAt(Instant.now()).build(),
                BillEntity.builder().id(UUID.randomUUID()).orderId(UUID.randomUUID()).billCode("BILL-03")
                        .subtotal(300_000L).finalAmount(300_000L).status("PAID").createdAt(Instant.now()).build(),
                BillEntity.builder().id(UUID.randomUUID()).orderId(UUID.randomUUID()).billCode("BILL-02")
                        .subtotal(150_000L).finalAmount(150_000L).status("UNPAID").createdAt(Instant.now()).build(),
                BillEntity.builder().id(UUID.randomUUID()).orderId(UUID.randomUUID()).billCode("BILL-01")
                        .subtotal(50_000L).finalAmount(50_000L).status("CANCELLED").createdAt(Instant.now()).build()
        );

        when(billRepository.findAllByOrderByCreatedAtDesc()).thenReturn(fiveBills);
        when(orderRepository.findAllById(any())).thenReturn(List.of());
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(any())).thenReturn(List.of());
        when(paymentRepository.findByBillIdIn(any())).thenReturn(List.of());

        AdminBillService service = newAdminBillService();
        AdminBillDtos.AdminBillsSummaryResponse page1 = service.listBills("ALL", "ALL", null, null, null, 1, 2);

        assertThat(page1.page()).isEqualTo(1);
        assertThat(page1.size()).isEqualTo(2);
        assertThat(page1.totalElements()).isEqualTo(5L);
        assertThat(page1.totalPages()).isEqualTo(3);
        assertThat(page1.bills()).extracting(AdminBillDtos.AdminBillResponse::billCode)
                .containsExactly("BILL-03", "BILL-02");
        // Tổng KPI vẫn tính trên toàn bộ 5 hóa đơn khớp bộ lọc
        assertThat(page1.totalRevenue()).isEqualTo(600_000L);
        assertThat(page1.paidCount()).isEqualTo(3);
        assertThat(page1.unpaidCount()).isEqualTo(1);
        assertThat(page1.voidOrRefundCount()).isEqualTo(1);

        // Trang cuối chỉ còn 1 phần tử; trang vượt biên trả rỗng an toàn
        AdminBillDtos.AdminBillsSummaryResponse page2 = service.listBills("ALL", "ALL", null, null, null, 2, 2);
        assertThat(page2.bills()).extracting(AdminBillDtos.AdminBillResponse::billCode).containsExactly("BILL-01");
        AdminBillDtos.AdminBillsSummaryResponse outOfRange = service.listBills("ALL", "ALL", null, null, null, 9, 2);
        assertThat(outOfRange.bills()).isEmpty();
        assertThat(outOfRange.totalElements()).isEqualTo(5L);
    }
}
