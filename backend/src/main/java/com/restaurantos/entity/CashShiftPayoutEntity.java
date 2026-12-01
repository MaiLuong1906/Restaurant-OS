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
 * Entity ánh xạ bảng cash_shift_payouts (V20261201210000).
 * Lưu lịch sử phiếu chi tiền mặt nội bộ (mua đá, hoàn tiền mặt...) từ két ca thu ngân.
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

    @Column(nullable = false, columnDefinition = "TEXT")
    private String note;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "idempotency_key", unique = true, length = 100)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
