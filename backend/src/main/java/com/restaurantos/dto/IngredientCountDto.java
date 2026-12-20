package com.restaurantos.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Kiểm đếm cuối ca phía bếp: nguyên liệu + bán thành phẩm (không đếm món nấu theo order). */
public class IngredientCountDto {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item {
        private UUID id;
        private String name;
        private String unit;
        private String itemType; // RAW | PREPPED
        private BigDecimal currentStock;
        private BigDecimal minimumThreshold;
        private Integer shelfLifeHours;
        private BigDecimal openingStock;
        private BigDecimal importedToday;
        private BigDecimal consumedToday;
        private BigDecimal wastedToday;
        private BigDecimal adjustmentToday;
        private BigDecimal theoreticalStock;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateRequest {
        @NotEmpty(message = "Danh sách kiểm đếm không được để trống")
        @Valid
        private List<Input> items;
        private String countedBy;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Input {
        @NotNull(message = "inventoryItemId không được để trống")
        private UUID inventoryItemId;
        @NotNull(message = "actualStock không được để trống")
        @DecimalMin(value = "0", message = "Số thực tế phải >= 0")
        private BigDecimal actualStock;
        private String reason;
        private String actionOnExcess; // CARRY_FORWARD | DISCARD
        private String expiresAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Result {
        private Instant countedAt;
        private String countedBy;
        private int totalItems;
        private int discrepancies;
        private List<ResultItem> items;
        private List<DishPortionResult> dishPortions;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResultItem {
        private UUID inventoryItemId;
        private String name;
        private String unit;
        private BigDecimal theoreticalStock;
        private BigDecimal actualStock;
        private BigDecimal variance;
        private String actionOnExcess;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DishPortionResult {
        private UUID dishId;
        private String dishName;
        private int portions;
        private boolean isAvailable;
    }
}
