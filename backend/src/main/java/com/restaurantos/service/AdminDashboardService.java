package com.restaurantos.service;

import com.restaurantos.dto.admin.AdminDashboardDtos;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.CashShiftEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.LeaveRequestEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.PaymentEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.repository.BillRepository;
import com.restaurantos.repository.CashShiftRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.LeaveRequestRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.PaymentRepository;
import com.restaurantos.repository.TableRepository;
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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Dashboard KPI vận hành & Giám sát SLA bếp KDS cho Quản lý chi nhánh (UC_MGR_03).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminDashboardService {

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final BillRepository billRepository;
    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final TableRepository tableRepository;
    private final CashShiftRepository cashShiftRepository;
    private final LeaveRequestRepository leaveRequestRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    @Transactional(readOnly = true)
    public AdminDashboardDtos.DashboardSummaryResponse getDashboardSummary(String periodParam) {
        String period = periodParam != null ? periodParam.trim().toLowerCase(Locale.ROOT) : "live";
        Instant now = Instant.now();
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        Instant from = switch (period) {
            case "week" -> today.minusDays(6).atStartOfDay(RESTAURANT_ZONE).toInstant();
            case "month" -> today.withDayOfMonth(1).atStartOfDay(RESTAURANT_ZONE).toInstant();
            default -> today.atStartOfDay(RESTAURANT_ZONE).toInstant();
        };

        List<BillEntity> bills = billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(from, now);

        long paidRevenue = bills.stream()
                .filter(b -> "PAID".equalsIgnoreCase(b.getStatus()))
                .mapToLong(b -> safeLong(b.getFinalAmount()))
                .sum();
        int paidBillCount = (int) bills.stream().filter(b -> "PAID".equalsIgnoreCase(b.getStatus())).count();
        long voidLoss = bills.stream()
                .filter(b -> "REFUNDED".equalsIgnoreCase(b.getStatus()))
                .mapToLong(b -> safeLong(b.getRefundAmount()) > 0 ? safeLong(b.getRefundAmount()) : safeLong(b.getFinalAmount()))
                .sum();

        // Chỉ tính doanh thu thực nhận từ hóa đơn PAID, tuyệt đối không fallback sang đơn chưa thanh toán
        int orderCount = paidBillCount;
        long revenue = paidRevenue;
        long avgOrderValue = orderCount > 0 ? Math.round((double) revenue / orderCount) : 0L;
        double voidRate = (revenue + voidLoss) > 0
                ? Math.round(((double) voidLoss * 1000.0) / (revenue + voidLoss)) / 10.0
                : 0.0;

        List<TableEntity> allTables = tableRepository.findAll();
        int totalTables = allTables.size();
        int occupiedTables = (int) allTables.stream()
                .filter(t -> "SERVING".equalsIgnoreCase(t.getStatus()) || "BILLING".equalsIgnoreCase(t.getStatus()))
                .count();

        // Tổng hợp hàng chờ phê duyệt thực tế từ các bảng
        List<AdminDashboardDtos.PendingApprovalItem> approvals = new ArrayList<>();

        for (CashShiftEntity shift : cashShiftRepository.findByStatusOrderByStartTimeDesc("PENDING_APPROVAL")) {
            approvals.add(new AdminDashboardDtos.PendingApprovalItem(
                    shift.getId(),
                    "CASH_SHIFT_DISCREPANCY",
                    "Duyệt chốt ca lệch két tiền",
                    shift.getDiscrepancyReason() != null ? shift.getDiscrepancyReason() : "Ca thu ngân có chênh lệch tiền mặt cần ký duyệt",
                    "HIGH",
                    shift.getDiscrepancy(),
                    "/cash",
                    shift.getEndTime() != null ? shift.getEndTime() : shift.getCreatedAt()
            ));
        }

        for (LeaveRequestEntity leave : leaveRequestRepository.findByStatusOrderByCreatedAtDesc("PENDING")) {
            approvals.add(new AdminDashboardDtos.PendingApprovalItem(
                    leave.getId(),
                    "LEAVE_REQUEST",
                    "Đơn xin nghỉ phép (" + leave.getType() + ")",
                    leave.getReason() != null ? leave.getReason() : "Nhân sự gửi đơn nghỉ phép chờ duyệt",
                    "MEDIUM",
                    null,
                    "/roster",
                    leave.getCreatedAt() != null ? leave.getCreatedAt().toInstant() : now
            ));
        }

        for (InventoryItemEntity inv : inventoryItemRepository.findAll()) {
            BigDecimal qty = inv.getCurrentStock() != null ? inv.getCurrentStock() : BigDecimal.ZERO;
            BigDecimal min = inv.getMinimumThreshold() != null ? inv.getMinimumThreshold() : BigDecimal.ZERO;
            if (min.compareTo(BigDecimal.ZERO) > 0 && qty.compareTo(min) <= 0) {
                approvals.add(new AdminDashboardDtos.PendingApprovalItem(
                        inv.getId(),
                        "LOW_STOCK",
                        "Cảnh báo tồn kho thấp: " + inv.getName(),
                        "Còn " + qty.stripTrailingZeros().toPlainString() + " " + inv.getUnit() + " (ngưỡng: " + min.stripTrailingZeros().toPlainString() + ")",
                        qty.compareTo(BigDecimal.ZERO) <= 0 ? "HIGH" : "MEDIUM",
                        null,
                        "/inventory",
                        inv.getUpdatedAt() != null ? inv.getUpdatedAt() : now
                ));
            }
        }

        // Đơn gần nhất (tối đa 15 đơn)
        List<OrderEntity> recentRaw = orderRepository.findTop20ByOrderByCreatedAtDesc().stream().limit(15).toList();
        Set<UUID> orderIds = recentRaw.stream().map(OrderEntity::getId).collect(Collectors.toSet());
        Set<UUID> tableIds = recentRaw.stream().map(OrderEntity::getTableId).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<UUID, String> tableNumberMap = tableIds.isEmpty()
                ? Map.of()
                : tableRepository.findAllById(tableIds).stream()
                        .collect(Collectors.toMap(TableEntity::getId, TableEntity::getTableNumber, (a, b) -> a));

        Map<UUID, List<OrderItemEntity>> itemsByOrder = orderIds.isEmpty()
                ? Map.of()
                : orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(orderIds).stream()
                        .collect(Collectors.groupingBy(OrderItemEntity::getOrderId));

        Map<UUID, BillEntity> latestBillByOrder = new LinkedHashMap<>();
        for (BillEntity b : bills) {
            latestBillByOrder.putIfAbsent(b.getOrderId(), b);
        }
        Set<UUID> billIds = latestBillByOrder.values().stream().map(BillEntity::getId).collect(Collectors.toSet());
        Map<UUID, List<PaymentEntity>> paymentsByBill = billIds.isEmpty()
                ? Map.of()
                : paymentRepository.findByBillIdIn(billIds).stream()
                        .collect(Collectors.groupingBy(PaymentEntity::getBillId));

        List<AdminDashboardDtos.RecentOrderRow> recentRows = recentRaw.stream().map(o -> {
            List<OrderItemEntity> items = itemsByOrder.getOrDefault(o.getId(), List.of());
            String summary = items.isEmpty()
                    ? "Chưa có món"
                    : items.stream()
                            .limit(3)
                            .map(i -> i.getQuantity() + "x " + i.getDishNameSnapshot())
                            .collect(Collectors.joining(", "))
                            + (items.size() > 3 ? " (+" + (items.size() - 3) + " món)" : "");
            BillEntity bill = latestBillByOrder.get(o.getId());
            String method = "—";
            if (bill != null) {
                List<PaymentEntity> pmts = paymentsByBill.getOrDefault(bill.getId(), List.of());
                method = pmts.isEmpty() ? "CASH" : pmts.get(0).getPaymentMethod();
            }
            long subtotal = bill != null ? safeLong(bill.getSubtotal()) : safeLong(o.getTotalAmount());
            long tax = bill != null ? safeLong(bill.getTaxAmount()) : 0L;
            long total = bill != null ? safeLong(bill.getFinalAmount()) : safeLong(o.getTotalAmount());
            String code = o.getOrderCode() != null ? o.getOrderCode() : o.getId().toString().substring(0, 8).toUpperCase(Locale.ROOT);

            return new AdminDashboardDtos.RecentOrderRow(
                    o.getId(),
                    code,
                    tableNumberMap.getOrDefault(o.getTableId(), "Bàn"),
                    summary,
                    method,
                    subtotal,
                    tax,
                    total,
                    bill != null ? bill.getStatus() : o.getStatus(),
                    o.getCreatedAt()
            );
        }).toList();

        return new AdminDashboardDtos.DashboardSummaryResponse(
                period,
                revenue,
                orderCount,
                avgOrderValue,
                voidLoss,
                voidRate,
                occupiedTables,
                totalTables,
                approvals.size(),
                approvals,
                recentRows
        );
    }

    /**
     * UC_MGR_03: Giám sát SLA & Điều phối bếp KDS.
     * Xanh (<= 8 phút), Vàng (9 - 14 phút), Đỏ (>= 15 phút).
     */
    @Transactional(readOnly = true)
    public AdminDashboardDtos.KdsSlaMonitorResponse getKdsSlaMonitor() {
        List<OrderItemEntity> activeItems = orderItemRepository.findActiveItems();
        if (activeItems.isEmpty()) {
            return new AdminDashboardDtos.KdsSlaMonitorResponse(0, 0, 0, 0, 0.0, List.of());
        }

        Set<UUID> orderIds = activeItems.stream().map(OrderItemEntity::getOrderId).collect(Collectors.toSet());
        Map<UUID, OrderEntity> orderMap = orderRepository.findAllById(orderIds).stream()
                .collect(Collectors.toMap(OrderEntity::getId, o -> o, (a, b) -> a));

        Set<UUID> tableIds = orderMap.values().stream().map(OrderEntity::getTableId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, String> tableNumberMap = tableIds.isEmpty()
                ? Map.of()
                : tableRepository.findAllById(tableIds).stream()
                        .collect(Collectors.toMap(TableEntity::getId, TableEntity::getTableNumber, (a, b) -> a));

        Instant now = Instant.now();
        List<AdminDashboardDtos.KdsSlaItemRow> rows = activeItems.stream().map(oi -> {
            boolean isReady = "READY".equalsIgnoreCase(oi.getStatus());
            Instant endClock = isReady && oi.getUpdatedAt() != null ? oi.getUpdatedAt() : now;
            long elapsedMinutes = Math.max(0L, Duration.between(oi.getCreatedAt(), endClock).toMinutes());
            // Chỉ đánh giá mức SLA bếp (GREEN/YELLOW/RED) cho món đang chờ chế biến (WAITING);
            // món READY đã nấu xong được gán nhãn READY để tránh tính nhầm lỗi chậm ra món của phục vụ vào SLA bếp.
            String slaLevel = isReady
                    ? "READY"
                    : (elapsedMinutes >= 15 ? "RED" : (elapsedMinutes >= 9 ? "YELLOW" : "GREEN"));
            OrderEntity order = orderMap.get(oi.getOrderId());
            String tableNumber = order != null && order.getTableId() != null
                    ? tableNumberMap.getOrDefault(order.getTableId(), "Bàn")
                    : "Bàn";
            String orderCode = order != null && order.getOrderCode() != null
                    ? order.getOrderCode()
                    : oi.getOrderId().toString().substring(0, 8).toUpperCase(Locale.ROOT);

            return new AdminDashboardDtos.KdsSlaItemRow(
                    oi.getId(),
                    oi.getOrderId(),
                    orderCode,
                    tableNumber,
                    oi.getDishNameSnapshot(),
                    oi.getPortionNameSnapshot(),
                    oi.getQuantity(),
                    oi.getStatus(),
                    elapsedMinutes,
                    slaLevel,
                    Boolean.TRUE.equals(oi.getIsExpedited()),
                    oi.getAllergyNote(),
                    oi.getCreatedAt()
            );
        })
        .sorted(Comparator.comparingLong(AdminDashboardDtos.KdsSlaItemRow::elapsedMinutes).reversed())
        .toList();

        int green = (int) rows.stream().filter(r -> "GREEN".equals(r.slaLevel())).count();
        int yellow = (int) rows.stream().filter(r -> "YELLOW".equals(r.slaLevel())).count();
        int red = (int) rows.stream().filter(r -> "RED".equals(r.slaLevel())).count();
        double avgWait = Math.round(rows.stream()
                .filter(r -> !"READY".equals(r.slaLevel()))
                .mapToLong(AdminDashboardDtos.KdsSlaItemRow::elapsedMinutes)
                .average()
                .orElse(0.0) * 10.0) / 10.0;

        return new AdminDashboardDtos.KdsSlaMonitorResponse(rows.size(), green, yellow, red, avgWait, rows);
    }

    /**
     * UC_MGR_03: Quản lý can thiệp ưu tiên nấu gấp một món đang chờ trên KDS.
     */
    @Transactional
    public AdminDashboardDtos.KdsSlaItemRow prioritizeKdsItem(UUID orderItemId) {
        OrderItemEntity item = orderItemRepository.findByIdForUpdate(orderItemId)
                .or(() -> orderItemRepository.findById(orderItemId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy món trên KDS: " + orderItemId));

        Instant now = Instant.now();
        item.setIsExpedited(true);
        item.setExpeditedAt(now);
        item.setNudgeCount((item.getNudgeCount() != null ? item.getNudgeCount() : 0) + 1);
        item.setLastNudgedAt(now);
        item.setUpdatedAt(now);
        orderItemRepository.save(item);

        SimpMessagingTemplate template = messagingTemplateProvider.getIfAvailable();
        if (template != null) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("action", "ITEM_NUDGED");
            payload.put("eventType", "MANAGER_EXPEDITE_ITEM");
            payload.put("orderItemId", item.getId());
            payload.put("orderId", item.getOrderId());
            payload.put("dishName", item.getDishNameSnapshot());
            payload.put("nudgeCount", item.getNudgeCount());
            payload.put("lastNudgedAt", now.toString());
            payload.put("isExpedited", true);
            payload.put("timestamp", now);

            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        template.convertAndSend("/topic/kds/orders", payload);
                    }
                });
            } else {
                template.convertAndSend("/topic/kds/orders", payload);
            }
        }

        long elapsed = Math.max(0L, Duration.between(item.getCreatedAt(), now).toMinutes());
        String slaLevel = elapsed >= 15 ? "RED" : (elapsed >= 9 ? "YELLOW" : "GREEN");
        OrderEntity order = orderRepository.findById(item.getOrderId()).orElse(null);
        String tableNumber = (order != null && order.getTableId() != null)
                ? tableRepository.findById(order.getTableId()).map(TableEntity::getTableNumber).orElse("Bàn")
                : "Bàn";

        return new AdminDashboardDtos.KdsSlaItemRow(
                item.getId(),
                item.getOrderId(),
                order != null && order.getOrderCode() != null ? order.getOrderCode() : item.getOrderId().toString().substring(0, 8),
                tableNumber,
                item.getDishNameSnapshot(),
                item.getPortionNameSnapshot(),
                item.getQuantity(),
                item.getStatus(),
                elapsed,
                slaLevel,
                true,
                item.getAllergyNote(),
                item.getCreatedAt()
        );
    }

    private long safeLong(Long value) {
        return value != null ? value : 0L;
    }
}
