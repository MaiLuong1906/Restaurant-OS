package com.restaurantos.common.dto.bom;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTO phục vụ thiết lập công thức định lượng BOM, tính giá vốn VND và ngưỡng tồn kho an toàn (UC_OWN_03).
 */
public final class BomDtos {

    private BomDtos() {
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BomIngredientDto {
        private UUID recipeId;
        private UUID inventoryItemId;
        private String inventoryCode;
        private String inventoryName;
        private String unit;
        private BigDecimal quantityRequired;
        private BigDecimal wastageRate;
        private BigDecimal effectiveQuantity;
        private Long costPerUnit;
        private Long lineCost;
        private BigDecimal currentStock;
        private BigDecimal minimumThreshold;
        private String stockStatus;
        private Integer maxServingsFromIngredient;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DishBomResponse {
        private UUID dishId;
        private String dishName;
        private Long dishPrice;
        private Boolean isAvailable;
        private Boolean isCombo;
        private Boolean autoStockoutLock;
        private List<BomIngredientDto> ingredients;
        private Long totalCostVnd;
        private Long grossProfitVnd;
        private BigDecimal foodCostPercent;
        private Integer maxAvailableServings;
        private Boolean hasLowStockWarning;
        private Instant updatedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BomIngredientInput {
        @NotNull(message = "inventoryItemId không được để trống")
        private UUID inventoryItemId;

        @NotNull(message = "Định lượng nguyên liệu không được để trống")
        @DecimalMin(value = "0.001", message = "Định lượng nguyên liệu phải lớn hơn 0")
        private BigDecimal quantityRequired;

        @DecimalMin(value = "0.00", message = "Tỷ lệ hao hụt không được âm")
        @DecimalMax(value = "100.00", message = "Tỷ lệ hao hụt không vượt quá 100%")
        private BigDecimal wastageRate;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpdateDishBomRequest {
        private Boolean autoStockoutLock;

        @NotNull(message = "Danh sách nguyên liệu không được null")
        @Valid
        private List<BomIngredientInput> ingredients;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpdateInventoryThresholdRequest {
        @NotNull(message = "Ngưỡng tồn kho tối thiểu không được để trống")
        @DecimalMin(value = "0.000", message = "Ngưỡng tồn kho tối thiểu không được âm")
        private BigDecimal minimumThreshold;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class InventoryThresholdResponse {
        private UUID inventoryItemId;
        private String name;
        private String unit;
        private BigDecimal currentStock;
        private BigDecimal minimumThreshold;
        private String stockStatus;
        private Instant updatedAt;
    }
}
