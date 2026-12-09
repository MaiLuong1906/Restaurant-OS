package com.restaurantos.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "bills")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BillEntity {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "bill_code", nullable = false, unique = true, length = 50)
    private String billCode;

    @Column(nullable = false)
    private Long subtotal;

    @Builder.Default
    @Column(name = "discount_amount", nullable = false)
    private Long discountAmount = 0L;

    @Column(name = "discount_reason", columnDefinition = "TEXT")
    private String discountReason;

    @Builder.Default
    @Column(name = "tax_amount", nullable = false)
    private Long taxAmount = 0L;

    @Builder.Default
    @Column(name = "service_charge", nullable = false)
    private Long serviceCharge = 0L;

    @Column(name = "final_amount", nullable = false)
    private Long finalAmount;

    @Builder.Default
    @Column(nullable = false, length = 30)
    private String status = "UNPAID";

    @Column(name = "cashier_id", nullable = false)
    private UUID cashierId;

    @Column(name = "approved_discount_by")
    private UUID approvedDiscountBy;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "void_reason", columnDefinition = "TEXT")
    private String voidReason;

    @Builder.Default
    @Column(name = "refund_amount", nullable = false)
    private Long refundAmount = 0L;

    @Column(name = "voided_by")
    private UUID voidedBy;

    @Column(name = "voided_at")
    private Instant voidedAt;

    @Column(name = "void_idempotency_key", unique = true, length = 100)
    private String voidIdempotencyKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
