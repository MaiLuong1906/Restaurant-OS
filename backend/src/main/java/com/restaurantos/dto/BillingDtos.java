package com.restaurantos.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class BillingDtos {

    private BillingDtos() {}

    public record RequestPaymentRequest(
            String paymentMethod,

            @Size(max = 100, message = "idempotencyKey không vượt quá 100 ký tự")
            String idempotencyKey
    ) {}

    public record RequestPaymentResponse(
            UUID orderId,
            String orderCode,
            UUID tableId,
            String tableNumber,
            String tableStatus,
            String paymentMethod,
            long subtotal,
            long discountAmount,
            long depositAmount,
            long depositApplied,
            long depositRefund,
            long taxAmount,
            long serviceCharge,
            long finalAmount,
            String vietQrUrl,
            String bankId,
            String accountNo,
            String accountName,
            String transferContent,
            String message
    ) {}

    public record SettleOrderRequest(
            String paymentMethod,

            @Min(value = 0, message = "Số tiền giảm giá không được âm")
            Long discountAmount,

            @Size(max = 300, message = "Lý do giảm giá không vượt quá 300 ký tự")
            String discountReason,

            @Min(value = 0, message = "Tiền khách đưa không được âm")
            Long tenderedAmount,

            @Size(max = 100, message = "Mã giao dịch không vượt quá 100 ký tự")
            String transactionCode,

            @Size(max = 100, message = "idempotencyKey không vượt quá 100 ký tự")
            String idempotencyKey,

            String managerApprovalToken,

            UUID promotionId
    ) {
        public SettleOrderRequest(
                String paymentMethod,
                Long discountAmount,
                String discountReason,
                Long tenderedAmount,
                String transactionCode,
                String idempotencyKey
        ) {
            this(paymentMethod, discountAmount, discountReason, tenderedAmount, transactionCode, idempotencyKey, null, null);
        }

        public SettleOrderRequest(
                String paymentMethod,
                Long discountAmount,
                String discountReason,
                Long tenderedAmount,
                String transactionCode,
                String idempotencyKey,
                String managerApprovalToken
        ) {
            this(paymentMethod, discountAmount, discountReason, tenderedAmount, transactionCode, idempotencyKey, managerApprovalToken, null);
        }
    }

    public record SettleOrderResponse(
            UUID billId,
            String billCode,
            UUID paymentId,
            UUID orderId,
            String orderCode,
            UUID tableId,
            String tableNumber,
            String tableStatus,
            String paymentMethod,
            long subtotal,
            long discountAmount,
            long depositAmount,
            long depositApplied,
            long depositRefund,
            long taxAmount,
            long serviceCharge,
            long finalAmount,
            Long tenderedAmount,
            Long changeAmount,
            Instant paidAt,
            String message
    ) {
        public SettleOrderResponse(
                UUID billId,
                String billCode,
                UUID paymentId,
                UUID orderId,
                String orderCode,
                UUID tableId,
                String tableNumber,
                String tableStatus,
                String paymentMethod,
                long subtotal,
                long discountAmount,
                long taxAmount,
                long serviceCharge,
                long finalAmount,
                Long tenderedAmount,
                Long changeAmount,
                Instant paidAt,
                String message
        ) {
            this(billId, billCode, paymentId, orderId, orderCode, tableId, tableNumber, tableStatus,
                    paymentMethod, subtotal, discountAmount, 0L, 0L, 0L, taxAmount, serviceCharge,
                    finalAmount, tenderedAmount, changeAmount, paidAt, message);
        }
    }

    public record PosVietQrPreviewResponse(
            UUID orderId,
            String orderCode,
            UUID tableId,
            String tableNumber,
            long subtotal,
            long discountAmount,
            long depositAmount,
            long depositApplied,
            long depositRefund,
            long finalAmount,
            String vietQrUrl,
            String bankId,
            String accountNo,
            String accountName,
            String transferContent
    ) {}
}
