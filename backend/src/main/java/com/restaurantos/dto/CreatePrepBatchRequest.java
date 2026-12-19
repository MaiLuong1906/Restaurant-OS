package com.restaurantos.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreatePrepBatchRequest {

    @NotNull(message = "dishId không được để trống")
    private UUID dishId;

    @NotNull(message = "Số phần chế biến không được để trống")
    @Min(value = 1, message = "Số phần chế biến phải >= 1")
    private Integer portions;

    private BigDecimal rawKg;
    private BigDecimal preppedKg;

    public CreatePrepBatchRequest(UUID dishId, Integer portions) {
        this.dishId = dishId;
        this.portions = portions;
    }
}
