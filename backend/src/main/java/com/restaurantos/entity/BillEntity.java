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
 * Entity ánh xạ bảng bills (Module 5 - V2 & V3).
 * Tuân thủ ràng buộc số học chk_bills_math_balance:
 * final_amount = (subtotal - discount_amount) + tax_amount + service_charge (tất cả số nguyên VND).
 */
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

    @Column(name = "discount_amount", nullable = false)
    @Builder.Default
    private Long discountAmount = 0L;

    @Column(name = "discount_reason", columnDefinition = "TEXT")
    private String discountReason;

    @Column(name = "tax_amount", nullable = false)
    @Builder.Default
    private Long taxAmount = 0L;

    @Column(name = "service_charge", nullable = false)
    @Builder.Default
    private Long serviceCharge = 0L;

    @Column(name = "final_amount", nullable = false)
    private Long finalAmount;

    @Column(name = "deposit_deducted", nullable = false)
    @Builder.Default
    private Long depositDeducted = 0L;

    @Column(name = "amount_paid", nullable = false)
    @Builder.Default
    private Long amountPaid = 0L;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "UNPAID"; // UNPAID, PAID, REFUNDED, CANCELLED

    @Column(name = "cashier_id", nullable = false)
    private UUID cashierId;

    @Column(name = "approved_discount_by")
    private UUID approvedDiscountBy;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
