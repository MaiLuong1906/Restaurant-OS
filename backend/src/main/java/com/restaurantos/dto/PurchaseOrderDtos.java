package com.restaurantos.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class PurchaseOrderDtos {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreatePurchaseOrderRequest {
        @NotNull(message = "supplierId không được để trống")
        private UUID supplierId;

        @NotEmpty(message = "Danh sách nguyên liệu không được để trống")
        @Valid
        private List<CreatePurchaseOrderItemRequest> items;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreatePurchaseOrderItemRequest {
        @NotNull(message = "itemId không được để trống")
        private UUID itemId;

        @NotNull(message = "Số lượng đặt không được để trống")
        @Positive(message = "Số lượng đặt phải lớn hơn 0")
        @DecimalMin(value = "0.001", message = "Số lượng đặt tối thiểu là 0.001")
        @Digits(integer = 9, fraction = 3, message = "Số lượng đặt vượt quá giới hạn cho phép")
        private BigDecimal quantityOrdered;

        @NotNull(message = "Đơn giá không được để trống")
        @Min(value = 0, message = "Đơn giá không được âm")
        private Long unitCost;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReceivePurchaseOrderRequest {
        @NotEmpty(message = "Danh sách nhận hàng không được để trống")
        @Valid
        private List<ReceivePurchaseOrderItemRequest> items;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReceivePurchaseOrderItemRequest {
        @NotNull(message = "itemId không được để trống")
        private UUID itemId;

        @NotNull(message = "Số lượng nhận không được để trống")
        @DecimalMin(value = "0", message = "Số lượng nhận không được âm")
        @Digits(integer = 9, fraction = 3, message = "Số lượng nhận vượt quá giới hạn cho phép")
        private BigDecimal quantityReceived;

        @NotBlank(message = "qualityStatus không được để trống")
        private String qualityStatus;

        private String rejectionReason;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PurchaseOrderResponse {
        private UUID id;
        private String poCode;
        private UUID supplierId;
        private String supplierName;
        private Long totalCost;
        private String status;
        private UUID orderedBy;
        private UUID receivedBy;
        private Instant receivedAt;
        private List<PurchaseOrderItemResponse> items;
        private Instant createdAt;
        private Instant updatedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PurchaseOrderItemResponse {
        private UUID id;
        private UUID itemId;
        private String itemName;
        private String unit;
        private BigDecimal quantityOrdered;
        private BigDecimal quantityReceived;
        private Long unitCost;
        private String qualityStatus;
        private String rejectionReason;
    }
}
