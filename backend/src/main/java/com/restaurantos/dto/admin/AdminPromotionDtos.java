package com.restaurantos.dto.admin;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * DTOs cho Cấu hình Khuyến mãi, Happy Hour & Chiết khấu giỏ hàng (UC_OWN_08).
 */
public final class AdminPromotionDtos {

    private AdminPromotionDtos() {}

    public record PromotionResponse(
            UUID id,
            String code,
            String name,
            String campaignType, // HAPPY_HOUR, CART_DISCOUNT, COMBO_DEAL
            String discountType, // PERCENT, FIXED_VND
            Long discountValue,
            Long minOrderVnd,
            Long maxDiscountVnd,
            Long budgetCapVnd,
            Long budgetUsedVnd,
            LocalTime startTime,
            LocalTime endTime,
            String activeDaysJson,
            String targetCategoriesJson,
            Instant validFrom,
            Instant validTo,
            Boolean isActive,
            Instant createdAt
    ) {}

    public record UpsertPromotionRequest(
            @NotBlank(message = "Mã khuyến mãi không được để trống")
            String code,
            @NotBlank(message = "Tên chương trình khuyến mãi không được để trống")
            String name,
            @NotBlank(message = "Loại chiến dịch không được để trống")
            String campaignType,
            @NotBlank(message = "Kiểu giảm giá không được để trống")
            String discountType,
            @NotNull(message = "Giá trị giảm không được để trống")
            @Min(value = 1, message = "Giá trị giảm phải > 0")
            Long discountValue,
            @Min(value = 0) Long minOrderVnd,
            @Min(value = 0) Long maxDiscountVnd,
            @Min(value = 0) Long budgetCapVnd,
            LocalTime startTime,
            LocalTime endTime,
            List<String> activeDays,
            List<String> targetCategories,
            Instant validFrom,
            Instant validTo,
            Boolean isActive
    ) {}

    public record EvaluatePromotionRequest(
            @NotNull @Min(0) Long orderSubtotalVnd,
            List<String> categories,
            UUID orderId,
            String idempotencyKey
    ) {
        public EvaluatePromotionRequest(Long orderSubtotalVnd) {
            this(orderSubtotalVnd, List.of(), null, null);
        }

        public EvaluatePromotionRequest(Long orderSubtotalVnd, List<String> categories) {
            this(orderSubtotalVnd, categories, null, null);
        }
    }

    public record EvaluatePromotionResponse(
            Boolean applied,
            UUID promotionId,
            String promotionCode,
            String promotionName,
            Long discountAmountVnd,
            Long finalSubtotalVnd
    ) {}
}
