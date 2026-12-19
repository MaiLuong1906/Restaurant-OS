package com.restaurantos.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreateWastageRequest {

    @NotNull(message = "dishId không được để trống")
    private UUID dishId;

    @NotNull(message = "Số lượng hao hụt không được để trống")
    @Min(value = 1, message = "Số lượng hao hụt phải >= 1")
    private Integer quantity;

    @NotBlank(message = "Lý do hao hụt không được để trống")
    private String reason;

    private String note;
}
