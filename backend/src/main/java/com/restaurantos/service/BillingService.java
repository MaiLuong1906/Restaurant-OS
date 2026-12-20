package com.restaurantos.service;

import com.restaurantos.common.enums.Permission;
import com.restaurantos.common.enums.UserRole;
import com.restaurantos.config.VietQrProperties;
import com.restaurantos.dto.BillingDtos.PosVietQrPreviewResponse;
import com.restaurantos.dto.BillingDtos.RequestPaymentRequest;
import com.restaurantos.dto.BillingDtos.RequestPaymentResponse;
import com.restaurantos.dto.BillingDtos.SettleOrderRequest;
import com.restaurantos.dto.BillingDtos.SettleOrderResponse;
import com.restaurantos.dto.TableOrderRealtimeEvent;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.PaymentEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.TableReservationEntity;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.repository.BillRepository;
import com.restaurantos.repository.CashShiftRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.PaymentRepository;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.repository.TableReservationRepository;
import com.restaurantos.security.CustomerTableAuthService;
import com.restaurantos.security.JwtTokenProvider;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Nghiệp vụ Thanh toán khách tại bàn & Thu ngân POS (UC05 - Slice 3):
 * - requestPayment: Khách yêu cầu thanh toán -> không tạo bills (do bills.cashier_id NOT NULL),
 *   chuyển bàn sang BILLING, sinh VietQR động chuẩn NAPAS và thông báo POS + Waiter.
 * - settleOrder: Thu ngân POS xác nhận thu tiền -> ghi DB đúng thứ tự ràng buộc V3
 *   (Bill UNPAID -> Payment COMPLETED -> Bill PAID) thỏa chk_bills_math_balance và
 *   trg_verify_bill_payment_on_paid, đổi order PAID, đóng table_sessions nếu hết đơn mở,
 *   chuyển bàn CLEANING và phát ORDER_PAID tới /topic/table/{tableId}/orders.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BillingService {

    private static final Set<String> ALLOWED_PAYMENT_METHODS = Set.of("VIETQR", "CASH", "POS_CARD");
    private static final List<String> OPEN_ORDER_STATUSES = List.of("PLACED", "CONFIRMED", "SERVED");

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final TableRepository tableRepository;
    private final TableReservationRepository tableReservationRepository;
    private final BillRepository billRepository;
    private final PaymentRepository paymentRepository;
    private final CustomerTableAuthService customerTableAuthService;
    private final JwtTokenProvider jwtTokenProvider;
    private final VietQrProperties vietQrProperties;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    private final ObjectProvider<TableSessionService> tableSessionServiceProvider;
    private final ObjectProvider<CashShiftRepository> cashShiftRepositoryProvider;

    /**
     * GET /api/v1/pos/orders/{orderId}/vietqr?discountAmount=...
     * Tạo mã VietQR động cho quầy thu ngân hiển thị cho khách quét theo số tiền sau chiết khấu.
     */
    @Transactional(readOnly = true)
    public PosVietQrPreviewResponse getPosVietQrPreview(UUID orderId, Long rawDiscountAmount) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng: " + orderId));

        TableEntity table = tableRepository.findById(order.getTableId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy bàn của đơn hàng"));

        long subtotal = resolveCanonicalSubtotal(order);
        long discountAmount = rawDiscountAmount != null ? rawDiscountAmount : 0L;
        if (discountAmount < 0 || discountAmount > subtotal) {
            throw BusinessException.badRequest(
                    "INVALID_DISCOUNT_AMOUNT",
                    "Số tiền giảm giá phải nằm trong khoảng từ 0 đến tổng tạm tính."
            );
        }
        long afterDiscount = subtotal - discountAmount;
        long totalDeposit = resolveActiveSeatedDepositTotal(table.getId());
        long depositApplied = Math.min(totalDeposit, afterDiscount);
        long finalAmount = afterDiscount - depositApplied;
        long depositRefund = Math.max(0L, totalDeposit - afterDiscount);

        String tableNumber = table.getTableNumber() != null ? table.getTableNumber() : "Bàn";
        String orderCode = order.getOrderCode() != null
                ? order.getOrderCode()
                : order.getId().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String transferContent = buildTransferContent(tableNumber, orderCode);

        String bankId = safeTrim(vietQrProperties.getBankId(), "MB");
        String accountNo = safeTrim(vietQrProperties.getAccountNo(), "0000123456789");
        String accountName = safeTrim(vietQrProperties.getAccountName(), "PHO CO RESTAURANT DEMO");

        String vietQrUrl = finalAmount > 0
                ? buildVietQrUrl(bankId, accountNo, accountName, finalAmount, transferContent)
                : null;

        return new PosVietQrPreviewResponse(
                order.getId(),
                orderCode,
                table.getId(),
                tableNumber,
                subtotal,
                discountAmount,
                totalDeposit,
                depositApplied,
                depositRefund,
                finalAmount,
                vietQrUrl,
                bankId,
                accountNo,
                accountName,
                transferContent
        );
    }

    @Autowired(required = false)
    private AdminPromotionService adminPromotionService;

    @Autowired(required = false)
    private com.restaurantos.repository.DishRepository dishRepository;

    @Autowired(required = false)
    private com.restaurantos.repository.RestaurantBranchRepository restaurantBranchRepository;

    @Autowired(required = false)
    private com.restaurantos.repository.OrderTableRepository orderTableRepository;

    /**
     * POST /api/v1/customer/orders/{orderId}/request-payment
     */
    @Transactional
    public RequestPaymentResponse requestPayment(
            UUID orderId,
            String tableToken,
            String headerIdempotencyKey,
            RequestPaymentRequest request
    ) {
        String normalizedKey = resolveIdempotencyKey(
                headerIdempotencyKey,
                request != null ? request.idempotencyKey() : null
        );
        String paymentMethod = normalizePaymentMethod(
                request != null && request.paymentMethod() != null ? request.paymentMethod() : "VIETQR"
        );

        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .or(() -> orderRepository.findById(orderId))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng: " + orderId));

        customerTableAuthService.verifyCanViewOrder(order.getTableId(), tableToken, null);

        String orderStatus = order.getStatus() != null ? order.getStatus().trim().toUpperCase(Locale.ROOT) : "";
        if ("COMPLETED".equals(orderStatus) || "PAID".equals(orderStatus)) {
            throw BusinessException.conflict(
                    "ORDER_ALREADY_PAID",
                    "Đơn hàng này đã được thanh toán hoàn tất."
            );
        }
        if ("CANCELLED".equals(orderStatus)) {
            throw BusinessException.conflict(
                    "ORDER_CANCELLED",
                    "Đơn hàng đã bị hủy, không thể yêu cầu thanh toán."
            );
        }

        TableEntity table = tableRepository.findByIdForUpdate(order.getTableId())
                .or(() -> tableRepository.findById(order.getTableId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bàn của đơn hàng"));

        Instant now = Instant.now();
        long subtotal = resolveCanonicalSubtotal(order);
        if (!Long.valueOf(subtotal).equals(order.getTotalAmount())) {
            order.setTotalAmount(subtotal);
            order.setUpdatedAt(now);
            orderRepository.save(order);
        }

        long discountAmount = 0L;
        long totalDeposit = resolveActiveSeatedDepositTotal(table.getId());
        long afterDiscount = Math.max(0L, subtotal - discountAmount);
        long depositApplied = Math.min(totalDeposit, afterDiscount);
        long depositRefund = Math.max(0L, totalDeposit - afterDiscount);
        long taxAmount = 0L;
        long serviceCharge = 0L;
        long finalAmount = (afterDiscount - depositApplied) + taxAmount + serviceCharge;

        boolean statusChangedToBilling = false;
        if (!"BILLING".equalsIgnoreCase(table.getStatus())) {
            table.setStatus("BILLING");
            table.setUpdatedAt(now);
            tableRepository.save(table);
            statusChangedToBilling = true;
        }

        String tableNumber = table.getTableNumber() != null ? table.getTableNumber() : "Bàn";
        String orderCode = order.getOrderCode() != null ? order.getOrderCode() : order.getId().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String transferContent = buildTransferContent(tableNumber, orderCode);

        // Ưu tiên đọc cấu hình VietQR từ hồ sơ chi nhánh đang hoạt động (UC_OWN_01), fallback về application properties
        com.restaurantos.entity.RestaurantBranchEntity primaryBranch = restaurantBranchRepository != null
                ? restaurantBranchRepository.findFirstByIsActiveTrueOrderByCreatedAtAsc().orElse(null)
                : null;
        String bankId = safeTrim(
                primaryBranch != null && primaryBranch.getVietqrBankId() != null
                        ? primaryBranch.getVietqrBankId() : vietQrProperties.getBankId(),
                "MB");
        String accountNo = safeTrim(
                primaryBranch != null && primaryBranch.getVietqrAccountNo() != null
                        ? primaryBranch.getVietqrAccountNo() : vietQrProperties.getAccountNo(),
                "0000123456789");
        String accountName = safeTrim(
                primaryBranch != null && primaryBranch.getVietqrAccountName() != null
                        ? primaryBranch.getVietqrAccountName() : vietQrProperties.getAccountName(),
                "PHO CO RESTAURANT DEMO");

        String vietQrUrl = ("VIETQR".equals(paymentMethod) && finalAmount > 0)
                ? buildVietQrUrl(bankId, accountNo, accountName, finalAmount, transferContent)
                : null;

        // Broadcast realtime tới POS và Waiter sau khi commit
        Map<String, Object> posPayload = new LinkedHashMap<>();
        posPayload.put("eventType", "CUSTOMER_REQUEST_PAYMENT");
        posPayload.put("type", statusChangedToBilling ? "TABLE_STATUS_CHANGED" : "CUSTOMER_REQUEST_PAYMENT");
        posPayload.put("tableId", table.getId());
        posPayload.put("tableNumber", tableNumber);
        posPayload.put("orderId", order.getId());
        posPayload.put("orderCode", orderCode);
        posPayload.put("status", "BILLING");
        posPayload.put("tableStatus", "BILLING");
        posPayload.put("paymentMethod", paymentMethod);
        posPayload.put("finalAmount", finalAmount);
        posPayload.put("idempotencyKey", normalizedKey);
        posPayload.put("timestamp", now);
        publishRealtimeEventAfterCommit(TableService.POS_TABLES_TOPIC, posPayload);

        Map<String, Object> waiterPayload = new LinkedHashMap<>();
        waiterPayload.put("action", "CUSTOMER_REQUEST_PAYMENT");
        waiterPayload.put("type", "CUSTOMER_REQUEST_PAYMENT");
        waiterPayload.put("tableId", table.getId().toString());
        waiterPayload.put("tableNumber", tableNumber);
        waiterPayload.put("orderId", order.getId().toString());
        waiterPayload.put("orderCode", orderCode);
        waiterPayload.put("paymentMethod", paymentMethod);
        waiterPayload.put("finalAmount", finalAmount);
        waiterPayload.put("message", tableNumber + " yêu cầu thanh toán (" + paymentMethod + ") - " + finalAmount + " VND");
        waiterPayload.put("timestamp", now.toString());
        publishRealtimeEventAfterCommit(CustomerSupportService.WAITER_ALERTS_TOPIC, waiterPayload);

        return new RequestPaymentResponse(
                order.getId(),
                orderCode,
                table.getId(),
                tableNumber,
                "BILLING",
                paymentMethod,
                subtotal,
                discountAmount,
                totalDeposit,
                depositApplied,
                depositRefund,
                taxAmount,
                serviceCharge,
                finalAmount,
                vietQrUrl,
                bankId,
                accountNo,
                accountName,
                transferContent,
                "Đã gửi yêu cầu thanh toán tới quầy Thu ngân."
        );
    }

    /**
     * POST /api/v1/pos/orders/{orderId}/settle
     */
    @Transactional
    public SettleOrderResponse settleOrder(
            UUID orderId,
            UUID cashierId,
            UserRole cashierRole,
            String headerIdempotencyKey,
            SettleOrderRequest request
    ) {
        return settleOrderInternal(orderId, cashierId, cashierRole, headerIdempotencyKey, request, false);
    }

    /**
     * Chốt thanh toán tự động từ Bank Webhook (SePay VietQR) khi tiền đã thực sự vào tài khoản.
     * Bỏ qua bước chặn món WAITING để khách có thể chuyển khoản thanh toán trước/trong lúc bếp đang nấu.
     */
    @Transactional
    public SettleOrderResponse settleOrderFromBankWebhook(
            UUID orderId,
            UUID systemCashierId,
            String idempotencyKey,
            String transactionCode
    ) {
        SettleOrderRequest req = new SettleOrderRequest(
                "VIETQR",
                0L,
                null,
                null,
                transactionCode,
                idempotencyKey
        );
        return settleOrderInternal(orderId, systemCashierId, UserRole.OWNER, idempotencyKey, req, true);
    }

    private SettleOrderResponse settleOrderInternal(
            UUID orderId,
            UUID cashierId,
            UserRole cashierRole,
            String headerIdempotencyKey,
            SettleOrderRequest request,
            boolean skipWaitingItemsCheck
    ) {
        if (cashierId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Yêu cầu tài khoản Thu ngân hợp lệ để chốt hóa đơn.");
        }

        String normalizedKey = resolveIdempotencyKey(
                headerIdempotencyKey,
                request != null ? request.idempotencyKey() : null
        );
        String paymentMethod = normalizePaymentMethod(
                request != null ? request.paymentMethod() : null
        );

        // 1. Idempotency replay check trước khi ghi DB
        var existingPaymentOpt = paymentRepository.findByIdempotencyKey(normalizedKey);
        if (existingPaymentOpt.isPresent()) {
            return buildReplaySettleResponse(orderId, existingPaymentOpt.get());
        }

        // Shift Guard: Chặn cứng thanh toán TIỀN MẶT nếu chưa có ca thu ngân nào đang OPEN
        if ("CASH".equals(paymentMethod) && cashShiftRepositoryProvider != null) {
            CashShiftRepository cashShiftRepo = cashShiftRepositoryProvider.getIfAvailable();
            if (cashShiftRepo != null
                    && cashShiftRepo.findFirstByStatusOrderByStartTimeDesc("OPEN").isEmpty()) {
                throw BusinessException.conflict(
                        "SHIFT_NOT_OPEN",
                        "Chưa có ca thu ngân nào đang mở. Vui lòng mở ca & niêm phong quỹ đầu ca trước khi thu tiền mặt."
                );
            }
        }

        // 2. Khóa bi quan Order & Table để chống chốt bill trùng đồng thời
        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .or(() -> orderRepository.findById(orderId))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng: " + orderId));

        // Kiểm tra lại idempotency sau khi giữ khóa order
        var existingAfterLock = paymentRepository.findByIdempotencyKey(normalizedKey);
        if (existingAfterLock.isPresent()) {
            return buildReplaySettleResponse(orderId, existingAfterLock.get());
        }

        if ("COMPLETED".equalsIgnoreCase(order.getStatus()) || "PAID".equalsIgnoreCase(order.getStatus())) {
            throw BusinessException.conflict(
                    "ORDER_ALREADY_PAID",
                    "Đơn hàng này đã được thanh toán hoàn tất trước đó."
            );
        }
        if ("CANCELLED".equalsIgnoreCase(order.getStatus())) {
            throw BusinessException.conflict(
                    "ORDER_CANCELLED",
                    "Đơn hàng đã bị hủy, không thể chốt thanh toán."
            );
        }

        TableEntity table = tableRepository.findByIdForUpdate(order.getTableId())
                .or(() -> tableRepository.findById(order.getTableId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bàn của đơn hàng"));

        // M1: Tự động khấu trừ tiền cọc đặt bàn (nếu bàn đang SEATED có cọc > 0) và tính phần cọc thừa hoàn lại khách
        List<TableReservationEntity> seatedWithDeposits =
                tableReservationRepository.findActiveSeatedWithDepositByTableId(table.getId());
        long totalDeposit = seatedWithDeposits != null
                ? seatedWithDeposits.stream()
                        .mapToLong(r -> r.getDepositAmount() != null ? r.getDepositAmount() : 0L)
                        .sum()
                : 0L;

        // M2: Chặn settle 409 nếu đơn vẫn còn món WAITING (chưa chế biến xong / chưa phục vụ)
        List<OrderItemEntity> orderItems = orderItemRepository.findByOrderId(order.getId());
        if (!skipWaitingItemsCheck) {
            long waitingCount = orderItems != null
                    ? orderItems.stream().filter(i -> "WAITING".equalsIgnoreCase(i.getStatus())).count()
                    : 0L;
            if (waitingCount > 0) {
                throw BusinessException.conflict(
                        "ORDER_HAS_WAITING_ITEMS",
                        "Đơn hàng vẫn còn " + waitingCount
                                + " món đang chờ bếp chế biến (WAITING). Vui lòng hoàn tất hoặc từ chối món trước khi thanh toán."
                );
            }
        }

        Instant now = Instant.now();

        // 3. Công thức tiền tệ nguyên VND khớp tuyệt đối chk_bills_math_balance (V3)
        long subtotal = computeSubtotalFromItems(order, orderItems);
        long discountAmount = (request != null && request.discountAmount() != null) ? request.discountAmount() : 0L;
        String discountReason = request != null ? trimToNull(request.discountReason()) : null;
        boolean promotionApplied = false;

        // Tích hợp trực tiếp chiến dịch Khuyến mãi / Happy Hour (UC_OWN_08) vào giao dịch thanh toán POS
        if (request != null && request.promotionId() != null) {
            if (adminPromotionService == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Dịch vụ khuyến mãi hiện chưa sẵn sàng.");
            }
            List<String> orderCategories = List.of();
            if (dishRepository != null && orderItems != null && !orderItems.isEmpty()) {
                Set<UUID> dishIds = orderItems.stream()
                        .filter(i -> !"REJECTED".equalsIgnoreCase(i.getStatus()) && i.getDishId() != null)
                        .map(OrderItemEntity::getDishId)
                        .collect(java.util.stream.Collectors.toSet());
                if (!dishIds.isEmpty()) {
                    orderCategories = dishRepository.findAllById(dishIds).stream()
                            .map(com.restaurantos.entity.DishEntity::getCategory)
                            .filter(c -> c != null && !c.isBlank())
                            .distinct()
                            .toList();
                }
            }
            String rawPromoKey = "SETTLE-PROMO-" + normalizedKey;
            String promoIdemKey = rawPromoKey.length() <= 100
                    ? rawPromoKey
                    : "SETTLE-PROMO-" + UUID.nameUUIDFromBytes(
                            normalizedKey.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var promoRes = adminPromotionService.consumePromotion(
                    request.promotionId(),
                    subtotal,
                    orderCategories,
                    order.getId(),
                    promoIdemKey
            );
            discountAmount = promoRes.discountAmountVnd() != null ? promoRes.discountAmountVnd() : 0L;
            discountReason = "Khuyến mãi " + promoRes.promotionCode()
                    + (promoRes.promotionName() != null ? " - " + promoRes.promotionName() : "");
            promotionApplied = true;
        }

        if (discountAmount < 0 || discountAmount > subtotal) {
            throw BusinessException.badRequest(
                    "INVALID_DISCOUNT_AMOUNT",
                    "Số tiền giảm giá phải nằm trong khoảng từ 0 đến " + subtotal + " VND."
            );
        }

        // M3: Kiểm tra trần giảm giá theo Role (OWNER 100% / MANAGER 20% / CASHIER 5%) & bắt buộc PIN duyệt khi vượt trần
        // (Chiết khấu từ chiến dịch khuyến mãi do Chủ quán kích hoạt sẵn được miễn duyệt PIN thủ công)
        UUID approvedDiscountBy = null;
        if (!promotionApplied && discountAmount > 0 && subtotal > 0) {
            int discountPercent = (int) Math.ceil((discountAmount * 100.0) / subtotal);
            UserRole effectiveRole = cashierRole != null ? cashierRole : UserRole.CASHIER;
            int roleCeiling = effectiveRole.getDefaultDiscountCeiling();
            if (discountPercent > roleCeiling) {
                String approvalToken = request != null ? trimToNull(request.managerApprovalToken()) : null;
                if (approvalToken == null) {
                    throw new BusinessException(
                            HttpStatus.FORBIDDEN,
                            "DISCOUNT_APPROVAL_REQUIRED",
                            "Mức giảm giá " + discountPercent + "% vượt trần cho phép (" + roleCeiling
                                    + "%) của " + effectiveRole.getDisplayName()
                                    + ". Bắt buộc có mã PIN phê duyệt từ Quản lý/Chủ quán."
                    );
                }
                try {
                    approvedDiscountBy = jwtTokenProvider.validateManagerApprovalToken(
                            approvalToken,
                            Permission.POS_DISCOUNT_OVERRIDE_APPROVE,
                            discountPercent
                    );
                } catch (JwtException | IllegalArgumentException ex) {
                    throw new BusinessException(
                            HttpStatus.FORBIDDEN,
                            "INVALID_APPROVAL_TOKEN",
                            "Mã phê duyệt giảm giá vượt trần không hợp lệ hoặc đã hết hạn: " + ex.getMessage()
                    );
                }
            }
        }

        long taxAmount = 0L;
        long serviceCharge = 0L;
        long afterDiscount = Math.max(0L, subtotal - discountAmount);
        long depositApplied = Math.min(totalDeposit, afterDiscount);
        long depositRefund = Math.max(0L, totalDeposit - afterDiscount);
        long effectiveBillDiscount = discountAmount + depositApplied;
        long finalAmount = (subtotal - effectiveBillDiscount) + taxAmount + serviceCharge;

        long tenderedAmount;
        long changeAmount;
        if ("CASH".equals(paymentMethod) && request != null && request.tenderedAmount() != null) {
            if (request.tenderedAmount() < finalAmount) {
                throw BusinessException.badRequest(
                        "INSUFFICIENT_TENDERED_AMOUNT",
                        "Tiền khách đưa (" + request.tenderedAmount() + " VND) nhỏ hơn tổng cần thanh toán (" + finalAmount + " VND)."
                );
            }
            tenderedAmount = request.tenderedAmount();
            changeAmount = tenderedAmount - finalAmount;
        } else {
            tenderedAmount = finalAmount;
            changeAmount = 0L;
        }

        String billCode = generateBillCode(now);
        String orderCode = order.getOrderCode() != null ? order.getOrderCode() : order.getId().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String tableNumber = table.getTableNumber() != null ? table.getTableNumber() : "Bàn";

        String effectiveDiscountReason = discountReason;
        if (depositApplied > 0 || depositRefund > 0) {
            String depositNote = "Khấu trừ cọc đặt bàn: " + depositApplied + " VND"
                    + (depositRefund > 0 ? " (hoàn cọc thừa: " + depositRefund + " VND)" : "");
            effectiveDiscountReason = discountReason != null
                    ? discountReason + " | " + depositNote
                    : depositNote;
        }

        // 4. Thứ tự ghi DB bắt buộc theo V3 (chk_bills_math_balance + trg_verify_bill_payment_on_paid):
        //    (1) Insert Bill(UNPAID) -> saveAndFlush
        //    (2) Insert Payment(COMPLETED, amount = finalAmount) -> saveAndFlush
        //    (3) Update Bill(PAID, paidAt = now) -> saveAndFlush
        BillEntity bill;
        PaymentEntity payment;
        try {
            bill = BillEntity.builder()
                    .id(UUID.randomUUID())
                    .orderId(order.getId())
                    .billCode(billCode)
                    .subtotal(subtotal)
                    .discountAmount(effectiveBillDiscount)
                    .discountReason(effectiveDiscountReason)
                    .taxAmount(taxAmount)
                    .serviceCharge(serviceCharge)
                    .finalAmount(finalAmount)
                    .status("UNPAID")
                    .cashierId(cashierId)
                    .approvedDiscountBy(approvedDiscountBy)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
            bill = billRepository.saveAndFlush(bill);

            payment = PaymentEntity.builder()
                    .id(UUID.randomUUID())
                    .billId(bill.getId())
                    .paymentMethod(paymentMethod)
                    .amount(finalAmount)
                    .tenderedAmount(tenderedAmount)
                    .changeAmount(changeAmount)
                    .idempotencyKey(normalizedKey)
                    .transactionCode(request != null ? trimToNull(request.transactionCode()) : null)
                    .status("COMPLETED")
                    .createdAt(now)
                    .build();
            payment = paymentRepository.saveAndFlush(payment);

            bill.setStatus("PAID");
            bill.setPaidAt(now);
            bill.setUpdatedAt(now);
            bill = billRepository.saveAndFlush(bill);
        } catch (DataIntegrityViolationException ex) {
            log.warn("Xung đột ràng buộc duy nhất khi chốt bill cho đơn {} (idempotencyKey={}): {}",
                    orderId, normalizedKey, ex.getMessage());
            throw BusinessException.conflict(
                    "SETTLEMENT_IDEMPOTENCY_CONFLICT",
                    "Giao dịch thanh toán đang được xử lý hoặc idempotencyKey đã được sử dụng."
            );
        }

        // Thu thập toàn bộ các bàn trong nhóm gộp TRƯỚC khi đóng order (tránh trigger fn_sync_order_tables_on_close tắt is_active)
        Set<UUID> groupTableIds = new java.util.LinkedHashSet<>();
        groupTableIds.add(table.getId());
        if (orderTableRepository != null) {
            for (com.restaurantos.entity.OrderTableEntity link : orderTableRepository.findByOrderIdAndIsActiveTrue(order.getId())) {
                if (link.getTableId() != null) {
                    groupTableIds.add(link.getTableId());
                }
            }
        }

        // 5. Cập nhật Order COMPLETED (khớp chk_orders_status V3) + closedAt & chốt tiền cọc đã khấu trừ
        order.setStatus("COMPLETED");
        order.setClosedAt(now);
        order.setTotalAmount(finalAmount);
        order.setUpdatedAt(now);
        orderRepository.save(order);

        if (seatedWithDeposits != null && !seatedWithDeposits.isEmpty()) {
            for (TableReservationEntity res : seatedWithDeposits) {
                long origDeposit = res.getDepositAmount() != null ? res.getDepositAmount() : 0L;
                res.setDepositAmount(0L);
                String settlementNote = "[Đã khấu trừ cọc " + origDeposit + " VND vào bill " + billCode
                        + (depositRefund > 0 ? ", hoàn cọc thừa " + depositRefund + " VND" : "") + "]";
                String existingNotes = res.getNotes();
                res.setNotes(existingNotes != null && !existingNotes.isBlank()
                        ? existingNotes + " " + settlementNote
                        : settlementNote);
                res.setUpdatedAt(now);
            }
            tableReservationRepository.saveAll(seatedWithDeposits);
        }

        // 6. Chỉ đóng table_sessions và chuyển bàn sang CLEANING khi bàn không còn đơn mở nào khác
        List<OrderEntity> remainingOpenOrders = orderRepository
                .findByTableIdAndStatusIn(table.getId(), OPEN_ORDER_STATUSES).stream()
                .filter(o -> !order.getId().equals(o.getId()))
                .toList();

        if (remainingOpenOrders.isEmpty()) {
            TableSessionService sessionService = tableSessionServiceProvider != null
                    ? tableSessionServiceProvider.getIfAvailable()
                    : null;
            if (sessionService != null) {
                for (UUID groupTableId : groupTableIds) {
                    sessionService.closeSession(groupTableId);
                }
            }
            table.setStatus("CLEANING");
            table.setUpdatedAt(now);
            tableRepository.save(table);
        }

        // 7. Broadcast ORDER_PAID tới toàn bộ các bàn trong nhóm gộp (bàn chính + bàn phụ) và POS sau khi commit
        for (UUID groupTableId : groupTableIds) {
            TableOrderRealtimeEvent paidEvent = TableOrderRealtimeEvent.orderPaid(
                    groupTableId,
                    order.getId(),
                    orderCode,
                    bill.getBillCode(),
                    finalAmount,
                    paymentMethod,
                    now
            );
            publishRealtimeEventAfterCommit(TableOrderRealtimeEvent.topicForTable(groupTableId), paidEvent);
        }

        Map<String, Object> posPaidPayload = new LinkedHashMap<>();
        posPaidPayload.put("eventType", "ORDER_PAID");
        posPaidPayload.put("type", "ORDER_PAID");
        posPaidPayload.put("tableId", table.getId());
        posPaidPayload.put("tableNumber", tableNumber);
        posPaidPayload.put("orderId", order.getId());
        posPaidPayload.put("orderCode", orderCode);
        posPaidPayload.put("billId", bill.getId());
        posPaidPayload.put("billCode", bill.getBillCode());
        posPaidPayload.put("finalAmount", finalAmount);
        posPaidPayload.put("paymentMethod", paymentMethod);
        posPaidPayload.put("status", table.getStatus());
        posPaidPayload.put("tableStatus", table.getStatus());
        posPaidPayload.put("timestamp", now);
        publishRealtimeEventAfterCommit(TableService.POS_TABLES_TOPIC, posPaidPayload);
        publishRealtimeEventAfterCommit(PosShiftService.MANAGER_SHIFTS_TOPIC, Map.of(
                "eventType", "BILL_SETTLED",
                "billId", bill.getId(),
                "paymentMethod", paymentMethod,
                "finalAmount", finalAmount,
                "timestamp", now
        ));

        String settleMessage = depositRefund > 0
                ? "Đã xác nhận thanh toán. Hoàn lại tiền cọc thừa cho khách: " + depositRefund + " VND."
                : "Xác nhận thanh toán hoàn tất.";

        return new SettleOrderResponse(
                bill.getId(),
                bill.getBillCode(),
                payment.getId(),
                order.getId(),
                orderCode,
                table.getId(),
                tableNumber,
                table.getStatus(),
                paymentMethod,
                bill.getSubtotal(),
                discountAmount,
                totalDeposit,
                depositApplied,
                depositRefund,
                bill.getTaxAmount(),
                bill.getServiceCharge(),
                bill.getFinalAmount(),
                payment.getTenderedAmount(),
                payment.getChangeAmount(),
                bill.getPaidAt(),
                settleMessage
        );
    }

    private long resolveActiveSeatedDepositTotal(UUID tableId) {
        List<TableReservationEntity> seatedWithDeposits =
                tableReservationRepository.findActiveSeatedWithDepositByTableId(tableId);
        if (seatedWithDeposits == null || seatedWithDeposits.isEmpty()) {
            return 0L;
        }
        return seatedWithDeposits.stream()
                .mapToLong(r -> r.getDepositAmount() != null ? r.getDepositAmount() : 0L)
                .sum();
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private SettleOrderResponse buildReplaySettleResponse(UUID requestedOrderId, PaymentEntity existingPayment) {
        BillEntity existingBill = billRepository.findById(existingPayment.getBillId())
                .orElseThrow(() -> BusinessException.conflict(
                        "IDEMPOTENCY_KEY_REUSED",
                        "Idempotency key này đã được sử dụng cho một giao dịch thanh toán khác."
                ));
        if (!requestedOrderId.equals(existingBill.getOrderId())) {
            throw BusinessException.conflict(
                    "IDEMPOTENCY_KEY_REUSED",
                    "Idempotency key này đã được sử dụng cho một đơn hàng khác."
            );
        }
        OrderEntity order = orderRepository.findById(existingBill.getOrderId()).orElse(null);
        TableEntity table = order != null ? tableRepository.findById(order.getTableId()).orElse(null) : null;
        return new SettleOrderResponse(
                existingBill.getId(),
                existingBill.getBillCode(),
                existingPayment.getId(),
                existingBill.getOrderId(),
                order != null ? order.getOrderCode() : null,
                table != null ? table.getId() : (order != null ? order.getTableId() : null),
                table != null ? table.getTableNumber() : "Bàn",
                table != null ? table.getStatus() : "CLEANING",
                existingPayment.getPaymentMethod(),
                existingBill.getSubtotal(),
                existingBill.getDiscountAmount(),
                existingBill.getTaxAmount(),
                existingBill.getServiceCharge(),
                existingBill.getFinalAmount(),
                existingPayment.getTenderedAmount(),
                existingPayment.getChangeAmount(),
                existingBill.getPaidAt(),
                "Giao dịch thanh toán đã được xác nhận trước đó."
        );
    }

    private long resolveCanonicalSubtotal(OrderEntity order) {
        return computeSubtotalFromItems(order, orderItemRepository.findByOrderId(order.getId()));
    }

    private long computeSubtotalFromItems(OrderEntity order, List<OrderItemEntity> items) {
        if (items == null || items.isEmpty()) {
            return order.getTotalAmount() != null ? Math.max(0L, order.getTotalAmount()) : 0L;
        }
        return items.stream()
                .filter(i -> !"REJECTED".equalsIgnoreCase(i.getStatus()))
                .mapToLong(i -> (i.getUnitPrice() != null ? i.getUnitPrice() : 0L)
                        * (i.getQuantity() != null ? i.getQuantity() : 0))
                .sum();
    }

    private String normalizePaymentMethod(String rawMethod) {
        if (rawMethod == null || rawMethod.isBlank()) {
            throw BusinessException.badRequest(
                    "INVALID_PAYMENT_METHOD",
                    "Bắt buộc chọn phương thức thanh toán hợp lệ (VIETQR, CASH hoặc POS_CARD)."
            );
        }
        String normalized = rawMethod.trim().toUpperCase(Locale.ROOT);
        if ("POS".equals(normalized) || "CARD".equals(normalized)) {
            normalized = "POS_CARD";
        }
        if (!ALLOWED_PAYMENT_METHODS.contains(normalized)) {
            throw BusinessException.badRequest(
                    "INVALID_PAYMENT_METHOD",
                    "Phương thức thanh toán không hợp lệ: " + rawMethod + ". Hỗ trợ: VIETQR, CASH, POS_CARD."
            );
        }
        return normalized;
    }

    private String resolveIdempotencyKey(String headerKey, String bodyKey) {
        String h = headerKey != null && !headerKey.isBlank() ? headerKey.trim() : null;
        String b = bodyKey != null && !bodyKey.isBlank() ? bodyKey.trim() : null;
        if (h == null && b == null) {
            throw BusinessException.badRequest(
                    "MISSING_IDEMPOTENCY_KEY",
                    "Bắt buộc cung cấp UUID idempotencyKey khi thực hiện thao tác thanh toán."
            );
        }
        if (h != null && b != null && !h.equals(b)) {
            throw BusinessException.badRequest(
                    "IDEMPOTENCY_KEY_MISMATCH",
                    "X-Idempotency-Key trên header không khớp với idempotencyKey trong body."
            );
        }
        String resolved = h != null ? h : b;
        if (resolved.length() > 100) {
            throw BusinessException.badRequest(
                    "INVALID_IDEMPOTENCY_KEY",
                    "idempotencyKey không vượt quá 100 ký tự."
            );
        }
        return resolved;
    }

    private String buildTransferContent(String tableNumber, String orderCode) {
        String asciiTable = stripDiacritics(tableNumber)
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]", "");
        if (asciiTable.isBlank()) {
            asciiTable = "BAN";
        }
        String asciiOrder = stripDiacritics(orderCode)
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9-]", "");
        String combined = (asciiTable + " " + asciiOrder).trim();
        return combined.length() > 50 ? combined.substring(0, 50) : combined;
    }

    private String buildVietQrUrl(
            String bankId,
            String accountNo,
            String accountName,
            long amountVnd,
            String transferContent
    ) {
        String encodedInfo = urlEncodeQueryValue(transferContent);
        String encodedName = urlEncodeQueryValue(accountName);
        return "https://img.vietqr.io/image/" + bankId + "-" + accountNo
                + "-compact2.png?amount=" + amountVnd
                + "&addInfo=" + encodedInfo
                + "&accountName=" + encodedName;
    }

    private String urlEncodeQueryValue(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private String stripDiacritics(String input) {
        if (input == null) {
            return "";
        }
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D');
        return normalized;
    }

    private String generateBillCode(Instant now) {
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);
        return "BILL-" + now.toEpochMilli() + "-" + suffix;
    }

    private String safeTrim(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value.trim() : fallback;
    }

    private String trimToNull(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : null;
    }

    private void publishRealtimeEventAfterCommit(String topic, Object payload) {
        SimpMessagingTemplate template = messagingTemplateProvider != null
                ? messagingTemplateProvider.getIfAvailable()
                : null;
        if (template == null) {
            return;
        }
        Runnable sendAction = () -> {
            try {
                template.convertAndSend(topic, payload);
            } catch (Exception ex) {
                log.warn("Không thể gửi STOMP event tới {}: {}", topic, ex.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendAction.run();
                }
            });
        } else {
            sendAction.run();
        }
    }
}
