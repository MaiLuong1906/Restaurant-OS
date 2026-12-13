package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.common.enums.Permission;
import com.restaurantos.dto.BillingDtos.SettleOrderRequest;
import com.restaurantos.dto.pos.PosShiftDtos;
import com.restaurantos.entity.CashDrawerEventEntity;
import com.restaurantos.entity.CashShiftEntity;
import com.restaurantos.entity.CashShiftPayoutEntity;
import com.restaurantos.entity.PaymentEntity;
import com.restaurantos.entity.RoleEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.BillRepository;
import com.restaurantos.repository.CashDrawerEventRepository;
import com.restaurantos.repository.CashShiftPayoutRepository;
import com.restaurantos.repository.CashShiftRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.PaymentRepository;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.repository.TableReservationRepository;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.CustomerTableAuthService;
import com.restaurantos.security.JwtTokenProvider;
import com.restaurantos.config.VietQrProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PosShiftServiceTest {

    @Mock private CashShiftRepository cashShiftRepository;
    @Mock private CashShiftPayoutRepository payoutRepository;
    @Mock private CashDrawerEventRepository drawerEventRepository;
    @Mock private BillRepository billRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private TableRepository tableRepository;
    @Mock private UserRepository userRepository;
    @Mock private AdminAuditLogRepository auditLogRepository;
    @Mock private JwtTokenProvider jwtTokenProvider;
    @Mock private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    // For BillingService Shift Guard test
    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private TableReservationRepository tableReservationRepository;
    @Mock private CustomerTableAuthService customerTableAuthService;
    @Mock private VietQrProperties vietQrProperties;
    @Mock private ObjectProvider<TableSessionService> tableSessionServiceProvider;
    @Mock private ObjectProvider<CashShiftRepository> cashShiftRepositoryProvider;

    private PosShiftService posShiftService;
    private UUID cashierId;
    private UUID managerId;
    private UserEntity cashierUser;
    private UserEntity managerUser;

    @BeforeEach
    void setUp() {
        posShiftService = new PosShiftService(
                cashShiftRepository,
                payoutRepository,
                drawerEventRepository,
                billRepository,
                paymentRepository,
                tableRepository,
                userRepository,
                auditLogRepository,
                jwtTokenProvider,
                new ObjectMapper(),
                messagingTemplateProvider
        );

        cashierId = UUID.randomUUID();
        managerId = UUID.randomUUID();

        RoleEntity cashierRole = new RoleEntity();
        cashierRole.setCode("CASHIER");
        cashierUser = new UserEntity();
        cashierUser.setId(cashierId);
        cashierUser.setFullName("Thu ngân Lan");
        cashierUser.setRole(cashierRole);

        RoleEntity managerRole = new RoleEntity();
        managerRole.setCode("MANAGER");
        managerUser = new UserEntity();
        managerUser.setId(managerId);
        managerUser.setFullName("Quản lý Minh");
        managerUser.setRole(managerRole);
    }

    @Test
    void getCurrentShift_shouldEnableBlindModeForCashierAndExposeNumbersForManager() {
        UUID shiftId = UUID.randomUUID();
        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(cashierId)
                .startTime(Instant.now().minusSeconds(3600))
                .openingCash(2_000_000L)
                .closingCashSystem(2_000_000L)
                .status("OPEN")
                .openingDenominations("{\"500000\":4}")
                .closingDenominations("{}")
                .build();

        PaymentEntity cashPayment = PaymentEntity.builder()
                .id(UUID.randomUUID())
                .billId(UUID.randomUUID())
                .paymentMethod("CASH")
                .amount(350_000L)
                .status("COMPLETED")
                .build();

        when(cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN")).thenReturn(Optional.of(shift));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of());
        when(drawerEventRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(cashierUser));
        when(paymentRepository.findByCreatedAtBetween(any(), any())).thenReturn(List.of(cashPayment));
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());
        when(userRepository.findById(cashierId)).thenReturn(Optional.of(cashierUser));
        when(userRepository.findById(managerId)).thenReturn(Optional.of(managerUser));

        PosShiftDtos.CashShiftResponse cashierView = posShiftService.getCurrentShift(cashierId);
        assertThat(cashierView.blindMode()).isTrue();
        assertThat(cashierView.expectedCashInDrawer()).isNull();
        assertThat(cashierView.cashSales()).isNull();
        assertThat(cashierView.totalRevenue()).isNull();
        assertThat(cashierView.openingCash()).isEqualTo(2_000_000L);
        assertThat(cashierView.openingDenominations()).containsEntry("500000", 4);

        PosShiftDtos.CashShiftResponse managerView = posShiftService.getCurrentShift(managerId);
        assertThat(managerView.blindMode()).isFalse();
        assertThat(managerView.expectedCashInDrawer()).isEqualTo(2_350_000L);
        assertThat(managerView.cashSales()).isEqualTo(350_000L);
    }

    @Test
    void openNewShift_shouldRejectWhenDenominationsDoNotMatchOpeningCash() {
        when(userRepository.findById(cashierId)).thenReturn(Optional.of(cashierUser));

        PosShiftDtos.OpenShiftRequest req = new PosShiftDtos.OpenShiftRequest(
                2_000_000L,
                Map.of("500000", 3), // 1.500.000 != 2.000.000
                "Mở ca sáng",
                "idem-open-1"
        );

        assertThatThrownBy(() -> posShiftService.openNewShift(req, "idem-open-1", cashierId))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("không khớp");
    }

    @Test
    void recordInternalPayout_shouldRequireManagerApprovalOver500kForCashier() {
        UUID shiftId = UUID.randomUUID();
        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(cashierId)
                .startTime(Instant.now().minusSeconds(1800))
                .openingCash(2_000_000L)
                .status("OPEN")
                .build();

        when(userRepository.findById(cashierId)).thenReturn(Optional.of(cashierUser));
        when(payoutRepository.findByIdempotencyKey("idem-pay-1")).thenReturn(Optional.empty());
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(shift));

        PosShiftDtos.RecordPayoutRequest reqWithoutPin = new PosShiftDtos.RecordPayoutRequest(
                shiftId, 600_000L, "Mua gấp hải sản", "Bếp trưởng", null, null, "idem-pay-1"
        );

        assertThatThrownBy(() -> posShiftService.recordInternalPayout(reqWithoutPin, "idem-pay-1", cashierId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo("PETTY_CASH_APPROVAL_REQUIRED");

        // Với managerApprovalToken hợp lệ -> thành công và gắn approvedBy
        when(jwtTokenProvider.validateManagerApprovalToken("valid-pin-jwt", Permission.POS_PETTY_CASH_APPROVE, null))
                .thenReturn(managerId);
        when(paymentRepository.findByCreatedAtBetween(any(), any())).thenReturn(List.of());
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());
        when(cashShiftRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of());
        when(drawerEventRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(cashierUser, managerUser));

        PosShiftDtos.RecordPayoutRequest reqWithPin = new PosShiftDtos.RecordPayoutRequest(
                shiftId, 600_000L, "Mua gấp hải sản", "Bếp trưởng", null, "valid-pin-jwt", "idem-pay-1"
        );
        PosShiftDtos.CashShiftResponse res = posShiftService.recordInternalPayout(reqWithPin, "idem-pay-1", cashierId);
        assertThat(res.cashRefundsOrPayouts()).isEqualTo(600_000L);
        verify(payoutRepository).save(any(CashShiftPayoutEntity.class));
    }

    @Test
    void settleShift_shouldReturnDiscrepancyCodeWhenBlindCountMismatchesWithoutReason() {
        UUID shiftId = UUID.randomUUID();
        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(cashierId)
                .startTime(Instant.now().minusSeconds(3600))
                .openingCash(2_000_000L)
                .status("OPEN")
                .build();

        when(userRepository.findById(cashierId)).thenReturn(Optional.of(cashierUser));
        when(cashShiftRepository.findBySettleIdempotencyKey("idem-settle-1")).thenReturn(Optional.empty());
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(shift));
        when(paymentRepository.findByCreatedAtBetween(any(), any())).thenReturn(List.of());
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());

        PosShiftDtos.SettleShiftRequest req = new PosShiftDtos.SettleShiftRequest(
                shiftId, 1_950_000L, Map.of("500000", 3, "100000", 4, "50000", 1), null, "idem-settle-1"
        );

        assertThatThrownBy(() -> posShiftService.settleShift(req, "idem-settle-1", cashierId))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException be = (BusinessException) ex;
                    assertThat(be.getErrorCode()).isEqualTo("DISCREPANCY_REASON_REQUIRED");
                    // Blind Count: tuyệt đối không rò rỉ con số chênh lệch trong message lỗi cho thu ngân
                    assertThat(be.getMessage()).doesNotContain("50000");
                    assertThat(be.getMessage()).doesNotContain("-50000");
                });
    }

    @Test
    void preCloseCheck_shouldCountOpenTablesAndPendingPayouts() {
        UUID shiftId = UUID.randomUUID();
        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(cashierId)
                .status("OPEN")
                .build();
        TableEntity occupied = new TableEntity();
        occupied.setStatus("OCCUPIED");
        TableEntity vacant = new TableEntity();
        vacant.setStatus("VACANT");

        CashShiftPayoutEntity pendingPayout = CashShiftPayoutEntity.builder()
                .id(UUID.randomUUID())
                .shiftId(shiftId)
                .receiptStatus("PENDING_RECEIPT")
                .approvedBy(null)
                .build();

        when(userRepository.findById(cashierId)).thenReturn(Optional.of(cashierUser));
        when(cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN")).thenReturn(Optional.of(shift));
        when(tableRepository.findAll()).thenReturn(List.of(occupied, vacant));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of(pendingPayout));

        PosShiftDtos.PreCloseCheckResponse res = posShiftService.preCloseCheck(cashierId);
        assertThat(res.openTablesCount()).isEqualTo(1);
        assertThat(res.pendingPayoutsCount()).isEqualTo(1);
        assertThat(res.unapprovedPayoutsCount()).isEqualTo(1);
        assertThat(res.canCloseCleanly()).isFalse();
        assertThat(res.warnings()).hasSize(3);
    }

    @Test
    void recordDrawerEvent_shouldPersistNoSaleEventAndAuditLog() {
        UUID shiftId = UUID.randomUUID();
        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(cashierId)
                .startTime(Instant.now().minusSeconds(1200))
                .openingCash(1_000_000L)
                .status("OPEN")
                .build();

        when(userRepository.findById(cashierId)).thenReturn(Optional.of(cashierUser));
        when(drawerEventRepository.findByIdempotencyKey("idem-drw-1")).thenReturn(Optional.empty());
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(shift));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of());
        when(drawerEventRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(cashierUser));
        when(paymentRepository.findByCreatedAtBetween(any(), any())).thenReturn(List.of());
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());

        PosShiftDtos.RecordDrawerEventRequest req = new PosShiftDtos.RecordDrawerEventRequest(
                shiftId, "NO_SALE_OPEN", "Đổi tiền lẻ cho khách", null, "idem-drw-1"
        );
        posShiftService.recordDrawerEvent(req, "idem-drw-1", cashierId);

        verify(drawerEventRepository).save(any(CashDrawerEventEntity.class));
        verify(auditLogRepository).save(any());
    }

    @Test
    void recordDrawerEvent_shouldRejectInvalidEventTypeAndSupportIdempotentReplay() {
        UUID shiftId = UUID.randomUUID();
        PosShiftDtos.RecordDrawerEventRequest invalidReq = new PosShiftDtos.RecordDrawerEventRequest(
                shiftId, "INVALID_VERY_LONG_EVENT_TYPE_OVER_40_CHARS_12345", "Test", null, "idem-drw-bad"
        );
        assertThatThrownBy(() -> posShiftService.recordDrawerEvent(invalidReq, "idem-drw-bad", cashierId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo("INVALID_DRAWER_EVENT_TYPE");

        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(cashierId)
                .startTime(Instant.now().minusSeconds(600))
                .openingCash(1_000_000L)
                .status("OPEN")
                .build();
        CashDrawerEventEntity existing = CashDrawerEventEntity.builder()
                .id(UUID.randomUUID())
                .shiftId(shiftId)
                .eventType("NO_SALE_OPEN")
                .reason("Đổi tiền lẻ")
                .actorId(cashierId)
                .idempotencyKey("idem-drw-replay")
                .build();

        when(userRepository.findById(cashierId)).thenReturn(Optional.of(cashierUser));
        when(drawerEventRepository.findByIdempotencyKey("idem-drw-replay"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existing));
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(shift));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of());
        when(drawerEventRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of(existing));
        when(userRepository.findAllById(any())).thenReturn(List.of(cashierUser));
        when(paymentRepository.findByCreatedAtBetween(any(), any())).thenReturn(List.of());
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());

        PosShiftDtos.RecordDrawerEventRequest replayReq = new PosShiftDtos.RecordDrawerEventRequest(
                shiftId, "NO_SALE_OPEN", "Đổi tiền lẻ", null, "idem-drw-replay"
        );
        PosShiftDtos.CashShiftResponse res = posShiftService.recordDrawerEvent(replayReq, "idem-drw-replay", cashierId);
        assertThat(res.drawerEvents()).hasSize(1);
    }

    @Test
    void billingSettleOrder_shouldBlockCashPaymentWhenNoOpenShift() {
        BillingService billingService = new BillingService(
                orderRepository,
                orderItemRepository,
                tableRepository,
                tableReservationRepository,
                billRepository,
                paymentRepository,
                customerTableAuthService,
                jwtTokenProvider,
                vietQrProperties,
                messagingTemplateProvider,
                tableSessionServiceProvider,
                cashShiftRepositoryProvider
        );

        when(paymentRepository.findByIdempotencyKey("idem-cash-1")).thenReturn(Optional.empty());
        when(cashShiftRepositoryProvider.getIfAvailable()).thenReturn(cashShiftRepository);
        when(cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN")).thenReturn(Optional.empty());

        SettleOrderRequest req = new SettleOrderRequest(
                "CASH", 0L, null, 200_000L, null, "idem-cash-1"
        );

        assertThatThrownBy(() -> billingService.settleOrder(
                UUID.randomUUID(), cashierId, com.restaurantos.common.enums.UserRole.CASHIER, "idem-cash-1", req))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo("SHIFT_NOT_OPEN");
    }
}
