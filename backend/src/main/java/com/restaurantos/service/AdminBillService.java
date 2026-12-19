package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.common.dto.auth.VerifyManagerPinRequest;
import com.restaurantos.common.dto.auth.VerifyManagerPinResponse;
import com.restaurantos.common.enums.Permission;
import com.restaurantos.common.http.ClientIpResolver;
import com.restaurantos.dto.admin.AdminBillDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.KitchenWastageEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.OrderItemVoidEntity;
import com.restaurantos.entity.PaymentEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.BillRepository;
import com.restaurantos.repository.KitchenWastageRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderItemVoidRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.PaymentRepository;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.repository.UserRepository;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Quản lý Hóa đơn, Duyệt hủy món & Hoàn tiền hóa đơn cho Quản lý / Chủ quán (UC_MGR_04, UC_MGR_05).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminBillService {

    public static final String ADMIN_BILLS_TOPIC = "/topic/admin/bills";

    private final BillRepository billRepository;
    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderItemVoidRepository orderItemVoidRepository;
    private final KitchenWastageRepository kitchenWastageRepository;
    private final TableRepository tableRepository;
    private final UserRepository userRepository;
    private final AdminAuditLogRepository auditLogRepository;
    private final AuthService authService;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    @Transactional(readOnly = true)
    public AdminBillDtos.AdminBillsSummaryResponse listBills(
            String status,
            String method,
            String search,
            Instant from,
            Instant to
    ) {
        return listBills(status, method, search, from, to, 0, 20);
    }

    @Transactional(readOnly = true)
    public AdminBillDtos.AdminBillsSummaryResponse listBills(
            String status,
            String method,
            String search,
            Instant from,
            Instant to,
            int page,
            int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);

        List<BillEntity> rawBills;
        if (from != null && to != null) {
            rawBills = billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(from, to);
        } else {
            rawBills = billRepository.findAllByOrderByCreatedAtDesc().stream()
                    .filter(b -> from == null || (b.getCreatedAt() != null && !b.getCreatedAt().isBefore(from)))
                    .filter(b -> to == null || (b.getCreatedAt() != null && !b.getCreatedAt().isAfter(to)))
                    .toList();
        }

        if (rawBills.isEmpty()) {
            return new AdminBillDtos.AdminBillsSummaryResponse(
                    0L, 0L, 0, 0, 0, 0L, List.of(), safePage, safeSize, 0L, 0);
        }

        List<AdminBillDtos.AdminBillResponse> mapped = mapBills(rawBills);

        String normalizedStatus = normalizeUpper(status);
        String normalizedMethod = normalizeUpper(method);
        String normalizedSearch = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";

        List<AdminBillDtos.AdminBillResponse> filtered = mapped.stream()
                .filter(b -> normalizedStatus == null || "ALL".equals(normalizedStatus)
                        || normalizedStatus.equalsIgnoreCase(b.status())
                        || ("VOIDED".equals(normalizedStatus) && ("REFUNDED".equalsIgnoreCase(b.status()) || "CANCELLED".equalsIgnoreCase(b.status()))))
                .filter(b -> normalizedMethod == null || "ALL".equals(normalizedMethod)
                        || (b.paymentMethod() != null && normalizedMethod.equalsIgnoreCase(b.paymentMethod())))
                .filter(b -> normalizedSearch.isEmpty()
                        || containsIgnoreCase(b.billCode(), normalizedSearch)
                        || containsIgnoreCase(b.orderCode(), normalizedSearch)
                        || containsIgnoreCase(b.tableNumber(), normalizedSearch)
                        || containsIgnoreCase(b.cashierName(), normalizedSearch))
                .toList();

        long totalRevenue = filtered.stream()
                .filter(b -> "PAID".equalsIgnoreCase(b.status()))
                .mapToLong(b -> safeLong(b.finalAmount()))
                .sum();
        long totalRefundedOrVoided = filtered.stream()
                .filter(b -> "REFUNDED".equalsIgnoreCase(b.status()) || "CANCELLED".equalsIgnoreCase(b.status()))
                .mapToLong(b -> safeLong(b.refundAmount()) > 0 ? safeLong(b.refundAmount()) : safeLong(b.finalAmount()))
                .sum();
        int paidCount = (int) filtered.stream().filter(b -> "PAID".equalsIgnoreCase(b.status())).count();
        int unpaidCount = (int) filtered.stream().filter(b -> "UNPAID".equalsIgnoreCase(b.status())).count();
        int voidCount = (int) filtered.stream()
                .filter(b -> "REFUNDED".equalsIgnoreCase(b.status()) || "CANCELLED".equalsIgnoreCase(b.status()))
                .count();
        long avgBillValue = paidCount > 0 ? Math.round((double) totalRevenue / paidCount) : 0L;

        long totalElements = filtered.size();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        int fromIdx = (int) Math.min((long) safePage * safeSize, totalElements);
        int toIdx = (int) Math.min((long) fromIdx + safeSize, totalElements);
        List<AdminBillDtos.AdminBillResponse> pageBills = filtered.subList(fromIdx, toIdx);

        return new AdminBillDtos.AdminBillsSummaryResponse(
                totalRevenue,
                totalRefundedOrVoided,
                paidCount,
                unpaidCount,
                voidCount,
                avgBillValue,
                pageBills,
                safePage,
                safeSize,
                totalElements,
                totalPages
        );
    }

    @Transactional(readOnly = true)
    public AdminBillDtos.AdminBillResponse getBillDetail(UUID billId) {
        BillEntity bill = billRepository.findById(billId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hóa đơn: " + billId));
        return mapBills(List.of(bill)).get(0);
    }

    /**
     * UC_MGR_04: Phê duyệt hủy hóa đơn (UNPAID -> CANCELLED) hoặc hoàn tiền hóa đơn đã thanh toán (PAID -> REFUNDED).
     * Bắt buộc xác thực Manager PIN thật, ghi admin_audit_logs, idempotencyKey và bắn STOMP.
     */
    @Transactional
    public AdminBillDtos.AdminBillResponse voidOrRefundBill(
            UUID billId,
            AdminBillDtos.VoidOrRefundBillRequest request,
            String headerIdempotencyKey,
            UUID actorUserId
    ) {
        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        if (idempotencyKey != null) {
            Optional<BillEntity> replay = billRepository.findByVoidIdempotencyKey(idempotencyKey);
            if (replay.isPresent()) {
                return mapBills(List.of(replay.get())).get(0);
            }
        }

        // Xác thực PIN Quản lý thật qua AuthService
        VerifyManagerPinResponse pinVerification = authService.verifyManagerPin(
                new VerifyManagerPinRequest(
                        request.managerPin(),
                        Permission.POS_BILL_REFUND_VOID_APPROVE.getAuthority(),
                        null
                ),
                ClientIpResolver.current()
        );

        BillEntity bill = billRepository.findByIdForUpdate(billId)
                .or(() -> billRepository.findById(billId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hóa đơn: " + billId));

        if ("REFUNDED".equalsIgnoreCase(bill.getStatus()) || "CANCELLED".equalsIgnoreCase(bill.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Hóa đơn này đã bị hủy hoặc hoàn tiền trước đó.");
        }

        boolean wasPaid = "PAID".equalsIgnoreCase(bill.getStatus());
        long finalAmount = safeLong(bill.getFinalAmount());
        long refundAmount = wasPaid
                ? (request.refundAmount() != null ? request.refundAmount() : finalAmount)
                : 0L;

        if (refundAmount > finalAmount) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Số tiền hoàn (" + refundAmount + " VND) không được vượt quá giá trị hóa đơn (" + finalAmount + " VND).");
        }

        Instant now = Instant.now();
        String nextStatus = wasPaid ? "REFUNDED" : "CANCELLED";
        bill.setStatus(nextStatus);
        bill.setRefundAmount(refundAmount);
        bill.setVoidReason(request.reason().trim());
        bill.setVoidedBy(pinVerification.approverId());
        bill.setVoidedAt(now);
        bill.setVoidIdempotencyKey(idempotencyKey);
        bill.setUpdatedAt(now);
        BillEntity saved = billRepository.save(bill);

        // Nếu hủy hóa đơn chưa thanh toán (UNPAID -> CANCELLED): đóng luôn Order sang CANCELLED
        // để trigger V3 fn_sync_order_tables_on_close giải phóng bàn & ngăn thu tiền lại.
        if (!wasPaid && saved.getOrderId() != null) {
            orderRepository.findById(saved.getOrderId()).ifPresent(order -> {
                if (!"CANCELLED".equalsIgnoreCase(order.getStatus()) && !"COMPLETED".equalsIgnoreCase(order.getStatus())) {
                    order.setStatus("CANCELLED");
                    order.setClosedAt(now);
                    order.setUpdatedAt(now);
                    orderRepository.save(order);
                }
            });
        }

        // Nếu hoàn tiền hóa đơn đã thanh toán (PAID -> REFUNDED): ghi bút toán đảo âm vào payments
        // để giữ cân bằng sổ cái SUM(payments) == SUM(bills) & két thu ngân.
        if (wasPaid && refundAmount > 0L) {
            List<PaymentEntity> originalPayments = paymentRepository.findByBillId(saved.getId());
            String refundMethod = originalPayments.stream()
                    .filter(p -> "COMPLETED".equalsIgnoreCase(p.getStatus()))
                    .map(PaymentEntity::getPaymentMethod)
                    .findFirst()
                    .orElse("CASH");
            paymentRepository.save(PaymentEntity.builder()
                    .id(UUID.randomUUID())
                    .billId(saved.getId())
                    .paymentMethod(refundMethod)
                    .amount(-refundAmount)
                    .status("REFUNDED")
                    .idempotencyKey(idempotencyKey != null ? "REFUND-" + idempotencyKey : null)
                    .transactionCode("REFUND-" + (saved.getBillCode() != null ? saved.getBillCode() : saved.getId()))
                    .createdAt(now)
                    .build());
        }

        // Nếu ghi nhận hao hụt sau chế biến -> đẩy vào kitchen_wastages
        if (Boolean.TRUE.equals(request.recordAsWastage()) && finalAmount > 0) {
            kitchenWastageRepository.save(KitchenWastageEntity.builder()
                    .id(UUID.randomUUID())
                    .quantity(BigDecimal.ONE)
                    .costLoss(refundAmount > 0 ? refundAmount : finalAmount)
                    .reasonType("BILL_VOID_REFUND")
                    .note("Hủy/Hoàn hóa đơn " + saved.getBillCode() + ": " + request.reason().trim())
                    .idempotencyKey(idempotencyKey != null ? "WASTE-" + idempotencyKey : null)
                    .reportedBy(actorUserId != null ? actorUserId : pinVerification.approverId())
                    .approvedBy(pinVerification.approverId())
                    .approvedAt(now)
                    .build());
        }

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType(wasPaid ? "BILL_REFUNDED" : "BILL_CANCELLED")
                .targetType("BILL")
                .targetId(saved.getId())
                .actorId(actorUserId)
                .approverId(pinVerification.approverId())
                .reason(request.reason().trim())
                .metadata(toJson(Map.of(
                        "billCode", saved.getBillCode() != null ? saved.getBillCode() : "",
                        "refundAmount", refundAmount
                )))
                .createdAt(now)
                .build());

        publishBillEventAfterCommit(wasPaid ? "BILL_REFUNDED" : "BILL_CANCELLED", saved.getId(), saved.getBillCode(), nextStatus);
        log.info("Bill {} transitioned to {} by approver={} refund={}VND",
                saved.getBillCode(), nextStatus, pinVerification.approverId(), refundAmount);

        return mapBills(List.of(saved)).get(0);
    }

    /**
     * UC_MGR_04: Phê duyệt hủy món sau khi gửi bếp (ORDER_VOID_ITEM_APPROVE + Manager PIN).
     */
    @Transactional
    public AdminBillDtos.VoidItemResponse approveItemVoid(
            UUID orderItemId,
            AdminBillDtos.ApproveItemVoidRequest request,
            String headerIdempotencyKey,
            UUID actorUserId
    ) {
        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        if (idempotencyKey != null) {
            Optional<OrderItemVoidEntity> replayOpt = orderItemVoidRepository.findByIdempotencyKey(idempotencyKey);
            if (replayOpt.isPresent()) {
                OrderItemVoidEntity existing = replayOpt.get();
                OrderItemEntity existingItem = orderItemRepository.findById(existing.getOrderItemId()).orElse(null);
                String approverName = existing.getApprovedBy() != null
                        ? userRepository.findById(existing.getApprovedBy()).map(UserEntity::getFullName).orElse("Quản lý")
                        : "Quản lý";
                return new AdminBillDtos.VoidItemResponse(
                        existing.getId(),
                        existing.getOrderItemId(),
                        existingItem != null ? existingItem.getDishNameSnapshot() : "Món ăn",
                        existing.getQuantityVoided(),
                        existing.getWasted(),
                        existing.getReason(),
                        approverName,
                        existing.getApprovedAt()
                );
            }
        }

        VerifyManagerPinResponse pinVerification = authService.verifyManagerPin(
                new VerifyManagerPinRequest(
                        request.managerPin(),
                        Permission.ORDER_VOID_ITEM_APPROVE.getAuthority(),
                        null
                ),
                ClientIpResolver.current()
        );

        OrderItemEntity item = orderItemRepository.findByIdForUpdate(orderItemId)
                .or(() -> orderItemRepository.findById(orderItemId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy món trong đơn: " + orderItemId));

        if ("REJECTED".equalsIgnoreCase(item.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Món ăn này đã bị hủy trước đó.");
        }
        if (!"WAITING".equalsIgnoreCase(item.getStatus()) && !"READY".equalsIgnoreCase(item.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Chỉ có thể hủy món ở trạng thái WAITING hoặc READY (trạng thái hiện tại: " + item.getStatus()
                            + "). Với món đã phục vụ, vui lòng dùng quy trình hoàn tiền hóa đơn.");
        }

        boolean hasPaidBill = billRepository.findByOrderId(item.getOrderId()).stream()
                .anyMatch(b -> "PAID".equalsIgnoreCase(b.getStatus()));
        if (hasPaidBill) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Đơn hàng đã có hóa đơn thanh toán (PAID), không thể hủy từng món. Vui lòng thực hiện hoàn tiền hóa đơn.");
        }

        int originalQty = item.getQuantity() != null ? item.getQuantity() : 0;
        int alreadyVoided = orderItemVoidRepository.findByOrderItemId(item.getId()).stream()
                .mapToInt(v -> v.getQuantityVoided() != null ? v.getQuantityVoided() : 0)
                .sum();
        int remainingQty = Math.max(0, originalQty - alreadyVoided);
        if (remainingQty <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Toàn bộ số lượng món này đã được hủy trước đó.");
        }
        if (request.quantityVoided() == null || request.quantityVoided() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số lượng hủy phải lớn hơn 0.");
        }
        if (request.quantityVoided() > remainingQty) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Chỉ còn " + remainingQty + " suất chưa hủy, không thể hủy " + request.quantityVoided() + " suất.");
        }
        int voidQty = request.quantityVoided();

        Instant now = Instant.now();
        boolean isPostCooking = !"WAITING".equalsIgnoreCase(item.getStatus());
        boolean wasted = request.wasted() != null ? request.wasted() : isPostCooking;

        OrderItemVoidEntity voidEntity = orderItemVoidRepository.save(OrderItemVoidEntity.builder()
                .id(UUID.randomUUID())
                .orderItemId(item.getId())
                .quantityVoided(voidQty)
                .reason(request.reason().trim())
                .wasted(wasted)
                .requestedBy(actorUserId != null ? actorUserId : pinVerification.approverId())
                .approvedBy(pinVerification.approverId())
                .approvedAt(now)
                .idempotencyKey(idempotencyKey)
                .isPostCooking(isPostCooking)
                .build());

        // Bảo toàn order_items.quantity gốc để tương thích trigger fn_prevent_double_void (V3);
        // chỉ chuyển status = 'REJECTED' khi toàn bộ suất đã bị hủy.
        if (alreadyVoided + voidQty >= originalQty) {
            item.setStatus("REJECTED");
        }
        item.setUpdatedAt(now);
        orderItemRepository.save(item);

        // Cập nhật lại tổng tiền đơn hàng dựa trên số lượng hiệu lực (quantity - tổng quantity_voided)
        orderRepository.findById(item.getOrderId()).ifPresent(order -> {
            List<OrderItemEntity> orderItems = orderItemRepository.findByOrderId(order.getId());
            Set<UUID> oiIds = orderItems.stream().map(OrderItemEntity::getId).collect(Collectors.toSet());
            Map<UUID, Integer> voidedByItem = oiIds.isEmpty()
                    ? Map.of()
                    : orderItemVoidRepository.findByOrderItemIdIn(oiIds).stream()
                            .collect(Collectors.groupingBy(
                                    OrderItemVoidEntity::getOrderItemId,
                                    Collectors.summingInt(v -> v.getQuantityVoided() != null ? v.getQuantityVoided() : 0)
                            ));
            long newTotal = orderItems.stream()
                    .filter(oi -> !"REJECTED".equalsIgnoreCase(oi.getStatus()))
                    .mapToLong(oi -> {
                        int qty = oi.getQuantity() != null ? oi.getQuantity() : 0;
                        int voided = voidedByItem.getOrDefault(oi.getId(), 0);
                        int effective = Math.max(0, qty - voided);
                        return safeLong(oi.getUnitPrice()) * effective;
                    })
                    .sum();
            order.setTotalAmount(newTotal);
            order.setUpdatedAt(now);
            orderRepository.save(order);
        });

        if (wasted) {
            long loss = safeLong(item.getUnitPrice()) * voidQty;
            kitchenWastageRepository.save(KitchenWastageEntity.builder()
                    .id(UUID.randomUUID())
                    .dishId(item.getDishId())
                    .quantity(BigDecimal.valueOf(voidQty))
                    .costLoss(loss)
                    .reasonType("POST_COOKING_VOID")
                    .note("Hủy món " + item.getDishNameSnapshot() + " x" + voidQty + ": " + request.reason().trim())
                    .idempotencyKey(idempotencyKey != null ? "WASTE-ITEM-" + idempotencyKey : null)
                    .reportedBy(actorUserId != null ? actorUserId : pinVerification.approverId())
                    .approvedBy(pinVerification.approverId())
                    .approvedAt(now)
                    .build());
        }

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("ORDER_ITEM_VOIDED")
                .targetType("ORDER_ITEM")
                .targetId(item.getId())
                .actorId(actorUserId)
                .approverId(pinVerification.approverId())
                .reason(request.reason().trim())
                .metadata(toJson(Map.of(
                        "dishName", item.getDishNameSnapshot() != null ? item.getDishNameSnapshot() : "",
                        "quantityVoided", voidQty
                )))
                .createdAt(now)
                .build());

        publishBillEventAfterCommit("ORDER_ITEM_VOIDED", item.getId(), item.getDishNameSnapshot(), item.getStatus());

        return new AdminBillDtos.VoidItemResponse(
                voidEntity.getId(),
                item.getId(),
                item.getDishNameSnapshot(),
                voidQty,
                wasted,
                voidEntity.getReason(),
                pinVerification.approverName(),
                now
        );
    }

    private List<AdminBillDtos.AdminBillResponse> mapBills(List<BillEntity> bills) {
        Set<UUID> orderIds = bills.stream().map(BillEntity::getOrderId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<UUID> billIds = bills.stream().map(BillEntity::getId).collect(Collectors.toSet());
        Set<UUID> userIds = new HashSet<>();
        bills.forEach(b -> {
            if (b.getCashierId() != null) userIds.add(b.getCashierId());
            if (b.getVoidedBy() != null) userIds.add(b.getVoidedBy());
        });

        Map<UUID, OrderEntity> orderMap = orderIds.isEmpty()
                ? Map.of()
                : orderRepository.findAllById(orderIds).stream()
                        .collect(Collectors.toMap(OrderEntity::getId, o -> o, (a, b) -> a));

        Set<UUID> tableIds = orderMap.values().stream()
                .map(OrderEntity::getTableId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> tableNumberMap = tableIds.isEmpty()
                ? Map.of()
                : tableRepository.findAllById(tableIds).stream()
                        .collect(Collectors.toMap(TableEntity::getId, TableEntity::getTableNumber, (a, b) -> a));

        Map<UUID, List<OrderItemEntity>> itemsByOrder = orderIds.isEmpty()
                ? Map.of()
                : orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(orderIds).stream()
                        .collect(Collectors.groupingBy(OrderItemEntity::getOrderId));

        Map<UUID, List<PaymentEntity>> paymentsByBill = billIds.isEmpty()
                ? Map.of()
                : paymentRepository.findByBillIdIn(billIds).stream()
                        .collect(Collectors.groupingBy(PaymentEntity::getBillId));

        Map<UUID, String> userNameMap = userIds.isEmpty()
                ? Map.of()
                : userRepository.findAllById(userIds).stream()
                        .collect(Collectors.toMap(UserEntity::getId, UserEntity::getFullName, (a, b) -> a));

        return bills.stream().map(bill -> {
            OrderEntity order = orderMap.get(bill.getOrderId());
            String tableNumber = (order != null && order.getTableId() != null)
                    ? tableNumberMap.getOrDefault(order.getTableId(), "Bàn")
                    : "Quầy";
            String orderCode = order != null && order.getOrderCode() != null
                    ? order.getOrderCode()
                    : (bill.getOrderId() != null ? bill.getOrderId().toString().substring(0, 8).toUpperCase(Locale.ROOT) : "—");
            List<PaymentEntity> payments = paymentsByBill.getOrDefault(bill.getId(), List.of());
            String paymentMethod = payments.isEmpty() ? "CASH" : payments.get(0).getPaymentMethod();

            List<AdminBillDtos.BillItemSnapshot> itemSnapshots = itemsByOrder
                    .getOrDefault(bill.getOrderId(), List.of())
                    .stream()
                    .map(oi -> {
                        int qty = oi.getQuantity() != null ? oi.getQuantity() : 0;
                        long price = safeLong(oi.getUnitPrice());
                        return new AdminBillDtos.BillItemSnapshot(
                                oi.getId(),
                                oi.getDishId(),
                                oi.getDishNameSnapshot(),
                                oi.getPortionNameSnapshot(),
                                qty,
                                price,
                                price * qty,
                                oi.getStatus()
                        );
                    })
                    .toList();

            return new AdminBillDtos.AdminBillResponse(
                    bill.getId(),
                    bill.getOrderId(),
                    orderCode,
                    bill.getBillCode(),
                    tableNumber,
                    bill.getCashierId() != null ? userNameMap.getOrDefault(bill.getCashierId(), "Thu ngân") : "Thu ngân",
                    paymentMethod,
                    bill.getStatus(),
                    safeLong(bill.getSubtotal()),
                    safeLong(bill.getDiscountAmount()),
                    bill.getDiscountReason(),
                    safeLong(bill.getTaxAmount()),
                    safeLong(bill.getServiceCharge()),
                    safeLong(bill.getFinalAmount()),
                    safeLong(bill.getRefundAmount()),
                    bill.getVoidReason(),
                    bill.getVoidedBy() != null ? userNameMap.getOrDefault(bill.getVoidedBy(), "Quản lý") : null,
                    bill.getVoidedAt(),
                    bill.getPaidAt(),
                    bill.getCreatedAt(),
                    itemSnapshots
            );
        }).toList();
    }

    private void publishBillEventAfterCommit(String eventType, UUID targetId, String code, String status) {
        SimpMessagingTemplate template = messagingTemplateProvider.getIfAvailable();
        if (template == null) return;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", eventType);
        payload.put("targetId", targetId);
        payload.put("code", code);
        payload.put("status", status);
        payload.put("timestamp", Instant.now());

        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    template.convertAndSend(ADMIN_BILLS_TOPIC, payload);
                }
            });
        } else {
            template.convertAndSend(ADMIN_BILLS_TOPIC, payload);
        }
    }

    private String resolveIdempotencyKey(String headerKey, String bodyKey) {
        if (headerKey != null && !headerKey.isBlank()) return headerKey.trim();
        if (bodyKey != null && !bodyKey.isBlank()) return bodyKey.trim();
        return null;
    }

    private String normalizeUpper(String val) {
        if (val == null || val.isBlank()) return null;
        return val.trim().toUpperCase(Locale.ROOT);
    }

    private boolean containsIgnoreCase(String source, String needleLower) {
        return source != null && source.toLowerCase(Locale.ROOT).contains(needleLower);
    }

    private long safeLong(Long value) {
        return value != null ? value : 0L;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }
}
