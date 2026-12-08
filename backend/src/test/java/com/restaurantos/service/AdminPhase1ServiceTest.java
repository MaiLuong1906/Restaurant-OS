package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.common.dto.auth.VerifyManagerPinResponse;
import com.restaurantos.dto.admin.AdminBillDtos;
import com.restaurantos.dto.admin.AdminDashboardDtos;
import com.restaurantos.dto.pos.PosShiftDtos;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.CashShiftEntity;
import com.restaurantos.entity.CashShiftPayoutEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.RoleEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.BillRepository;
import com.restaurantos.repository.CashShiftPayoutRepository;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminPhase1ServiceTest {

    @Mock private CashShiftRepository cashShiftRepository;
    @Mock private CashShiftPayoutRepository payoutRepository;
    @Mock private UserRepository userRepository;
    @Mock private AdminAuditLogRepository auditLogRepository;
    @Mock private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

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

    private UserEntity mockManager(UUID id) {
        RoleEntity role = RoleEntity.builder().id(UUID.randomUUID()).code("MANAGER").name("Quản lý").build();
        return UserEntity.builder()
                .id(id)
                .fullName("Nguyễn Quản Lý")
                .username("manager1")
                .role(role)
                .isActive(true)
                .build();
    }

    @Test
    void reconcilePayout_refundsSurplusCashBackToDrawer() {
        UUID managerId = UUID.randomUUID();
        UUID shiftId = UUID.randomUUID();
        UUID payoutId = UUID.randomUUID();
        UserEntity manager = mockManager(managerId);

        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(managerId)
                .startTime(Instant.now())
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
        when(payoutRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(cashShiftRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of(payout));
        when(userRepository.findAllById(any())).thenReturn(List.of(manager));

        PosShiftService service = new PosShiftService(
                cashShiftRepository, payoutRepository, userRepository, auditLogRepository, messagingTemplateProvider);

        PosShiftDtos.CashShiftResponse result = service.reconcilePayout(
                payoutId,
                new PosShiftDtos.ReconcilePayoutRequest(350_000L, "https://example.com/receipt.jpg", "RECONCILED"),
                managerId
        );

        assertThat(result.expectedCashInDrawer()).isEqualTo(1_650_000L);
        assertThat(result.cashRefundsOrPayouts()).isEqualTo(350_000L);
    }

    @Test
    void voidOrRefundBill_requiresValidManagerPinAndMarksRefunded() {
        UUID billId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID managerId = UUID.randomUUID();

        BillEntity bill = BillEntity.builder()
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

        when(billRepository.findByVoidIdempotencyKey("key-1")).thenReturn(Optional.empty());
        when(authService.verifyManagerPin(any())).thenReturn(new VerifyManagerPinResponse(
                true, managerId, "MGR01", "Nguyễn Quản Lý", "MANAGER", 20, "tok", 300));
        when(billRepository.findByIdForUpdate(billId)).thenReturn(Optional.of(bill));
        when(billRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(orderRepository.findAllById(any())).thenReturn(List.of());
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(any())).thenReturn(List.of());
        when(paymentRepository.findByBillIdIn(any())).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(mockManager(managerId)));

        AdminBillService service = new AdminBillService(
                billRepository, paymentRepository, orderRepository, orderItemRepository,
                orderItemVoidRepository, kitchenWastageRepository, tableRepository,
                userRepository, auditLogRepository, authService, new ObjectMapper(), messagingTemplateProvider);

        AdminBillDtos.AdminBillResponse res = service.voidOrRefundBill(
                billId,
                new AdminBillDtos.VoidOrRefundBillRequest("Khách phản hồi món nguội", "1234", 500_000L, true, "key-1"),
                "key-1",
                managerId
        );

        assertThat(res.status()).isEqualTo("REFUNDED");
        assertThat(res.refundAmount()).isEqualTo(500_000L);
        assertThat(res.voidReason()).isEqualTo("Khách phản hồi món nguội");
    }

    @Test
    void kdsSlaMonitor_classifiesGreenYellowRedAccurately() {
        UUID orderId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();
        Instant now = Instant.now();

        OrderEntity order = OrderEntity.builder()
                .id(orderId)
                .tableId(tableId)
                .orderCode("ORD-100")
                .status("CONFIRMED")
                .totalAmount(300_000L)
                .openedAt(now.minus(20, ChronoUnit.MINUTES))
                .createdAt(now.minus(20, ChronoUnit.MINUTES))
                .updatedAt(now)
                .build();
        TableEntity table = TableEntity.builder().id(tableId).tableNumber("VIP-01").status("SERVING").build();

        OrderItemEntity redItem = OrderItemEntity.builder()
                .id(UUID.randomUUID())
                .orderId(orderId)
                .dishId(UUID.randomUUID())
                .portionId(UUID.randomUUID())
                .dishNameSnapshot("Bò Wagyu")
                .portionNameSnapshot("Tiêu chuẩn")
                .quantity(1)
                .unitPrice(300_000L)
                .status("WAITING")
                .isExpedited(false)
                .createdAt(now.minus(18, ChronoUnit.MINUTES))
                .updatedAt(now)
                .build();

        OrderItemEntity greenItem = OrderItemEntity.builder()
                .id(UUID.randomUUID())
                .orderId(orderId)
                .dishId(UUID.randomUUID())
                .portionId(UUID.randomUUID())
                .dishNameSnapshot("Trà đào")
                .portionNameSnapshot("Ly")
                .quantity(2)
                .unitPrice(50_000L)
                .status("WAITING")
                .isExpedited(false)
                .createdAt(now.minus(3, ChronoUnit.MINUTES))
                .updatedAt(now)
                .build();

        when(orderItemRepository.findActiveItems()).thenReturn(List.of(redItem, greenItem));
        when(orderRepository.findAllById(any())).thenReturn(List.of(order));
        when(tableRepository.findAllById(any())).thenReturn(List.of(table));

        AdminDashboardService service = new AdminDashboardService(
                billRepository, paymentRepository, orderRepository, orderItemRepository,
                tableRepository, cashShiftRepository, leaveRequestRepository,
                inventoryItemRepository, messagingTemplateProvider);

        AdminDashboardDtos.KdsSlaMonitorResponse sla = service.getKdsSlaMonitor();
        assertThat(sla.totalActiveItems()).isEqualTo(2);
        assertThat(sla.redCount()).isEqualTo(1);
        assertThat(sla.greenCount()).isEqualTo(1);
        assertThat(sla.items().get(0).slaLevel()).isEqualTo("RED");
    }

    @Test
    void settleShift_rejectsDiscrepancyWithoutReason() {
        UUID managerId = UUID.randomUUID();
        UUID shiftId = UUID.randomUUID();
        UserEntity manager = mockManager(managerId);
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

        PosShiftService service = new PosShiftService(
                cashShiftRepository, payoutRepository, userRepository, auditLogRepository, messagingTemplateProvider);

        assertThatThrownBy(() -> service.settleShift(
                new PosShiftDtos.SettleShiftRequest(shiftId, 900_000L, "   ", "settle-1"),
                "settle-1",
                managerId
        )).isInstanceOf(ResponseStatusException.class);
    }
}
