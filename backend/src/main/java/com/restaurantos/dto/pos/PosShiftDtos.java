package com.restaurantos.dto.pos;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTOs cho nghiệp vụ Quản lý ca thu ngân, Chi tiền nội bộ & Đối soát chốt ca (UC_CASH_05).
 * Tất cả giá trị tiền tệ đều là số nguyên VND (Long).
 */
public final class PosShiftDtos {

    private PosShiftDtos() {}

    public record OpenShiftRequest(
            Long openingCash,
            String notes,
            String idempotencyKey
    ) {}

    public record RecordPayoutRequest(
            UUID shiftId,
            Long amount,
            String note,
            String idempotencyKey
    ) {}

    public record SettleShiftRequest(
            UUID shiftId,
            Long actualCountedCash,
            String discrepancyReason,
            String idempotencyKey
    ) {}

    public record CashPayoutResponse(
            UUID id,
            UUID shiftId,
            Long amount,
            String note,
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
            Long eWalletSales,
            Long qrAndCardSales,
            Integer totalOrdersSettled,
            Long totalRevenue,
            Long actualCountedCash,
            Long discrepancy,
            String discrepancyReason,
            String status, // OPEN, PENDING_APPROVAL, CLOSED
            String notes,
            List<CashPayoutResponse> payoutLogs
    ) {}
}
