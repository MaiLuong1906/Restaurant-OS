package com.restaurantos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Entity ánh xạ bảng payments (Module 5 - V2 & V3).
 * Lưu giao dịch thanh toán tại quầy (CASH, VIETQR, POS_CARD, VOUCHER) kèm idempotency_key chống thanh toán đúp.
 */
@Entity
@Table(name = "payments")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentEntity {

    @Id
    private UUID id;

    @Column(name = "bill_id", nullable = false)
    private UUID billId;

    @Column(name = "payment_method", nullable = false, length = 50)
    private String paymentMethod; // CASH, VIETQR, POS_CARD, VOUCHER

    @Column(nullable = false)
    private Long amount;

    @Column(name = "idempotency_key", unique = true, length = 100)
    private String idempotencyKey;

    @Column(name = "transaction_code", length = 100)
    private String transactionCode;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "COMPLETED";

    @Column(name = "tendered_amount")
    private Long tenderedAmount;

    @Column(name = "change_amount")
    private Long changeAmount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
