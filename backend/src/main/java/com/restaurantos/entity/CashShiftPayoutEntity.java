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
 * Entity ánh xạ bảng cash_shift_payouts (UC_CASH_05 / UC_MGR_06).
 * Lưu phiếu chi khẩn cấp / chi nội bộ từ két tiền mặt (số nguyên VND).
 */
@Entity
@Table(name = "cash_shift_payouts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CashShiftPayoutEntity {

    @Id
    private UUID id;

    @Column(name = "shift_id", nullable = false)
    private UUID shiftId;

    @Column(nullable = false)
    private Long amount;

    @Column(name = "actual_spent_amount")
    private Long actualSpentAmount;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String note;

    @Column(name = "spender_name", length = 150)
    private String spenderName;

    @Builder.Default
    @Column(name = "receipt_status", nullable = false, length = 40)
    private String receiptStatus = "PENDING_RECEIPT"; // PENDING_RECEIPT, RECEIPT_ATTACHED, RECONCILED

    @Column(name = "receipt_image_url", columnDefinition = "TEXT")
    private String receiptImageUrl;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "idempotency_key", unique = true, length = 100)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
