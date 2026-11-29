package com.restaurantos.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreateStockCountRequest {

    @NotEmpty(message = "Danh sách kiểm kho không được để trống")
    @Valid
    private List<StockCountItemInput> items;

    private String countedBy;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StockCountItemInput {
        @NotNull(message = "itemId không được để trống")
        private UUID itemId;

        @NotNull(message = "actualPortions không được để trống")
        @Min(value = 0, message = "actualPortions phải >= 0")
        private Integer actualPortions;

        private String reason;
    }
}
