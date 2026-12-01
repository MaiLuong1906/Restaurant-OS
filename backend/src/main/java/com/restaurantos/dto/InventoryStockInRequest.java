package com.restaurantos.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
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
public class InventoryStockInRequest {

    @NotNull(message = "itemId không được để trống")
    private UUID itemId;

    @NotNull(message = "Số lượng nhập không được để trống")
    @Positive(message = "Số lượng nhập phải lớn hơn 0")
    @DecimalMin(value = "0.001", message = "Số lượng nhập tối thiểu là 0.001")
    @Digits(integer = 9, fraction = 3, message = "Số lượng nhập vượt quá giới hạn cho phép")
    private BigDecimal quantity;

    @NotNull(message = "Đơn giá nhập không được để trống")
    @Min(value = 0, message = "Đơn giá nhập không được âm")
    private Long unitCost;

    private UUID supplierId;

    private String notes;

    @NotBlank(message = "idempotencyKey không được để trống")
    @Size(max = 100, message = "idempotencyKey không được vượt quá 100 ký tự")
    private String idempotencyKey;
}
