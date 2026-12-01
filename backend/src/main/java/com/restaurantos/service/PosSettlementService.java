package com.restaurantos.service;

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
 * - Đảm bảo tính lũy kế (Idempotency) qua payments.idempotency_key.
 * - Tuân thủ công thức số học bảng bills (V3 chk_bills_math_balance):
 *   taxable = subtotal - discountAmount
 *   taxAmount = Math.round(taxable * 0.08) (VAT 8% tính SAU chiết khấu)
 *   finalAmount = taxable + taxAmount + serviceCharge
 *   amountPaid = Math.max(0, finalAmount - depositDeducted)
 * - Tự động đóng đơn (orders -> COMPLETED), giải phóng nhóm gộp (order_tables -> is_active=false),
 *   chuyển bàn chính + các bàn thành viên sang CLEANING, cộng doanh thu vào ca mở (cash_shifts),
 *   và phát sự kiện STOMP TABLE_SETTLED lên /topic/pos/tables sau khi commit.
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
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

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

        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());

        // 1. Idempotency replay check (chống thanh toán đúp khi mạng lag hoặc bấm 2 lần)
        if (idempotencyKey != null) {
            Optional<PaymentEntity> existingPayment = paymentRepository.findByIdempotencyKey(idempotencyKey);
            if (existingPayment.isPresent()) {
                return rebuildSettlementResponseFromPayment(existingPayment.get(), requestedTableId);
            }
        }

        String normalizedMethod = normalizePaymentMethod(request.method());

        // 2. Xác định bàn chính và toàn bộ nhóm bàn gộp (nếu có)
        TableEntity requestedTable = tableRepository.findById(requestedTableId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy bàn: " + requestedTableId));

        String requestedStatus = requestedTable.getStatus() != null
                ? requestedTable.getStatus().toUpperCase(Locale.ROOT)
                : "VACANT";
        if ("VACANT".equals(requestedStatus) || "CLEANING".equals(requestedStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Bàn " + requestedTable.getTableNumber() + " đang ở trạng thái " + requestedStatus + ", không thể quyết toán.");
        }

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

        TableEntity masterTable = masterTableId.equals(requestedTableId)
                ? requestedTable
                : tableRepository.findById(masterTableId).orElse(requestedTable);

        // 3. Gom toàn bộ đơn hàng đang mở (active orders) và các món hợp lệ (status != REJECTED) của cả nhóm bàn
        List<OrderEntity> activeOrders = new ArrayList<>();
        for (UUID tid : groupTableIds) {
            activeOrders.addAll(orderRepository.findByTableIdAndStatusIn(tid, ACTIVE_ORDER_STATUSES));
        }

        // Deduplicate by order ID
        Map<UUID, OrderEntity> uniqueOrderMap = new LinkedHashMap<>();
        for (OrderEntity ord : activeOrders) {
            uniqueOrderMap.putIfAbsent(ord.getId(), ord);
        }
        List<OrderEntity> distinctActiveOrders = new ArrayList<>(uniqueOrderMap.values());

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

        // 4. Tính toán số nguyên VND chuẩn Thông tư 219/2013/TT-BTC & V3 chk_bills_math_balance
        long subtotal = 0L;
        for (OrderItemEntity item : billableItems) {
            long lineAmount = (long) Math.max(0, item.getQuantity()) * Math.max(0L, item.getUnitPrice());
            subtotal += lineAmount;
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

        long taxableAmount = subtotal - discountAmount;
        long taxAmount = Math.round(taxableAmount * DEFAULT_VAT_RATE);
        long serviceCharge = 0L;
        long finalAmount = taxableAmount + taxAmount + serviceCharge;

        // 5. Tra cứu tiền cọc đặt bàn đã check-in (SEATED) thuộc phiên ngồi hiện tại để khấu trừ
        Instant earliestOpenedAt = distinctActiveOrders.stream()
                .map(OrderEntity::getOpenedAt)
                .filter(t -> t != null)
                .min(Comparator.naturalOrder())
                .orElse(Instant.now());
        long depositDeducted = resolveSeatedDepositDeduction(groupTableIds, earliestOpenedAt, finalAmount);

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

        UUID cashierId = resolveCashierId(authenticatedCashierId);
        Instant now = Instant.now();

        // 6. Tạo & lưu Hóa đơn (bills), Chi tiết hóa đơn (bill_items) và Giao dịch (payments)
        String billCode = generateBillCode(now);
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
                .status("PAID")
                .cashierId(cashierId)
                .approvedDiscountBy(request.approvedDiscountBy())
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

        PaymentEntity payment = PaymentEntity.builder()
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
        paymentRepository.save(payment);

        // 7. Đóng toàn bộ active orders của nhóm bàn sang COMPLETED
        for (OrderEntity ord : distinctActiveOrders) {
            ord.setStatus("COMPLETED");
            ord.setFinalAmount(ord.getId().equals(primaryOrder.getId()) ? finalAmount : 0L);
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
            tableRepository.findById(tid).ifPresent(tbl -> {
                tbl.setStatus("CLEANING");
                tbl.setOccupiedAt(null);
                tbl.setUpdatedAt(now);
                tableRepository.save(tbl);
            });
        }

        // 10. Cập nhật doanh thu vào ca thu ngân đang mở (cash_shifts) nếu có
        updateOpenCashShiftSales(normalizedMethod, amountPaid, now);

        // 11. Phát sự kiện STOMP TABLE_SETTLED sau khi transaction commit
        publishTableSettledEventAfterCommit(masterTable, settledTableIds, savedBill, amountPaid, now);

        log.info("Settled table={} billCode={} final={}VND deposit={}VND paid={}VND method={}",
                masterTable.getTableNumber(), billCode, finalAmount, depositDeducted, amountPaid, normalizedMethod);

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

    private PosSettlementDtos.SettlementResponse rebuildSettlementResponseFromPayment(
            PaymentEntity payment,
            UUID fallbackTableId
    ) {
        BillEntity bill = billRepository.findById(payment.getBillId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR, "Không tìm thấy hóa đơn gắn với giao dịch idempotent."));
        OrderEntity order = orderRepository.findById(bill.getOrderId()).orElse(null);
        UUID tableId = order != null ? order.getTableId() : fallbackTableId;
        TableEntity table = tableId != null ? tableRepository.findById(tableId).orElse(null) : null;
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

        long depositDeducted = Math.max(0L, bill.getFinalAmount() - payment.getAmount());

        return new PosSettlementDtos.SettlementResponse(
                bill.getId(),
                bill.getBillCode(),
                bill.getOrderId(),
                tableId,
                tableNumber,
                tableId != null ? List.of(tableId) : List.of(),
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

    private long resolveSeatedDepositDeduction(Set<UUID> groupTableIds, Instant earliestOpenedAt, long maxCap) {
        if (groupTableIds.isEmpty()) {
            return 0L;
        }
        Instant windowStart = earliestOpenedAt.minus(Duration.ofHours(4));
        List<TableReservationEntity> seatedReservations = tableReservationRepository.findRecentByTableIdsAndStatus(
                groupTableIds, ReservationStatus.SEATED, windowStart);

        if (seatedReservations.isEmpty()) {
            return 0L;
        }

        // Lấy đơn SEATED gần nhất của từng bàn để tránh khấu trừ trùng nếu bàn có nhiều lượt đặt
        Map<UUID, Long> latestDepositByTable = new LinkedHashMap<>();
        for (TableReservationEntity res : seatedReservations) {
            if (res.getTable() == null || res.getTable().getId() == null) {
                continue;
            }
            UUID tid = res.getTable().getId();
            if (!latestDepositByTable.containsKey(tid) && res.getDepositAmount() != null && res.getDepositAmount() > 0) {
                latestDepositByTable.put(tid, res.getDepositAmount());
            }
        }

        long totalDeposit = latestDepositByTable.values().stream().mapToLong(Long::longValue).sum();
        return Math.min(maxCap, Math.max(0L, totalDeposit));
    }

    private void updateOpenCashShiftSales(String paymentMethod, long amountPaid, Instant now) {
        cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN").ifPresent(shift -> {
            if (amountPaid > 0L) {
                if ("CASH".equals(paymentMethod)) {
                    shift.setClosingCashSystem((shift.getClosingCashSystem() != null ? shift.getClosingCashSystem() : 0L) + amountPaid);
                } else if ("VIETQR".equals(paymentMethod)) {
                    shift.setTotalVietqrSales((shift.getTotalVietqrSales() != null ? shift.getTotalVietqrSales() : 0L) + amountPaid);
                } else if ("POS_CARD".equals(paymentMethod)) {
                    shift.setTotalCardSales((shift.getTotalCardSales() != null ? shift.getTotalCardSales() : 0L) + amountPaid);
                }
            }
            shift.setTotalOrdersSettled((shift.getTotalOrdersSettled() != null ? shift.getTotalOrdersSettled() : 0) + 1);
            shift.setUpdatedAt(now);
            cashShiftRepository.save(shift);
        });
    }

    private UUID resolveCashierId(UUID authenticatedCashierId) {
        if (authenticatedCashierId != null) {
            return authenticatedCashierId;
        }
        List<UserEntity> cashiers = userRepository.findAllByRoleCodeAndDeletedAtIsNull("CASHIER");
        if (!cashiers.isEmpty()) {
            return cashiers.get(0).getId();
        }
        List<UserEntity> owners = userRepository.findAllByRoleCodeAndDeletedAtIsNull("OWNER");
        if (!owners.isEmpty()) {
            return owners.get(0).getId();
        }
        throw new ResponseStatusException(
                HttpStatus.UNAUTHORIZED, "Không xác định được tài khoản Thu ngân thực hiện thanh toán.");
    }

    private String normalizePaymentMethod(String rawMethod) {
        if (rawMethod == null || rawMethod.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Phương thức thanh toán không được để trống.");
        }
        return switch (rawMethod.trim().toUpperCase(Locale.ROOT)) {
            case "CASH" -> "CASH";
            case "VIETQR" -> "VIETQR";
            case "CARD", "POS_CARD" -> "POS_CARD";
            case "VOUCHER" -> "VOUCHER";
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Phương thức thanh toán không hợp lệ: " + rawMethod + " (chỉ hỗ trợ CASH, VIETQR, CARD/POS_CARD, VOUCHER).");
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

    private String generateBillCode(Instant now) {
        String suffix = UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT);
        return "HD-" + BILL_CODE_TS_FORMATTER.format(now) + "-" + suffix;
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
