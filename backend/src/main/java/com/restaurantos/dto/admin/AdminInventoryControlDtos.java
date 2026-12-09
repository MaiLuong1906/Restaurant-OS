package com.restaurantos.dto.admin;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * DTOs cho Kiểm kê kho định kỳ (>2% lập biên bản - UC_MGR_08) & Biên bản trả hàng NCC (UC_MGR_07 extend).
 */
public final class AdminInventoryControlDtos {

    private AdminInventoryControlDtos() {}

    public record CreateRawAuditRequest(
            @NotNull(message = "inventoryItemId không được để trống")
            UUID inventoryItemId,
            @NotNull(message = "Số lượng thực tế không được để trống")
            @DecimalMin(value = "0.0", message = "Số lượng thực tế không được âm")
            BigDecimal actualQuantity,
            String discrepancyReport,
            String idempotencyKey
    ) {}

    public record RawAuditResponse(
            UUID id,
            String auditCode,
            UUID inventoryItemId,
            String itemName,
            String unit,
            BigDecimal theoreticalQuantity,
            BigDecimal actualQuantity,
            BigDecimal varianceQuantity,
            BigDecimal variancePercent,
            Long costImpactVnd,
            String discrepancyReport,
            String status, // COMPLETED, FLAGGED
            String auditedByName,
            Instant createdAt
    ) {}

    public record CreatePoReturnNoteRequest(
            @NotNull(message = "purchaseOrderId không được để trống")
            UUID purchaseOrderId,
            @NotNull(message = "inventoryItemId không được để trống")
            UUID inventoryItemId,
            @NotNull(message = "Số lượng trả lại không được để trống")
            @DecimalMin(value = "0.001", message = "Số lượng trả lại phải > 0")
            BigDecimal returnedQuantity,
            @NotNull(message = "Đơn giá không được để trống")
            @Min(value = 0, message = "Đơn giá không được âm")
            Long unitCostVnd,
            @NotBlank(message = "Bắt buộc nhập lý do trả hàng nhà cung cấp")
            String reason,
            String evidenceImageUrl,
            String idempotencyKey
    ) {}

    public record PoReturnNoteResponse(
            UUID id,
            String returnCode,
            UUID purchaseOrderId,
            String poCode,
            UUID supplierId,
            String supplierName,
            UUID inventoryItemId,
            String itemName,
            String unit,
            BigDecimal returnedQuantity,
            Long unitCostVnd,
            Long debtOffsetVnd,
            String reason,
            String evidenceImageUrl,
            String createdByName,
            Instant createdAt
    ) {}
}
