package com.restaurantos.dto.pos;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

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
            @NotBlank(message = "Phương thức thanh toán không được để trống")
            String method,                // CASH, VIETQR, CARD / POS_CARD
            @Min(value = 0, message = "Số tiền khách đưa không được âm")
            Long cashReceived,            // Tiền khách đưa (bắt buộc >= cần thu khi method = CASH)
            @Min(value = 0, message = "Số tiền chiết khấu không được âm")
            Long discountAmount,          // Số tiền chiết khấu VND (>= 0)
            String discountReason,        // Nhãn / lý do chiết khấu
            UUID approvedDiscountBy,      // UUID Quản lý phê duyệt nếu vượt trần thu ngân (phải khớp managerApprovalToken)
            String managerApprovalToken,  // Token MANAGER_APPROVAL từ /api/v1/auth/verify-manager-pin (bắt buộc khi vượt trần)
            Boolean printEscPos,          // Ghi nhận in phiếu ESC/POS
            Boolean openCashDrawer,       // Ghi nhận mở két tiền
            String idempotencyKey         // Khóa lũy kế chống thanh toán đúp
    ) {
        public SettleTableRequest(
                String method,
                Long cashReceived,
                Long discountAmount,
                String discountReason,
                UUID approvedDiscountBy,
                Boolean printEscPos,
                Boolean openCashDrawer,
                String idempotencyKey
        ) {
            this(method, cashReceived, discountAmount, discountReason, approvedDiscountBy,
                    null, printEscPos, openCashDrawer, idempotencyKey);
        }
    }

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
            boolean simulated,
            String idempotencyKey,
            Instant timestamp
    ) {}
}
