package com.restaurantos.dto.pos;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.Map;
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
            Map<String, Integer> openingDenominations,
            String notes,
            String idempotencyKey
    ) {
        public OpenShiftRequest(Long openingCash, String notes, String idempotencyKey) {
            this(openingCash, null, notes, idempotencyKey);
        }
    }

    public record RecordPayoutRequest(
            UUID shiftId,
            @NotNull(message = "Số tiền chi nội bộ không được để trống")
            @Min(value = 1, message = "Số tiền chi nội bộ phải lớn hơn 0 VND")
            Long amount,
            @NotBlank(message = "Bắt buộc nhập ghi chú lý do chi tiền nội bộ")
            String note,
            String spenderName,
            String receiptImageUrl,
            String managerApprovalToken,
            String idempotencyKey
    ) {
        public RecordPayoutRequest(UUID shiftId, Long amount, String note, String spenderName, String receiptImageUrl, String idempotencyKey) {
            this(shiftId, amount, note, spenderName, receiptImageUrl, null, idempotencyKey);
        }
    }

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
            Map<String, Integer> closingDenominations,
            String discrepancyReason,
            String idempotencyKey
    ) {
        public SettleShiftRequest(UUID shiftId, Long actualCountedCash, String discrepancyReason, String idempotencyKey) {
            this(shiftId, actualCountedCash, null, discrepancyReason, idempotencyKey);
        }
    }

    public record ApproveShiftRequest(
            String approvalNote
    ) {}

    public record RecordDrawerEventRequest(
            UUID shiftId,
            String eventType,
            @NotBlank(message = "Bắt buộc nhập lý do mở két tiền thủ công")
            String reason,
            String managerApprovalToken,
            String idempotencyKey
    ) {}

    public record CashDrawerEventResponse(
            UUID id,
            UUID shiftId,
            String eventType,
            String reason,
            String actorName,
            String approverName,
            String idempotencyKey,
            Instant createdAt
    ) {}

    public record PreCloseCheckResponse(
            UUID shiftId,
            int openTablesCount,
            int pendingPayoutsCount,
            int unapprovedPayoutsCount,
            boolean canCloseCleanly,
            List<String> warnings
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
            boolean blindMode,
            UUID verifiedBy,
            String verifiedByName,
            String notes,
            Map<String, Integer> openingDenominations,
            Map<String, Integer> closingDenominations,
            List<CashPayoutResponse> payoutLogs,
            List<CashDrawerEventResponse> drawerEvents
    ) {}
}
