package com.restaurantos.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InventoryItemStockResponse {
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
}
