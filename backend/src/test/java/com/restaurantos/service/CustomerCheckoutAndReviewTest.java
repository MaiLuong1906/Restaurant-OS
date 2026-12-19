package com.restaurantos.service;

import com.restaurantos.common.enums.Permission;
import com.restaurantos.common.enums.UserRole;
import com.restaurantos.config.VietQrProperties;
import com.restaurantos.controller.PosBillingController;
import com.restaurantos.dto.BillingDtos.RequestPaymentRequest;
import com.restaurantos.dto.BillingDtos.RequestPaymentResponse;
import com.restaurantos.dto.BillingDtos.SettleOrderRequest;
import com.restaurantos.dto.BillingDtos.SettleOrderResponse;
import com.restaurantos.dto.ReviewDtos.CreateReviewRequest;
import com.restaurantos.dto.ReviewDtos.PublicReviewItemDto;
import com.restaurantos.dto.ReviewDtos.PublicReviewsSummaryResponse;
import com.restaurantos.dto.ReviewDtos.ReviewResponse;
import com.restaurantos.dto.TableOrderRealtimeEvent;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.PaymentEntity;
import com.restaurantos.entity.ReviewEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.TableReservationEntity;
import com.restaurantos.enums.ReservationStatus;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.repository.BillRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.PaymentRepository;
import com.restaurantos.repository.ReviewRepository;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.repository.TableReservationRepository;
import com.restaurantos.security.CustomerTableAuthService;
import com.restaurantos.security.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerCheckoutAndReviewTest {

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advanceMinutes(long minutes) {
            this.current = this.current.plusSeconds(minutes * 60L);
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
    private TableRepository tableRepository;
    @Mock
    private TableReservationRepository tableReservationRepository;
    @Mock
    private BillRepository billRepository;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private ReviewRepository reviewRepository;
    @Mock
    private CustomerTableAuthService customerTableAuthService;
    @Mock
    private JwtTokenProvider jwtTokenProvider;
    @Mock
    private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    @Mock
    private SimpMessagingTemplate messagingTemplate;
    @Mock
    private ObjectProvider<TableSessionService> tableSessionServiceProvider;
    @Mock
    private TableSessionService tableSessionService;

    private VietQrProperties vietQrProperties;
    private BillingService billingService;
    private ReviewService reviewService;
    private MutableClock clock;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-06T09:00:00Z"));
        vietQrProperties = new VietQrProperties();
        vietQrProperties.setBankId("MB");
        vietQrProperties.setAccountNo("0000123456789");
        vietQrProperties.setAccountName("PHO CO RESTAURANT DEMO");

        lenient().when(messagingTemplateProvider.getIfAvailable()).thenReturn(messagingTemplate);
        lenient().when(tableSessionServiceProvider.getIfAvailable()).thenReturn(tableSessionService);

        billingService = new BillingService(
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
                null
        );

        reviewService = new ReviewService(
                reviewRepository,
                orderRepository,
                billRepository,
                tableRepository,
                customerTableAuthService,
                messagingTemplateProvider,
                clock
        );
    }

    @Nested
    @DisplayName("Slice 3 — UC05 Request Payment, VietQR Động & POS Settle (V3)")
    class Slice3BillingTests {

        private UUID tableId;
        private UUID orderId;
        private UUID cashierId;
        private String tableToken;
        private TableEntity table;
        private OrderEntity order;

        @BeforeEach
        void initOrderAndTable() {
            tableId = UUID.randomUUID();
            orderId = UUID.randomUUID();
            cashierId = UUID.randomUUID();
            tableToken = "token-table-04";

            table = TableEntity.builder()
                    .id(tableId)
                    .tableNumber("Bàn 04")
                    .qrCodeToken(tableToken)
                    .status("SERVING")
                    .build();

            order = OrderEntity.builder()
                    .id(orderId)
                    .tableId(tableId)
                    .orderCode("ORD-20261206")
                    .status("SERVED")
                    .totalAmount(250000L)
                    .createdAt(clock.instant())
                    .updatedAt(clock.instant())
                    .build();
        }

        @Test
        @DisplayName("AC-3: requestPayment đổi SERVING -> BILLING, KHÔNG tạo bills, loại món REJECTED và sinh URL VietQR động")
        void requestPayment_transitionsToBilling_generatesDynamicVietQr_andBroadcastsPosAndWaiter() {
            OrderItemEntity validItem = OrderItemEntity.builder()
                    .id(UUID.randomUUID()).orderId(orderId).quantity(2).unitPrice(75000L).status("SERVED").build();
            OrderItemEntity rejectedItem = OrderItemEntity.builder()
                    .id(UUID.randomUUID()).orderId(orderId).quantity(1).unitPrice(100000L).status("REJECTED").build();

            when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(orderItemRepository.findByOrderId(orderId)).thenReturn(List.of(validItem, rejectedItem));

            String idemKey = UUID.randomUUID().toString();
            TransactionSynchronizationManager.initSynchronization();
            try {
                RequestPaymentResponse res = billingService.requestPayment(
                        orderId, tableToken, idemKey, new RequestPaymentRequest("VIETQR", idemKey)
                );

                assertThat(res.tableStatus()).isEqualTo("BILLING");
                assertThat(table.getStatus()).isEqualTo("BILLING");
                assertThat(res.subtotal()).isEqualTo(150000L);
                assertThat(res.finalAmount()).isEqualTo(150000L);
                assertThat(res.vietQrUrl()).contains(
                        "https://img.vietqr.io/image/MB-0000123456789-compact2.png?amount=150000",
                        "addInfo=BAN04%20ORD-20261206",
                        "accountName=PHO%20CO%20RESTAURANT%20DEMO"
                );

                // Tuyệt đối không tạo bills ở bước request-payment
                verify(billRepository, never()).save(any());
                verify(billRepository, never()).saveAndFlush(any());
                verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));

                for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
                    sync.afterCommit();
                }

                verify(messagingTemplate, times(1)).convertAndSend(eq(TableService.POS_TABLES_TOPIC), any(Map.class));
                verify(messagingTemplate, times(1)).convertAndSend(eq(CustomerSupportService.WAITER_ALERTS_TOPIC), any(Map.class));
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        }

        @Test
        @DisplayName("AC-4: settleOrder ghi đúng thứ tự V3 (Bill UNPAID -> Payment COMPLETED -> Bill PAID), đóng session & phát ORDER_PAID")
        void settleOrder_enforcesV3WriteOrder_closesSession_andPublishesOrderPaidAfterCommit() {
            OrderItemEntity item = OrderItemEntity.builder()
                    .id(UUID.randomUUID()).orderId(orderId).quantity(2).unitPrice(125000L).status("SERVED").build();

            when(paymentRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
            when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(orderItemRepository.findByOrderId(orderId)).thenReturn(List.of(item));
            when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of());
            when(billRepository.saveAndFlush(any(BillEntity.class))).thenAnswer(inv -> inv.getArgument(0));
            when(paymentRepository.saveAndFlush(any(PaymentEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            String idemKey = UUID.randomUUID().toString();
            SettleOrderRequest req = new SettleOrderRequest("CASH", 50000L, "Voucher khai trương", 250000L, null, idemKey);

            TransactionSynchronizationManager.initSynchronization();
            try {
                // MANAGER có trần giảm giá 20% (50,000 / 250,000 = 20% -> trong trần, không cần PIN duyệt)
                SettleOrderResponse res = billingService.settleOrder(orderId, cashierId, UserRole.MANAGER, idemKey, req);

                // Kiểm tra công thức chk_bills_math_balance: (250000 - 50000) + 0 + 0 = 200000
                assertThat(res.subtotal()).isEqualTo(250000L);
                assertThat(res.discountAmount()).isEqualTo(50000L);
                assertThat(res.finalAmount()).isEqualTo(200000L);
                assertThat(res.tenderedAmount()).isEqualTo(250000L);
                assertThat(res.changeAmount()).isEqualTo(50000L);
                assertThat(res.tableStatus()).isEqualTo("CLEANING");
                assertThat(order.getStatus()).isEqualTo("COMPLETED");
                assertThat(order.getClosedAt()).isNotNull();

                // Kiểm chứng thứ tự ghi DB bắt buộc theo V3 trigger trg_verify_bill_payment_on_paid
                InOrder writeOrder = inOrder(billRepository, paymentRepository);
                writeOrder.verify(billRepository).saveAndFlush(any(BillEntity.class));
                writeOrder.verify(paymentRepository).saveAndFlush(any(PaymentEntity.class));
                writeOrder.verify(billRepository).saveAndFlush(any(BillEntity.class));

                verify(tableSessionService).closeSession(tableId);
                verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));

                for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
                    sync.afterCommit();
                }

                ArgumentCaptor<TableOrderRealtimeEvent> paidCaptor = ArgumentCaptor.forClass(TableOrderRealtimeEvent.class);
                verify(messagingTemplate).convertAndSend(eq("/topic/table/" + tableId + "/orders"), paidCaptor.capture());
                TableOrderRealtimeEvent paidEvent = paidCaptor.getValue();
                assertThat(paidEvent.type()).isEqualTo("ORDER_PAID");
                assertThat(paidEvent.orderId()).isEqualTo(orderId);
                assertThat(paidEvent.billCode()).isEqualTo(res.billCode());
                assertThat(paidEvent.finalAmount()).isEqualTo(200000L);
                assertThat(paidEvent.paymentMethod()).isEqualTo("CASH");
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        }

        @Test
        @DisplayName("Multi-order & Idempotency: Bàn còn đơn mở khác không đóng session; replay idempotencyKey trả 200 không ghi trùng")
        void settleOrder_keepsSessionWhenOtherOpenOrderExists_andSupportsIdempotencyReplay() {
            OrderEntity anotherOpenOrder = OrderEntity.builder()
                    .id(UUID.randomUUID()).tableId(tableId).status("PLACED").build();

            when(paymentRepository.findByIdempotencyKey("idem-settle-1")).thenReturn(Optional.empty());
            when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(orderItemRepository.findByOrderId(orderId)).thenReturn(List.of());
            when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of(anotherOpenOrder));
            when(billRepository.saveAndFlush(any(BillEntity.class))).thenAnswer(inv -> inv.getArgument(0));
            when(paymentRepository.saveAndFlush(any(PaymentEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            SettleOrderResponse first = billingService.settleOrder(
                    orderId, cashierId, UserRole.CASHIER, "idem-settle-1",
                    new SettleOrderRequest("VIETQR", 0L, null, null, "TXN-01", "idem-settle-1")
            );
            verify(tableSessionService, never()).closeSession(any());
            assertThat(table.getStatus()).isEqualTo("SERVING");

            // Replay cùng idempotencyKey -> trả 200 không ghi thêm bill/payment
            BillEntity savedBill = BillEntity.builder()
                    .id(first.billId()).orderId(orderId).billCode(first.billCode())
                    .subtotal(250000L).discountAmount(0L).taxAmount(0L).serviceCharge(0L).finalAmount(250000L)
                    .status("PAID").paidAt(first.paidAt()).build();
            PaymentEntity savedPayment = PaymentEntity.builder()
                    .id(first.paymentId()).billId(first.billId()).paymentMethod("VIETQR")
                    .amount(250000L).tenderedAmount(250000L).changeAmount(0L).idempotencyKey("idem-settle-1").build();

            when(paymentRepository.findByIdempotencyKey("idem-settle-1")).thenReturn(Optional.of(savedPayment));
            when(billRepository.findById(first.billId())).thenReturn(Optional.of(savedBill));
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));

            SettleOrderResponse replay = billingService.settleOrder(
                    orderId, cashierId, UserRole.CASHIER, "idem-settle-1",
                    new SettleOrderRequest("VIETQR", 0L, null, null, "TXN-01", "idem-settle-1")
            );
            assertThat(replay.billCode()).isEqualTo(first.billCode());
            assertThat(replay.finalAmount()).isEqualTo(250000L);
            verify(paymentRepository, times(1)).saveAndFlush(any());
        }

        @Test
        @DisplayName("RBAC POS Settle: bảo vệ bằng POS:SETTLEMENT:EXECUTE (chỉ CASHIER/MANAGER/OWNER, chặn WAITER/CHEF)")
        void posBillingController_hasCorrectPreAuthorizePermission() throws NoSuchMethodException {
            Method settleMethod = PosBillingController.class.getMethod(
                    "settleOrder", String.class, SettleOrderRequest.class, String.class, String.class, Authentication.class);
            PreAuthorize auth = settleMethod.getAnnotation(PreAuthorize.class);
            assertThat(auth).isNotNull();
            assertThat(auth.value()).contains("POS:SETTLEMENT:EXECUTE");

            assertThat(UserRole.CASHIER.getPermissions()).contains(Permission.POS_SETTLEMENT_EXECUTE);
            assertThat(UserRole.MANAGER.getPermissions()).contains(Permission.POS_SETTLEMENT_EXECUTE);
            assertThat(UserRole.OWNER.getPermissions()).contains(Permission.POS_SETTLEMENT_EXECUTE);
            assertThat(UserRole.WAITER.getPermissions()).doesNotContain(Permission.POS_SETTLEMENT_EXECUTE);
            assertThat(UserRole.CHEF.getPermissions()).doesNotContain(Permission.POS_SETTLEMENT_EXECUTE);
        }

        @Test
        @DisplayName("M1: Tự động khấu trừ tiền cọc đặt bàn khi settle và chốt depositAmount = 0 chống trừ 2 lần")
        void settleOrder_whenTableHasSeatedReservationDeposit_deductsDepositAndClearsReservation() {
            TableReservationEntity depositReservation = TableReservationEntity.builder()
                    .id(UUID.randomUUID())
                    .status(ReservationStatus.SEATED)
                    .depositAmount(200000L)
                    .build();

            OrderItemEntity servedItem = OrderItemEntity.builder()
                    .id(UUID.randomUUID()).orderId(orderId).quantity(1).unitPrice(250000L).status("SERVED").build();

            when(paymentRepository.findByIdempotencyKey("idem-deposit-1")).thenReturn(Optional.empty());
            when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(tableReservationRepository.findActiveSeatedWithDepositByTableId(tableId))
                    .thenReturn(List.of(depositReservation));
            when(orderItemRepository.findByOrderId(orderId)).thenReturn(List.of(servedItem));
            when(billRepository.saveAndFlush(any(BillEntity.class))).thenAnswer(inv -> inv.getArgument(0));
            when(paymentRepository.saveAndFlush(any(PaymentEntity.class))).thenAnswer(inv -> inv.getArgument(0));
            when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of());

            SettleOrderResponse res = billingService.settleOrder(
                    orderId, cashierId, UserRole.CASHIER, "idem-deposit-1",
                    new SettleOrderRequest("CASH", 0L, null, 50000L, null, "idem-deposit-1")
            );

            assertThat(res.subtotal()).isEqualTo(250000L);
            assertThat(res.depositAmount()).isEqualTo(200000L);
            assertThat(res.depositApplied()).isEqualTo(200000L);
            assertThat(res.depositRefund()).isEqualTo(0L);
            assertThat(res.finalAmount()).isEqualTo(50000L);
            assertThat(depositReservation.getDepositAmount()).isEqualTo(0L);
            verify(tableReservationRepository).saveAll(List.of(depositReservation));
        }

        @Test
        @DisplayName("M2: Chặn settle 409 khi đơn vẫn còn món WAITING (chưa phục vụ)")
        void settleOrder_whenOrderHasWaitingItems_throws409() {
            OrderItemEntity waitingItem = OrderItemEntity.builder()
                    .id(UUID.randomUUID()).orderId(orderId).quantity(1).unitPrice(75000L).status("WAITING").build();

            when(paymentRepository.findByIdempotencyKey("idem-waiting-1")).thenReturn(Optional.empty());
            when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(tableReservationRepository.findActiveSeatedWithDepositByTableId(tableId)).thenReturn(List.of());
            when(orderItemRepository.findByOrderId(orderId)).thenReturn(List.of(waitingItem));

            assertThatThrownBy(() -> billingService.settleOrder(
                    orderId, cashierId, UserRole.CASHIER, "idem-waiting-1",
                    new SettleOrderRequest("CASH", 0L, null, 75000L, null, "idem-waiting-1")
            ))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(be.getErrorCode()).isEqualTo("ORDER_HAS_WAITING_ITEMS");
                    });

            verify(billRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("M3: CASHIER giảm giá vượt trần 5% không có approvalToken -> 403; có approvalToken hợp lệ -> 200 & lưu approvedDiscountBy")
        void settleOrder_discountExceedsCashierCeiling_requiresValidManagerApprovalToken() {
            OrderItemEntity servedItem = OrderItemEntity.builder()
                    .id(UUID.randomUUID()).orderId(orderId).quantity(2).unitPrice(100000L).status("SERVED").build();

            when(paymentRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
            when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
            when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
            when(tableReservationRepository.findActiveSeatedWithDepositByTableId(tableId)).thenReturn(List.of());
            when(orderItemRepository.findByOrderId(orderId)).thenReturn(List.of(servedItem));

            // 1. CASHIER giảm 20,000 / 200,000 = 10% (> trần 5%) không có approvalToken -> 403 DISCOUNT_APPROVAL_REQUIRED
            assertThatThrownBy(() -> billingService.settleOrder(
                    orderId, cashierId, UserRole.CASHIER, "idem-disc-no-pin",
                    new SettleOrderRequest("CASH", 20000L, "Khách VIP", 180000L, null, "idem-disc-no-pin", null)
            ))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                        assertThat(be.getErrorCode()).isEqualTo("DISCOUNT_APPROVAL_REQUIRED");
                    });

            // 2. Có approvalToken hợp lệ từ Manager -> 200 OK và lưu đúng approvedDiscountBy
            UUID managerId = UUID.randomUUID();
            when(jwtTokenProvider.validateManagerApprovalToken(
                    "valid-manager-approval-jwt", Permission.POS_DISCOUNT_OVERRIDE_APPROVE, 10))
                    .thenReturn(managerId);
            when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of());
            when(billRepository.saveAndFlush(any(BillEntity.class))).thenAnswer(inv -> inv.getArgument(0));
            when(paymentRepository.saveAndFlush(any(PaymentEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            SettleOrderResponse approvedRes = billingService.settleOrder(
                    orderId, cashierId, UserRole.CASHIER, "idem-disc-with-pin",
                    new SettleOrderRequest("CASH", 20000L, "Khách VIP", 180000L, null, "idem-disc-with-pin", "valid-manager-approval-jwt")
            );
            assertThat(approvedRes.finalAmount()).isEqualTo(180000L);

            ArgumentCaptor<BillEntity> billCaptor = ArgumentCaptor.forClass(BillEntity.class);
            verify(billRepository, times(2)).saveAndFlush(billCaptor.capture());
            assertThat(billCaptor.getAllValues().get(0).getApprovedDiscountBy()).isEqualTo(managerId);
        }
    }

    @Nested
    @DisplayName("Slice 4 — UC06 Đánh Giá Sao, Cảnh Báo Tiêu Cực & Review Cộng Đồng")
    class Slice4ReviewTests {

        private UUID tableId;
        private UUID orderId;
        private String tableToken;
        private TableEntity table;
        private OrderEntity paidOrder;
        private BillEntity paidBill;

        @BeforeEach
        void initPaidOrder() {
            tableId = UUID.randomUUID();
            orderId = UUID.randomUUID();
            tableToken = "token-table-05";

            table = TableEntity.builder()
                    .id(tableId)
                    .tableNumber("Bàn 05")
                    .qrCodeToken(tableToken)
                    .status("CLEANING")
                    .build();

            paidOrder = OrderEntity.builder()
                    .id(orderId)
                    .tableId(tableId)
                    .orderCode("ORD-555")
                    .status("COMPLETED")
                    .totalAmount(180000L)
                    .closedAt(clock.instant().minusSeconds(600))
                    .updatedAt(clock.instant().minusSeconds(600))
                    .build();

            paidBill = BillEntity.builder()
                    .id(UUID.randomUUID())
                    .orderId(orderId)
                    .billCode("BILL-555")
                    .status("PAID")
                    .paidAt(clock.instant().minusSeconds(600))
                    .build();
        }

        @Test
        @DisplayName("AC-5 & AC-6: Đánh giá 5 sao hợp lệ trong cửa sổ 2h -> POSITIVE, không bắn Red Alert")
        void createReview_positive_withinTwoHours_savesWithoutRedAlert() {
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));
            when(reviewRepository.findByIdempotencyKey("rev-key-1")).thenReturn(Optional.empty());
            when(billRepository.findTopByOrderIdAndStatusOrderByPaidAtDesc(orderId, "PAID")).thenReturn(Optional.of(paidBill));
            when(reviewRepository.findByOrderId(orderId)).thenReturn(Optional.empty());
            when(reviewRepository.saveAndFlush(any(ReviewEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            ReviewResponse res = reviewService.createReview(
                    tableToken,
                    "rev-key-1",
                    new CreateReviewRequest(orderId.toString(), 5, 5, 5, "Phở ngon, phục vụ nhanh!", "Minh Anh", "0901234567", "rev-key-1")
            );

            assertThat(res.ratingStars()).isEqualTo(5);
            assertThat(res.sentimentLabel()).isEqualTo("POSITIVE");
            assertThat(res.alertTriggered()).isFalse();
            verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
        }

        @Test
        @DisplayName("AC-6 Red Alert: Đánh giá <= 2 sao hoặc từ khóa nghiêm trọng (có/không dấu) -> NEGATIVE + bắn STOMP Manager & Waiter")
        void createReview_negativeOrCriticalKeyword_triggersRedAlertToManagerAndWaiter() {
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));
            when(reviewRepository.findByIdempotencyKey("rev-neg-1")).thenReturn(Optional.empty());
            when(billRepository.findTopByOrderIdAndStatusOrderByPaidAtDesc(orderId, "PAID")).thenReturn(Optional.of(paidBill));
            when(reviewRepository.findByOrderId(orderId)).thenReturn(Optional.empty());
            when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
            when(reviewRepository.saveAndFlush(any(ReviewEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            // 5 sao nhưng chứa từ khóa không dấu "di vat" vẫn phải kích hoạt Red Alert
            ReviewResponse res = reviewService.createReview(
                    tableToken,
                    "rev-neg-1",
                    new CreateReviewRequest(orderId.toString(), 5, 2, 4, "Phat hien di vat trong bat pho", "Khách A", null, "rev-neg-1")
            );

            assertThat(res.sentimentLabel()).isEqualTo("NEGATIVE");
            assertThat(res.alertTriggered()).isTrue();
            verify(messagingTemplate, times(1)).convertAndSend(eq(ReviewService.MANAGER_ALERTS_TOPIC), any(Map.class));
            verify(messagingTemplate, times(1)).convertAndSend(eq(CustomerSupportService.WAITER_ALERTS_TOPIC), any(Map.class));
        }

        @Test
        @DisplayName("AC-5 Guard: Chặn quá cửa sổ 2 giờ (409), chặn đơn đã đánh giá (409), chặn đơn chưa PAID (409)")
        void createReview_enforcesWindowDuplicateAndPaidStatusGuards() {
            // 1. Quá 2 giờ từ bills.paid_at -> 409 REVIEW_WINDOW_EXPIRED
            clock.advanceMinutes(130);
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));
            when(reviewRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
            when(billRepository.findTopByOrderIdAndStatusOrderByPaidAtDesc(orderId, "PAID")).thenReturn(Optional.of(paidBill));

            assertThatThrownBy(() -> reviewService.createReview(
                    tableToken, "key-expired",
                    new CreateReviewRequest(orderId.toString(), 4, 4, 4, "Ổn", null, null, "key-expired")))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(be.getErrorCode()).isEqualTo("REVIEW_WINDOW_EXPIRED");
                    });

            // 2. Trong cửa sổ 2h nhưng đơn đã có review -> 409 ORDER_ALREADY_REVIEWED
            paidBill.setPaidAt(clock.instant().minusSeconds(300));
            when(reviewRepository.findByOrderId(orderId)).thenReturn(Optional.of(ReviewEntity.builder().id(UUID.randomUUID()).orderId(orderId).build()));

            assertThatThrownBy(() -> reviewService.createReview(
                    tableToken, "key-dup",
                    new CreateReviewRequest(orderId.toString(), 5, 5, 5, "Lần 2", null, null, "key-dup")))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(be.getErrorCode()).isEqualTo("ORDER_ALREADY_REVIEWED");
                    });

            // 3. Đơn chưa thanh toán -> 409 ORDER_NOT_PAID
            paidOrder.setStatus("SERVED");
            assertThatThrownBy(() -> reviewService.createReview(
                    tableToken, "key-unpaid",
                    new CreateReviewRequest(orderId.toString(), 5, 5, 5, "Chưa trả tiền", null, null, "key-unpaid")))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(be.getErrorCode()).isEqualTo("ORDER_NOT_PAID");
                    });
        }

        @Test
        @DisplayName("AC-6 Public Reviews: Trả điểm trung bình, ẩn tên trống bằng mặc định và DTO tuyệt đối không có customerPhone")
        void getPublicReviews_returnsSummaryAndNeverExposesCustomerPhone() {
            ReviewEntity r1 = ReviewEntity.builder()
                    .id(UUID.randomUUID()).orderId(orderId).ratingStars(5).foodQualityScore(5).serviceScore(5)
                    .comment("Rất ngon").customerName("  ").customerPhone("0988777666").sentimentLabel("POSITIVE")
                    .createdAt(clock.instant()).build();
            ReviewEntity r2 = ReviewEntity.builder()
                    .id(UUID.randomUUID()).orderId(UUID.randomUUID()).ratingStars(4).foodQualityScore(4).serviceScore(5)
                    .comment("Không gian đẹp").customerName("Tuấn Anh").customerPhone("0911222333").sentimentLabel("POSITIVE")
                    .createdAt(clock.instant().minusSeconds(60)).build();

            when(reviewRepository.count()).thenReturn(2L);
            when(reviewRepository.findAverageRatingStars()).thenReturn(4.5);
            when(reviewRepository.findTop20ByOrderByCreatedAtDesc()).thenReturn(List.of(r1, r2));

            PublicReviewsSummaryResponse summary = reviewService.getPublicReviews();
            assertThat(summary.averageRating()).isEqualTo(4.5);
            assertThat(summary.totalReviews()).isEqualTo(2L);
            assertThat(summary.reviews()).hasSize(2);
            assertThat(summary.reviews().get(0).customerName()).isEqualTo("Thực khách Phố Cổ");
            assertThat(summary.reviews().get(1).customerName()).isEqualTo("Tuấn Anh");

            // Khẳng định ở cấp độ schema DTO: không có bất kỳ trường phone nào bị lộ
            List<String> publicFieldNames = Arrays.stream(PublicReviewItemDto.class.getRecordComponents())
                    .map(RecordComponent::getName)
                    .toList();
            List<String> responseFieldNames = Arrays.stream(ReviewResponse.class.getRecordComponents())
                    .map(RecordComponent::getName)
                    .toList();
            assertThat(publicFieldNames).noneMatch(f -> f.toLowerCase().contains("phone"));
            assertThat(responseFieldNames).noneMatch(f -> f.toLowerCase().contains("phone"));
        }

        @Test
        @DisplayName("M4 False-Positive Guard: Comment 5 sao chứa 'sau 10 phút' hoặc 'thời gian phục vụ nhanh' phải ra POSITIVE, không bắn Red Alert")
        void createReview_normalCommentsWithSauAndThoiGian_mustBePositiveWithoutRedAlert() {
            when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));
            when(reviewRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
            when(billRepository.findTopByOrderIdAndStatusOrderByPaidAtDesc(orderId, "PAID")).thenReturn(Optional.of(paidBill));
            when(reviewRepository.findByOrderId(orderId)).thenReturn(Optional.empty());
            when(reviewRepository.saveAndFlush(any(ReviewEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            ReviewResponse res1 = reviewService.createReview(
                    tableToken,
                    "rev-fp-sau",
                    new CreateReviewRequest(orderId.toString(), 5, 5, 5, "Món ra sau 10 phút nhưng rất ngon", "Lan", null, "rev-fp-sau")
            );
            assertThat(res1.sentimentLabel()).isEqualTo("POSITIVE");
            assertThat(res1.alertTriggered()).isFalse();

            ReviewResponse res2 = reviewService.createReview(
                    tableToken,
                    "rev-fp-thoigian",
                    new CreateReviewRequest(orderId.toString(), 5, 5, 5, "Thời gian phục vụ nhanh, rưới nước mắm rất vừa miệng", "Hùng", null, "rev-fp-thoigian")
            );
            assertThat(res2.sentimentLabel()).isEqualTo("POSITIVE");
            assertThat(res2.alertTriggered()).isFalse();

            verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
        }
    }
}
