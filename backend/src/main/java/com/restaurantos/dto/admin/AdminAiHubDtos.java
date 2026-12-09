package com.restaurantos.dto.admin;

import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTOs cho AI Dự báo nhu cầu & Tự tạo PO (UC_OWN_10) và Phân tích cảm xúc & Cảnh báo đỏ (UC_OWN_11).
 */
public final class AdminAiHubDtos {

    private AdminAiHubDtos() {}

    public record IngredientForecastRow(
            UUID inventoryItemId,
            String itemName,
            String unit,
            UUID preferredSupplierId,
            String supplierName,
            BigDecimal currentStock,
            BigDecimal minThreshold,
            BigDecimal projected7DayDemand,
            BigDecimal recommendedReorderQty,
            Long unitCostVnd,
            Long estimatedReorderCostVnd,
            String urgency // CRITICAL, RECOMMENDED, SUFFICIENT
    ) {}

    public record DemandForecastResponse(
            String factor, // normal, rain, weekend, holiday
            Double multiplier,
            Integer horizonDays,
            Integer itemsNeedingReorder,
            Integer unassignedSupplierCount,
            Long totalEstimatedPoVnd,
            List<IngredientForecastRow> items
    ) {}

    public record GeneratedPoSummary(
            UUID purchaseOrderId,
            String poCode,
            String supplierName,
            Integer itemCount,
            Long totalAmountVnd
    ) {}

    public record AutoPoGenerationResponse(
            Integer createdPoCount,
            Long totalAmountVnd,
            List<GeneratedPoSummary> purchaseOrders
    ) {}

    public record ReviewSentimentItem(
            UUID id,
            UUID orderId,
            String customerName,
            String customerPhone,
            Integer ratingStars,
            Integer foodQualityScore,
            Integer serviceScore,
            String comment,
            String sentimentLabel, // POSITIVE, NEUTRAL, NEGATIVE
            List<String> topics,
            Boolean isRedAlert,
            String managerResponse,
            Instant resolvedAt,
            Instant createdAt
    ) {}

    public record SentimentDashboardResponse(
            Integer totalReviews,
            Double avgRating,
            Integer positiveCount,
            Integer neutralCount,
            Integer negativeCount,
            Integer unresolvedRedAlertsCount,
            Map<String, Integer> topicCounts,
            List<ReviewSentimentItem> reviews
    ) {}

    public record RespondReviewRequest(
            @NotBlank(message = "Nội dung phản hồi xử lý không được để trống")
            String managerResponse
    ) {}
}
