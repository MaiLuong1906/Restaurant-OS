package com.restaurantos.dto.admin;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTOs cho Dashboard KPI vận hành và Giám sát SLA bếp KDS (UC_MGR_03, UC_MGR_04, UC_MGR_05).
 */
public final class AdminDashboardDtos {

    private AdminDashboardDtos() {}

    public record PendingApprovalItem(
            UUID id,
            String type, // CASH_SHIFT_DISCREPANCY, LEAVE_REQUEST, LOW_STOCK, OVERDUE_KDS
            String title,
            String subtitle,
            String severity, // HIGH, MEDIUM, LOW
            Long amountVnd,
            String linkHref,
            Instant createdAt
    ) {}

    public record RecentOrderRow(
            UUID id,
            String code,
            String tableNumber,
            String itemsSummary,
            String paymentMethod,
            Long subtotal,
            Long taxAmount,
            Long totalAmount,
            String status,
            Instant createdAt
    ) {}

    public record DashboardSummaryResponse(
            String period, // live, week, month
            Long revenue,
            Integer orderCount,
            Long avgOrderValue,
            Long voidLossAmount,
            Double voidRatePercent,
            Integer occupiedTables,
            Integer totalTables,
            Integer pendingApprovalsCount,
            List<PendingApprovalItem> pendingApprovals,
            List<RecentOrderRow> recentOrders
    ) {}

    public record KdsSlaItemRow(
            UUID orderItemId,
            UUID orderId,
            String orderCode,
            String tableNumber,
            String dishName,
            String portionName,
            Integer quantity,
            String status, // WAITING, READY
            Long elapsedMinutes,
            String slaLevel, // GREEN (<=8m), YELLOW (9-14m), RED (>=15m)
            Boolean isExpedited,
            String allergyNote,
            Instant createdAt
    ) {}

    public record KdsSlaMonitorResponse(
            Integer totalActiveItems,
            Integer greenCount,
            Integer yellowCount,
            Integer redCount,
            Double avgWaitMinutes,
            List<KdsSlaItemRow> items
    ) {}
}
