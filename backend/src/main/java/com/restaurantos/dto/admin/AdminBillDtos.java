package com.restaurantos.dto.admin;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTOs cho phân hệ Quản lý Hóa đơn, Hủy món & Hoàn tiền (UC_MGR_04, UC_MGR_05).
 * Mọi giá trị tiền tệ đều là số nguyên VND (Long).
 */
public final class AdminBillDtos {

    private AdminBillDtos() {}

    public record BillItemSnapshot(
            UUID orderItemId,
            UUID dishId,
            String dishName,
            String portionName,
            Integer quantity,
            Long unitPrice,
            Long lineTotal,
            String status
    ) {}

    public record AdminBillResponse(
            UUID id,
            UUID orderId,
            String orderCode,
            String billCode,
            String tableNumber,
            String cashierName,
            String paymentMethod,
            String status, // UNPAID, PAID, REFUNDED, CANCELLED
            Long subtotal,
            Long discountAmount,
            String discountReason,
            Long taxAmount,
            Long serviceCharge,
            Long finalAmount,
            Long refundAmount,
            String voidReason,
            String voidedByName,
            Instant voidedAt,
            Instant paidAt,
            Instant createdAt,
            List<BillItemSnapshot> items
    ) {}

    public record AdminBillsSummaryResponse(
            Long totalRevenue,
            Long totalRefundedOrVoided,
            Integer paidCount,
            Integer unpaidCount,
            Integer voidOrRefundCount,
            Long avgBillValue,
            List<AdminBillResponse> bills,
            Integer page,
            Integer size,
            Long totalElements,
            Integer totalPages
    ) {}

    public record VoidOrRefundBillRequest(
            @NotBlank(message = "Bắt buộc nhập lý do hủy/hoàn hóa đơn")
            String reason,
            @NotBlank(message = "Bắt buộc nhập mã PIN Quản lý để phê duyệt")
            String managerPin,
            @Min(value = 0, message = "Số tiền hoàn không được âm")
            Long refundAmount,
            Boolean recordAsWastage,
            String idempotencyKey
    ) {}

    public record ApproveItemVoidRequest(
            @NotNull(message = "Số lượng hủy không được để trống")
            @Min(value = 1, message = "Số lượng hủy phải >= 1")
            Integer quantityVoided,
            @NotBlank(message = "Bắt buộc nhập lý do hủy món")
            String reason,
            @NotBlank(message = "Bắt buộc nhập mã PIN Quản lý để phê duyệt")
            String managerPin,
            Boolean wasted,
            String idempotencyKey
    ) {}

    public record VoidItemResponse(
            UUID voidId,
            UUID orderItemId,
            String dishName,
            Integer quantityVoided,
            Boolean wasted,
            String reason,
            String approvedByName,
            Instant approvedAt
    ) {}
}
