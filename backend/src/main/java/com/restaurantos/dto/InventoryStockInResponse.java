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
public class InventoryStockInResponse {
    private UUID itemId;
    private BigDecimal newStock;
    private Long newCostPerUnit;
    private BigDecimal balanceAfter;
    private UUID transactionId;
}
