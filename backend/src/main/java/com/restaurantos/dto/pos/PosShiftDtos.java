package com.restaurantos.dto.pos;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTOs cho nghiệp vụ Quản lý ca thu ngân, Chi tiền mặt khẩn cấp & Đối soát chốt ca (UC_CASH_05, UC_MGR_01, UC_MGR_06).
 * Tất cả giá trị tiền tệ đều là số nguyên VND (Long).
 */
public final class PosShiftDtos {

    private PosShiftDtos() {}

    public record OpenShiftRequest(
            @Min(value = 0, message = "Số dư tiền mặt đầu ca không được âm")
            Long openingCash,
            String notes,
            String idempotencyKey
    ) {}

    public record RecordPayoutRequest(
            UUID shiftId,
            @NotNull(message = "Số tiền chi nội bộ không được để trống")
            @Min(value = 1, message = "Số tiền chi nội bộ phải lớn hơn 0 VND")
            Long amount,
            @NotBlank(message = "Bắt buộc nhập ghi chú lý do chi tiền nội bộ")
            String note,
            String spenderName,
            String receiptImageUrl,
            String idempotencyKey
    ) {}

    public record ReconcilePayoutRequest(
            @NotNull(message = "Số tiền thực chi không được để trống")
            @Min(value = 0, message = "Số tiền thực chi không được âm")
            Long actualSpentAmount,
            String receiptImageUrl,
            String receiptStatus
    ) {}

    public record SettleShiftRequest(
            UUID shiftId,
            @NotNull(message = "Số tiền mặt kiểm đếm thực tế không được để trống")
            @Min(value = 0, message = "Số tiền mặt kiểm đếm thực tế không được âm")
            Long actualCountedCash,
            String discrepancyReason,
            String idempotencyKey
    ) {}

    public record ApproveShiftRequest(
            String approvalNote
    ) {}

    public record CashPayoutResponse(
            UUID id,
            UUID shiftId,
            Long amount,
            Long actualSpentAmount,
            String note,
            String spenderName,
            String receiptStatus,
            String receiptImageUrl,
            String approvedByName,
            String createdByName,
            String idempotencyKey,
            Instant createdAt
    ) {}

    public record CashShiftResponse(
            UUID id,
            UUID cashierId,
            String cashierName,
            Instant startTime,
            Instant endTime,
            Long openingCash,
            Long cashSales,
            Long depositCashCollected,
            Long cashRefundsOrPayouts,
            Long expectedCashInDrawer,
            Long bankTransferSales,
            Long cardSales,
            Long qrAndCardSales,
            Integer totalOrdersSettled,
            Long totalRevenue,
            Long actualCountedCash,
            Long discrepancy,
            String discrepancyReason,
            String status, // OPEN, PENDING_APPROVAL, CLOSED
            UUID verifiedBy,
            String verifiedByName,
            String notes,
            List<CashPayoutResponse> payoutLogs
    ) {}
}
