package com.restaurantos.dto.pos;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTOs cho nghiệp vụ Thanh toán & Quyết toán tại quầy (UC_CASH_04).
 * Tất cả giá trị tiền tệ đều là số nguyên VND (Long).
 */
public final class PosSettlementDtos {

    private PosSettlementDtos() {}

    public record SettleTableRequest(
            String method,           // CASH, VIETQR, CARD / POS_CARD, VOUCHER
            Long cashReceived,       // Tiền khách đưa (bắt buộc >= cần thu khi method = CASH)
            Long discountAmount,     // Số tiền chiết khấu VND (>= 0)
            String discountReason,   // Nhãn / lý do chiết khấu
            UUID approvedDiscountBy, // UUID Quản lý phê duyệt nếu vượt trần thu ngân (tùy chọn)
            Boolean printEscPos,     // In phiếu ESC/POS
            Boolean openCashDrawer,  // Kích hoạt mở két tiền
            String idempotencyKey    // Khóa lũy kế chống thanh toán đúp
    ) {}

    public record SettledBillItemDto(
            UUID orderItemId,
            String dishName,
            int quantity,
            Long unitPrice,
            Long amount
    ) {}

    public record SettlementResponse(
            UUID billId,
            String billCode,
            UUID orderId,
            UUID tableId,
            String tableNumber,
            List<UUID> settledTableIds,
            Long subtotal,
            Long discountAmount,
            String discountReason,
            Long taxAmount,
            Long serviceCharge,
            Long finalAmount,
            Long depositDeducted,
            Long amountPaid,
            String paymentMethod,
            Long tenderedAmount,
            Long changeAmount,
            String idempotencyKey,
            Instant paidAt,
            List<SettledBillItemDto> items
    ) {}

    public record HardwareAckRequest(
            String reason,
            String receiptNo,
            String tableLabel,
            String idempotencyKey
    ) {}

    public record HardwareAckResponse(
            String action,
            boolean acknowledged,
            String idempotencyKey,
            Instant timestamp
    ) {}
}
