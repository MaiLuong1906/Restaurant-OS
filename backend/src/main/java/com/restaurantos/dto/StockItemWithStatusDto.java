package com.restaurantos.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockItemWithStatusDto {
    private UUID id;
    private String name;
    private Integer portions;
    private Boolean manualOut;
    private Boolean autoOut;
    private Integer bom;
    private Boolean batchCooked;
    private String status; // "đủ" | "sắp hết" | "hết"
}
