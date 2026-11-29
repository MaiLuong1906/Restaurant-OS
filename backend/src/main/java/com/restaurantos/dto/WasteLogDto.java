package com.restaurantos.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WasteLogDto {
    private UUID id;
    private UUID dishId;
    private String dishName;
    private Integer quantity;
    private String reason;
    private String note;
    private String idempotencyKey;
    private String recordedBy;
    private Instant recordedAt;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TodayWastageSummary {
        private List<WasteLogDto> items;
        private Integer totalQuantity;
        private Integer logCount;
        private Integer portionCount;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DishOptionDto {
        private UUID dishId;
        private String dishName;
        private Integer stockQuantity;
    }
}
