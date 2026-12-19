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
public class StockCountSessionDto {
    private UUID id;
    private Instant countedAt;
    private String countedBy;
    private List<StockCountItemDto> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StockCountItemDto {
        private UUID itemId;
        private Integer theoreticalPortions;
        private Integer actualPortions;
        private Integer variance;
        private String reason;
    }
}
