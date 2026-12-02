package com.restaurantos.service;

import com.restaurantos.common.enums.Permission;
import com.restaurantos.common.enums.UserRole;
import com.restaurantos.dto.pos.PosSettlementDtos;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.BillItemEntity;
import com.restaurantos.entity.CashShiftEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.OrderTableEntity;
import com.restaurantos.entity.PaymentEntity;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Thanh toán & Quyết toán tại quầy (UC_CASH_04: Process Counter Settlement & Payment).
 * - Khóa bi quan (SELECT ... FOR UPDATE) bàn, đơn hàng và ca thu ngân để chống double-settle & lost-update (MF-4, SF-1).
 * - Idempotency qua payments.idempotency_key kèm xác thực đúng bàn yêu cầu (MF-4, SF-3).
 * - Tuân thủ công thức số học bảng bills (V3 chk_bills_math_balance) & trigger trg_verify_bill_payment_on_paid:
 *   taxable = subtotal - discountAmount
 *   taxAmount = Math.round(taxable * 0.08) (VAT 8% tính SAU chiết khấu)
 *   finalAmount = taxable + taxAmount + serviceCharge
 *   amountPaid = Math.max(0, finalAmount - depositDeducted)
 *   Khi depositDeducted > 0: ghi thêm dòng PaymentEntity method=DEPOSIT để SUM(payments.amount) == bills.final_amount (MF-1).
 * - Enforce trần chiết khấu theo Role trên Backend & xác thực managerApprovalToken khi vượt trần (MF-2).
 * - Yêu cầu mọi món hợp lệ phải ở trạng thái SERVED trước khi quyết toán (MF-5).
 * - Đánh dấu deposit_applied_bill_id lên table_reservations đã khấu trừ để chống trừ cọc 2 lần (MF-6).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PosSettlementService {

    public static final String POS_TABLES_TOPIC = "/topic/pos/tables";
    private static final List<String> ACTIVE_ORDER_STATUSES = List.of("PLACED", "CONFIRMED", "SERVED");
    private static final double DEFAULT_VAT_RATE = 0.08;
    private static final DateTimeFormatter BILL_CODE_TS_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private final TableRepository tableRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderTableRepository orderTableRepository;
    private final BillRepository billRepository;
    private final BillItemRepository billItemRepository;
    private final PaymentRepository paymentRepository;
    private final CashShiftRepository cashShiftRepository;
    private final TableReservationRepository tableReservationRepository;
    private final UserRepository userRepository;
    private final JwtTokenProvider jwtTokenProvider;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    private record AppliedDepositResult(long depositDeducted, List<TableReservationEntity> appliedReservations) {}

    @Transactional
    public PosSettlementDtos.SettlementResponse settleTable(
            UUID requestedTableId,
            PosSettlementDtos.SettleTableRequest request,
            String headerIdempotencyKey,
            UUID authenticatedCashierId
    ) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu quyết toán không được để trống.");
        }

        // SF-2: Fail-closed nếu không xác định được thu ngân đăng nhập
        UserEntity cashier = resolveAuthenticatedCashier(authenticatedCashierId);

        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        if (idempotencyKey == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khóa chống trùng lặp (idempotencyKey) không được để trống.");
        }

        // 1. Idempotency replay check nhanh trước khi lấy khóa (SF-3: xác thực khớp bàn)
        Optional<PaymentEntity> preLockPayment = paymentRepository.findByIdempotencyKey(idempotencyKey);
        if (preLockPayment.isPresent()) {
            return rebuildSettlementResponseFromPayment(preLockPayment.get(), requestedTableId);
        }

        // MF-3: Chỉ chấp nhận phương thức thanh toán hợp lệ (CASH, VIETQR, CARD/POS_CARD)
        String normalizedMethod = normalizePaymentMethod(request.method());

        // 2. Xác định nhóm bàn cần khóa & khóa bi quan theo thứ tự UUID tăng dần (MF-4)
        List<OrderTableEntity> groupLinks = new ArrayList<>();
        Set<UUID> groupTableIds = new LinkedHashSet<>();
        UUID masterTableId = requestedTableId;

        Optional<OrderTableEntity> activeLink = orderTableRepository.findByTableIdAndIsActiveTrue(requestedTableId);
        if (activeLink.isPresent()) {
            groupLinks = orderTableRepository.findByOrderIdAndIsActiveTrue(activeLink.get().getOrderId());
            if (!groupLinks.isEmpty()) {
                OrderTableEntity primaryLink = groupLinks.stream()
                        .filter(ot -> Boolean.TRUE.equals(ot.getIsPrimary()))
                        .findFirst()
                        .orElse(activeLink.get());
                masterTableId = primaryLink.getTableId();
                groupTableIds.add(masterTableId);
                for (OrderTableEntity link : groupLinks) {
                    if (link.getTableId() != null) {
                        groupTableIds.add(link.getTableId());
                    }
                }
            }
        }
        groupTableIds.add(requestedTableId);

        List<UUID> sortedLockIds = groupTableIds.stream().sorted().toList();
        Map<UUID, TableEntity> lockedTablesById = tableRepository.findAllByIdInOrderByIdAscForUpdate(sortedLockIds)
                .stream()
                .collect(Collectors.toMap(TableEntity::getId, t -> t, (a, b) -> a));

        TableEntity requestedTable = lockedTablesById.get(requestedTableId);
        if (requestedTable == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "Không tìm thấy bàn: " + requestedTableId);
        }

        // Kiểm tra lại Idempotency SAU khi đã giữ khóa bàn để chống race 2 request cùng key (MF-4)
        Optional<PaymentEntity> postLockPayment = paymentRepository.findByIdempotencyKey(idempotencyKey);
        if (postLockPayment.isPresent()) {
            return rebuildSettlementResponseFromPayment(postLockPayment.get(), requestedTableId);
        }

        String requestedStatus = requestedTable.getStatus() != null
                ? requestedTable.getStatus().toUpperCase(Locale.ROOT)
                : "VACANT";
        if ("VACANT".equals(requestedStatus) || "CLEANING".equals(requestedStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Bàn " + requestedTable.getTableNumber() + " đang ở trạng thái " + requestedStatus + ", không thể quyết toán.");
        }

        TableEntity masterTable = lockedTablesById.getOrDefault(masterTableId, requestedTable);

        // 3. Gom & khóa toàn bộ đơn hàng đang mở (active orders) của cả nhóm bàn
        List<OrderEntity> activeOrders = new ArrayList<>();
        for (UUID tid : groupTableIds) {
            activeOrders.addAll(orderRepository.findByTableIdAndStatusIn(tid, ACTIVE_ORDER_STATUSES));
        }

        Map<UUID, OrderEntity> uniqueOrderMap = new LinkedHashMap<>();
        activeOrders.stream()
                .sorted(Comparator
                        .comparing(OrderEntity::getOpenedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(OrderEntity::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .forEach(ord -> uniqueOrderMap.putIfAbsent(ord.getId(), ord));

        List<OrderEntity> distinctActiveOrders = new ArrayList<>();
        for (OrderEntity ord : uniqueOrderMap.values()) {
            distinctActiveOrders.add(orderRepository.findByIdForUpdate(ord.getId()).orElse(ord));
        }

        if (distinctActiveOrders.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Bàn " + masterTable.getTableNumber() + " hiện chưa có đơn hàng đang mở để thanh toán.");
        }

        UUID resolvedMasterId = masterTable.getId();
        OrderEntity primaryOrder = distinctActiveOrders.stream()
                .filter(o -> resolvedMasterId.equals(o.getTableId()))
                .findFirst()
                .orElse(distinctActiveOrders.get(0));

        List<UUID> activeOrderIds = distinctActiveOrders.stream().map(OrderEntity::getId).toList();
        List<OrderItemEntity> allOrderItems = orderItemRepository.findByOrderIdIn(activeOrderIds);
        List<OrderItemEntity> billableItems = allOrderItems.stream()
                .filter(it -> !"REJECTED".equalsIgnoreCase(it.getStatus()))
                .toList();

        if (billableItems.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Bàn " + masterTable.getTableNumber() + " không có món hợp lệ nào để quyết toán (tất cả món đã bị hủy).");
        }

        // MF-5: Bắt buộc mọi món hợp lệ phải đã phục vụ (SERVED) trước khi thu tiền
        List<OrderItemEntity> unservedItems = billableItems.stream()
                .filter(it -> !"SERVED".equalsIgnoreCase(it.getStatus()))
                .toList();
        if (!unservedItems.isEmpty()) {
            String sampleNames = unservedItems.stream()
                    .map(OrderItemEntity::getDishNameSnapshot)
                    .filter(n -> n != null && !n.isBlank())
                    .distinct()
                    .limit(3)
                    .collect(Collectors.joining(", "));
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Không thể quyết toán khi vẫn còn " + unservedItems.size()
                            + " món chưa phục vụ xong (" + sampleNames
                            + "). Vui lòng xác nhận giao món (SERVED) hoặc hủy món trước khi thanh toán.");
        }

        // 4. Tính toán số nguyên VND chuẩn Thông tư 219/2013/TT-BTC & V3 chk_bills_math_balance
        Map<UUID, Long> subtotalByOrderId = new HashMap<>();
        long subtotal = 0L;
        for (OrderItemEntity item : billableItems) {
            long lineAmount = (long) Math.max(0, item.getQuantity()) * Math.max(0L, item.getUnitPrice());
            subtotal += lineAmount;
            subtotalByOrderId.merge(item.getOrderId(), lineAmount, Long::sum);
        }

        long discountAmount = request.discountAmount() != null ? request.discountAmount() : 0L;
        if (discountAmount < 0L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số tiền chiết khấu không được âm.");
        }
        if (discountAmount > subtotal) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Số tiền chiết khấu (" + discountAmount + " VND) không được vượt quá tạm tính (" + subtotal + " VND).");
        }

        // MF-2: Enforce trần chiết khấu theo Role & xác thực managerApprovalToken nếu vượt trần
        UUID verifiedApproverId = enforceDiscountCeilingAndApproval(
                cashier,
                subtotal,
                discountAmount,
                request.approvedDiscountBy(),
                request.managerApprovalToken()
        );

        long taxableAmount = subtotal - discountAmount;
        long taxAmount = Math.round(taxableAmount * DEFAULT_VAT_RATE);
        long serviceCharge = 0L;
        long finalAmount = taxableAmount + taxAmount + serviceCharge;

        // 5. Tra cứu tiền cọc đặt bàn SEATED chưa khấu trừ (deposit_applied_bill_id IS NULL) để trừ cọc (MF-6)
        Instant earliestOpenedAt = distinctActiveOrders.stream()
                .map(OrderEntity::getOpenedAt)
                .filter(t -> t != null)
                .min(Comparator.naturalOrder())
                .orElse(Instant.now());
        AppliedDepositResult depositResult = resolveSeatedDepositDeduction(groupTableIds, earliestOpenedAt, finalAmount);
        long depositDeducted = depositResult.depositDeducted();

        long amountPaid = Math.max(0L, finalAmount - depositDeducted);

        long tenderedAmount;
        long changeAmount;
        if ("CASH".equals(normalizedMethod)) {
            tenderedAmount = request.cashReceived() != null ? request.cashReceived() : amountPaid;
            if (tenderedAmount < amountPaid) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Số tiền mặt khách đưa (" + tenderedAmount + " VND) nhỏ hơn số tiền cần thu (" + amountPaid + " VND).");
            }
            changeAmount = tenderedAmount - amountPaid;
        } else {
            tenderedAmount = amountPaid;
            changeAmount = 0L;
        }

        Instant now = Instant.now();

        // 6. Tạo & lưu Hóa đơn (bills), Chi tiết hóa đơn (bill_items) và các Giao dịch (payments)
        String billCode = generateUniqueBillCode(now);
        BillEntity bill = BillEntity.builder()
                .id(UUID.randomUUID())
                .orderId(primaryOrder.getId())
                .billCode(billCode)
                .subtotal(subtotal)
                .discountAmount(discountAmount)
                .discountReason(normalizeBlankToNull(request.discountReason()))
                .taxAmount(taxAmount)
                .serviceCharge(serviceCharge)
                .finalAmount(finalAmount)
                .depositDeducted(depositDeducted)
                .amountPaid(amountPaid)
                .status("PAID")
                .cashierId(cashier.getId())
                .approvedDiscountBy(verifiedApproverId)
                .paidAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();
        BillEntity savedBill = billRepository.save(bill);

        List<BillItemEntity> billItemEntities = new ArrayList<>();
        List<PosSettlementDtos.SettledBillItemDto> itemDtos = new ArrayList<>();
        for (OrderItemEntity item : billableItems) {
            int qty = Math.max(0, item.getQuantity());
            long unitPrice = Math.max(0L, item.getUnitPrice());
            long lineAmount = (long) qty * unitPrice;

            billItemEntities.add(BillItemEntity.builder()
                    .id(UUID.randomUUID())
                    .billId(savedBill.getId())
                    .orderItemId(item.getId())
                    .quantity(qty)
                    .amount(lineAmount)
                    .build());

            itemDtos.add(new PosSettlementDtos.SettledBillItemDto(
                    item.getId(),
                    item.getDishNameSnapshot(),
                    qty,
                    unitPrice,
                    lineAmount
            ));
        }
        if (!billItemEntities.isEmpty()) {
            billItemRepository.saveAll(billItemEntities);
        }

        // Giao dịch thanh toán chính tại quầy (giữ idempotency_key để replay sạch)
        PaymentEntity counterPayment = PaymentEntity.builder()
                .id(UUID.randomUUID())
                .billId(savedBill.getId())
                .paymentMethod(normalizedMethod)
                .amount(amountPaid)
                .idempotencyKey(idempotencyKey)
                .transactionCode("TX-" + billCode)
                .status("COMPLETED")
                .tenderedAmount(tenderedAmount)
                .changeAmount(changeAmount)
                .createdAt(now)
                .build();
        paymentRepository.save(counterPayment);

        // MF-1: Khi có khấu trừ cọc, ghi dòng PaymentEntity method=DEPOSIT để SUM(payments.amount) == bills.final_amount
        // đáp ứng 100% constraint trigger V3 trg_verify_bill_payment_on_paid lúc commit!
        if (depositDeducted > 0L) {
            PaymentEntity depositPayment = PaymentEntity.builder()
                    .id(UUID.randomUUID())
                    .billId(savedBill.getId())
                    .paymentMethod("DEPOSIT")
                    .amount(depositDeducted)
                    .idempotencyKey(null)
                    .transactionCode("DEP-" + billCode)
                    .status("COMPLETED")
                    .tenderedAmount(depositDeducted)
                    .changeAmount(0L)
                    .createdAt(now)
                    .build();
            paymentRepository.save(depositPayment);
        }

        // MF-6: Đánh dấu các đơn đặt bàn đã được khấu trừ cọc vào hóa đơn này -> không bao giờ trừ cọc lại lần 2
        if (!depositResult.appliedReservations().isEmpty()) {
            for (TableReservationEntity appliedRes : depositResult.appliedReservations()) {
                appliedRes.setDepositAppliedBillId(savedBill.getId());
                appliedRes.setDepositAppliedAt(now);
                tableReservationRepository.save(appliedRes);
            }
        }

        // 7. Đóng toàn bộ active orders của nhóm bàn sang COMPLETED với finalAmount phân bổ chính xác (SF-8)
        Map<UUID, Long> allocatedFinalByOrder = allocateOrderFinalAmounts(distinctActiveOrders, primaryOrder.getId(), subtotalByOrderId, subtotal, finalAmount);
        for (OrderEntity ord : distinctActiveOrders) {
            ord.setStatus("COMPLETED");
            ord.setFinalAmount(allocatedFinalByOrder.getOrDefault(ord.getId(), 0L));
            ord.setClosedAt(now);
            ord.setUpdatedAt(now);
            orderRepository.save(ord);
        }

        // 8. Giải phóng toàn bộ liên kết gộp bàn trong order_tables
        Set<OrderTableEntity> linksToDeactivate = new LinkedHashSet<>(groupLinks);
        linksToDeactivate.addAll(orderTableRepository.findByOrderIdInAndIsActiveTrue(activeOrderIds));
        for (OrderTableEntity link : linksToDeactivate) {
            if (Boolean.TRUE.equals(link.getIsActive())) {
                link.setIsActive(false);
                orderTableRepository.save(link);
            }
        }

        // 9. Chuyển bàn chính + các bàn thành viên sang trạng thái CLEANING (Cần dọn)
        List<UUID> settledTableIds = new ArrayList<>(groupTableIds);
        for (UUID tid : settledTableIds) {
            TableEntity tbl = lockedTablesById.get(tid);
            if (tbl != null) {
                tbl.setStatus("CLEANING");
                tbl.setOccupiedAt(null);
                tbl.setUpdatedAt(now);
                tableRepository.save(tbl);
            }
        }

        // 10. Cập nhật doanh thu vào ca thu ngân đang mở (có khóa bi quan & ưu tiên đúng ca của thu ngân — SF-1 / MF-8 / SF-11)
        updateOpenCashShiftSales(cashier.getId(), normalizedMethod, amountPaid, distinctActiveOrders.size(), now);

        // 11. Phát sự kiện STOMP TABLE_SETTLED sau khi transaction commit
        publishTableSettledEventAfterCommit(masterTable, settledTableIds, savedBill, amountPaid, now);

        log.info("Settled table={} billCode={} final={}VND deposit={}VND paid={}VND method={} cashierId={}",
                masterTable.getTableNumber(), billCode, finalAmount, depositDeducted, amountPaid, normalizedMethod, cashier.getId());

        return new PosSettlementDtos.SettlementResponse(
                savedBill.getId(),
                savedBill.getBillCode(),
                savedBill.getOrderId(),
                masterTable.getId(),
                masterTable.getTableNumber(),
                settledTableIds,
                subtotal,
                discountAmount,
                savedBill.getDiscountReason(),
                taxAmount,
                serviceCharge,
                finalAmount,
                depositDeducted,
                amountPaid,
                normalizedMethod,
                tenderedAmount,
                changeAmount,
                idempotencyKey,
                now,
                itemDtos
        );
    }

    private UUID enforceDiscountCeilingAndApproval(
            UserEntity cashier,
            long subtotal,
            long discountAmount,
            UUID requestedApproverId,
            String managerApprovalToken
    ) {
        if (discountAmount <= 0L) {
            return null;
        }
        if (subtotal <= 0L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể áp dụng chiết khấu khi tạm tính bằng 0.");
        }

        UserRole cashierRole = resolveUserRole(cashier);
        int cashierCeiling = cashierRole.getDefaultDiscountCeiling();
        int effectiveDiscountPercent = (int) Math.ceil((discountAmount * 100.0) / subtotal);

        if (effectiveDiscountPercent <= cashierCeiling) {
            // Trong trần cho phép của chính thu ngân/quản lý đang thao tác -> không lưu approvedDiscountBy chưa xác thực
            return null;
        }

        String trimmedToken = normalizeBlankToNull(managerApprovalToken);
        if (trimmedToken == null) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Mức chiết khấu " + effectiveDiscountPercent + "% vượt trần cho phép (" + cashierCeiling
                            + "%) của vai trò " + cashierRole.getDisplayName()
                            + ". Vui lòng xác thực mã PIN Quản lý/Chủ quán để phê duyệt.");
        }

        UUID tokenApproverId;
        try {
            tokenApproverId = jwtTokenProvider.validateManagerApprovalToken(
                    trimmedToken,
                    Permission.POS_DISCOUNT_OVERRIDE_APPROVE,
                    effectiveDiscountPercent
            );
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Token phê duyệt chiết khấu của Quản lý không hợp lệ hoặc đã hết hạn: " + ex.getMessage());
        }

        if (requestedApproverId != null && !requestedApproverId.equals(tokenApproverId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Người phê duyệt (approvedDiscountBy) không khớp với chủ sở hữu token phê duyệt.");
        }

        UserEntity approver = userRepository.findById(tokenApproverId)
                .filter(u -> u.getDeletedAt() == null)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "Tài khoản phê duyệt không tồn tại hoặc đã bị khóa."));

        UserRole approverRole = resolveUserRole(approver);
        if (!approverRole.hasPermission(Permission.POS_DISCOUNT_OVERRIDE_APPROVE)
                || effectiveDiscountPercent > approverRole.getDefaultDiscountCeiling()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Tài khoản " + approverRole.getDisplayName() + " không đủ thẩm quyền duyệt chiết khấu "
                            + effectiveDiscountPercent + "% (trần tối đa " + approverRole.getDefaultDiscountCeiling() + "%).");
        }

        return approver.getId();
    }

    private PosSettlementDtos.SettlementResponse rebuildSettlementResponseFromPayment(
            PaymentEntity payment,
            UUID requestedTableId
    ) {
        BillEntity bill = billRepository.findById(payment.getBillId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR, "Không tìm thấy hóa đơn gắn với giao dịch idempotent."));
        OrderEntity order = orderRepository.findById(bill.getOrderId()).orElse(null);

        // SF-3: Khôi phục đầy đủ danh sách bàn của nhóm gộp từ order_tables và xác thực requestedTableId khớp nhóm
        Set<UUID> settledTablesSet = new LinkedHashSet<>();
        if (order != null && order.getTableId() != null) {
            settledTablesSet.add(order.getTableId());
        }
        List<OrderTableEntity> historicalLinks = orderTableRepository.findByOrderId(bill.getOrderId());
        for (OrderTableEntity link : historicalLinks) {
            if (link.getTableId() != null) {
                settledTablesSet.add(link.getTableId());
            }
        }

        if (requestedTableId != null && !settledTablesSet.isEmpty() && !settledTablesSet.contains(requestedTableId)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Khóa chống trùng lặp (idempotencyKey) đã được sử dụng để quyết toán cho bàn khác.");
        }

        UUID masterTableId = order != null && order.getTableId() != null ? order.getTableId() : requestedTableId;
        if (masterTableId != null) {
            settledTablesSet.add(masterTableId);
        }

        TableEntity table = masterTableId != null ? tableRepository.findById(masterTableId).orElse(null) : null;
        String tableNumber = table != null ? table.getTableNumber() : "Bàn";

        List<BillItemEntity> savedItems = billItemRepository.findByBillId(bill.getId());
        Map<UUID, OrderItemEntity> orderItemsById = order != null
                ? orderItemRepository.findByOrderId(order.getId()).stream()
                        .collect(Collectors.toMap(OrderItemEntity::getId, it -> it, (a, b) -> a))
                : Map.of();

        List<PosSettlementDtos.SettledBillItemDto> itemDtos = savedItems.stream()
                .map(bi -> {
                    OrderItemEntity oi = orderItemsById.get(bi.getOrderItemId());
                    String name = oi != null ? oi.getDishNameSnapshot() : "Món ăn";
                    long unitPrice = oi != null ? oi.getUnitPrice()
                            : (bi.getQuantity() > 0 ? bi.getAmount() / bi.getQuantity() : bi.getAmount());
                    return new PosSettlementDtos.SettledBillItemDto(
                            bi.getOrderItemId(),
                            name,
                            bi.getQuantity(),
                            unitPrice,
                            bi.getAmount()
                    );
                })
                .toList();

        long depositDeducted = bill.getDepositDeducted() != null && bill.getDepositDeducted() > 0L
                ? bill.getDepositDeducted()
                : Math.max(0L, bill.getFinalAmount() - payment.getAmount());

        return new PosSettlementDtos.SettlementResponse(
                bill.getId(),
                bill.getBillCode(),
                bill.getOrderId(),
                masterTableId,
                tableNumber,
                new ArrayList<>(settledTablesSet),
                bill.getSubtotal(),
                bill.getDiscountAmount(),
                bill.getDiscountReason(),
                bill.getTaxAmount(),
                bill.getServiceCharge(),
                bill.getFinalAmount(),
                depositDeducted,
                payment.getAmount(),
                payment.getPaymentMethod(),
                payment.getTenderedAmount() != null ? payment.getTenderedAmount() : payment.getAmount(),
                payment.getChangeAmount() != null ? payment.getChangeAmount() : 0L,
                payment.getIdempotencyKey(),
                bill.getPaidAt() != null ? bill.getPaidAt() : payment.getCreatedAt(),
                itemDtos
        );
    }

    private AppliedDepositResult resolveSeatedDepositDeduction(Set<UUID> groupTableIds, Instant earliestOpenedAt, long maxCap) {
        if (groupTableIds.isEmpty()) {
            return new AppliedDepositResult(0L, List.of());
        }
        Instant windowStart = earliestOpenedAt.minus(Duration.ofHours(4));
        List<TableReservationEntity> seatedReservations = tableReservationRepository.findRecentByTableIdsAndStatus(
                groupTableIds, ReservationStatus.SEATED, windowStart);

        if (seatedReservations.isEmpty()) {
            return new AppliedDepositResult(0L, List.of());
        }

        // Lấy đơn SEATED chưa khấu trừ (depositAppliedBillId == null) gần nhất của từng bàn
        Map<UUID, TableReservationEntity> latestResByTable = new LinkedHashMap<>();
        for (TableReservationEntity res : seatedReservations) {
            if (res.getDepositAppliedBillId() != null) {
                continue;
            }
            if (res.getTable() == null || res.getTable().getId() == null) {
                continue;
            }
            UUID tid = res.getTable().getId();
            if (!latestResByTable.containsKey(tid) && res.getDepositAmount() != null && res.getDepositAmount() > 0) {
                latestResByTable.put(tid, res);
            }
        }

        long totalDeposit = latestResByTable.values().stream()
                .mapToLong(TableReservationEntity::getDepositAmount)
                .sum();
        long applied = Math.min(maxCap, Math.max(0L, totalDeposit));
        return new AppliedDepositResult(applied, new ArrayList<>(latestResByTable.values()));
    }

    private Map<UUID, Long> allocateOrderFinalAmounts(
            List<OrderEntity> orders,
            UUID primaryOrderId,
            Map<UUID, Long> subtotalByOrderId,
            long totalSubtotal,
            long billFinalAmount
    ) {
        Map<UUID, Long> allocated = new HashMap<>();
        if (orders.size() == 1) {
            allocated.put(orders.get(0).getId(), billFinalAmount);
            return allocated;
        }
        long assignedSum = 0L;
        for (OrderEntity ord : orders) {
            if (ord.getId().equals(primaryOrderId)) {
                continue;
            }
            long ordSub = subtotalByOrderId.getOrDefault(ord.getId(), 0L);
            long share = totalSubtotal > 0L ? Math.round((billFinalAmount * (double) ordSub) / totalSubtotal) : 0L;
            allocated.put(ord.getId(), share);
            assignedSum += share;
        }
        allocated.put(primaryOrderId, Math.max(0L, billFinalAmount - assignedSum));
        return allocated;
    }

    private void updateOpenCashShiftSales(
            UUID cashierId,
            String paymentMethod,
            long amountPaid,
            int settledOrderCount,
            Instant now
    ) {
        // SF-1 / MF-8: Khóa bi quan dòng ca (PESSIMISTIC_WRITE) & ưu tiên đúng ca OPEN của thu ngân đang quyết toán
        List<CashShiftEntity> lockedCashierShifts = cashShiftRepository
                .findByCashierIdAndStatusOrderByStartTimeDescForUpdate(cashierId, "OPEN");
        CashShiftEntity shift = !lockedCashierShifts.isEmpty()
                ? lockedCashierShifts.get(0)
                : cashShiftRepository.findByStatusOrderByStartTimeDescForUpdate("OPEN")
                        .stream()
                        .findFirst()
                        .orElse(null);

        if (shift == null) {
            return;
        }

        if (amountPaid > 0L) {
            if ("CASH".equals(paymentMethod)) {
                shift.setClosingCashSystem((shift.getClosingCashSystem() != null ? shift.getClosingCashSystem() : 0L) + amountPaid);
            } else if ("VIETQR".equals(paymentMethod)) {
                shift.setTotalVietqrSales((shift.getTotalVietqrSales() != null ? shift.getTotalVietqrSales() : 0L) + amountPaid);
            } else if ("POS_CARD".equals(paymentMethod)) {
                shift.setTotalCardSales((shift.getTotalCardSales() != null ? shift.getTotalCardSales() : 0L) + amountPaid);
            }
        }
        // SF-11: Đếm chính xác số đơn hàng (distinctActiveOrders.size()) đã quyết toán
        int inc = Math.max(1, settledOrderCount);
        shift.setTotalOrdersSettled((shift.getTotalOrdersSettled() != null ? shift.getTotalOrdersSettled() : 0) + inc);
        shift.setUpdatedAt(now);
        cashShiftRepository.save(shift);
    }

    private UserEntity resolveAuthenticatedCashier(UUID authenticatedCashierId) {
        if (authenticatedCashierId == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Không xác định được tài khoản Thu ngân đang đăng nhập.");
        }
        return userRepository.findById(authenticatedCashierId)
                .filter(u -> u.getDeletedAt() == null)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Tài khoản Thu ngân không tồn tại hoặc đã bị khóa."));
    }

    private UserRole resolveUserRole(UserEntity user) {
        String code = user.getRole() != null ? user.getRole().getCode() : "CASHIER";
        return UserRole.fromCode(code).orElse(UserRole.CASHIER);
    }

    private String normalizePaymentMethod(String rawMethod) {
        if (rawMethod == null || rawMethod.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Phương thức thanh toán không được để trống.");
        }
        return switch (rawMethod.trim().toUpperCase(Locale.ROOT)) {
            case "CASH" -> "CASH";
            case "VIETQR" -> "VIETQR";
            case "CARD", "POS_CARD" -> "POS_CARD";
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Phương thức thanh toán không hợp lệ: " + rawMethod
                            + " (chỉ hỗ trợ CASH, VIETQR, CARD/POS_CARD).");
        };
    }

    private String resolveIdempotencyKey(String headerKey, String bodyKey) {
        String h = normalizeBlankToNull(headerKey);
        return h != null ? h : normalizeBlankToNull(bodyKey);
    }

    private String normalizeBlankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String generateUniqueBillCode(Instant now) {
        String ts = BILL_CODE_TS_FORMATTER.format(now);
        for (int attempt = 0; attempt < 5; attempt++) {
            String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
            String candidate = "HD-" + ts + "-" + suffix;
            if (!billRepository.existsByBillCode(candidate)) {
                return candidate;
            }
        }
        return "HD-" + ts + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    }

    private void publishTableSettledEventAfterCommit(
            TableEntity masterTable,
            List<UUID> settledTableIds,
            BillEntity bill,
            long amountPaid,
            Instant timestamp
    ) {
        SimpMessagingTemplate template = messagingTemplateProvider != null
                ? messagingTemplateProvider.getIfAvailable()
                : null;
        if (template == null) {
            return;
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", "TABLE_SETTLED");
        payload.put("type", "TABLE_SETTLED");
        payload.put("tableId", masterTable.getId());
        payload.put("tableNumber", masterTable.getTableNumber());
        payload.put("status", "CLEANING");
        payload.put("tableStatus", "CLEANING");
        payload.put("affectedTableIds", settledTableIds);
        payload.put("billId", bill.getId());
        payload.put("billCode", bill.getBillCode());
        payload.put("amountPaid", amountPaid);
        payload.put("timestamp", timestamp);

        Runnable sendAction = () -> {
            try {
                template.convertAndSend(POS_TABLES_TOPIC, payload);
            } catch (Exception ex) {
                log.warn("Không thể gửi STOMP event TABLE_SETTLED cho bàn {}: {}", masterTable.getId(), ex.getMessage());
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
