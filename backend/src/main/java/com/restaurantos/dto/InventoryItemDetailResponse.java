package com.restaurantos.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InventoryItemDetailResponse {
    private UUID id;
    private String code;
    private String name;
    private String unit;
    private BigDecimal currentStock;
    private BigDecimal minimumThreshold;
    private Long costPerUnit;
    private Long totalValue;
    private String status;
    private UUID preferredSupplierId;
    private String preferredSupplierName;
    private List<TransactionDto> recentTransactions;
    private List<BomDishDto> usedInDishes;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TransactionDto {
        private UUID id;
        private String transactionType;
        private BigDecimal quantityChange;
        private BigDecimal balanceAfter;
        private Long costPrice;
        private UUID referenceId;
        private String notes;
        private UUID performedBy;
        private Instant createdAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BomDishDto {
        private UUID dishId;
        private String dishName;
        private BigDecimal quantityRequired;
    }
}
