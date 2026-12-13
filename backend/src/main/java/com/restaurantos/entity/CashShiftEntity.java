package com.restaurantos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Entity ánh xạ bảng cash_shifts (UC_CASH_05 / UC_MGR_01).
 * Lưu sổ cái két tiền và doanh thu theo ca (số nguyên VND).
 */
@Entity
@Table(name = "cash_shifts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CashShiftEntity {

    @Id
    private UUID id;

    @Column(name = "cashier_id", nullable = false)
    private UUID cashierId;

    @Column(name = "start_time", nullable = false)
    private Instant startTime;

    @Column(name = "end_time")
    private Instant endTime;

    @Column(name = "opening_cash", nullable = false)
    @Builder.Default
    private Long openingCash = 0L;

    @Column(name = "closing_cash_system", nullable = false)
    @Builder.Default
    private Long closingCashSystem = 0L;

    @Column(name = "closing_cash_actual")
    private Long closingCashActual;

    @Column
    @Builder.Default
    private Long discrepancy = 0L;

    @Column(name = "total_vietqr_sales", nullable = false)
    @Builder.Default
    private Long totalVietqrSales = 0L;

    @Column(name = "total_card_sales", nullable = false)
    @Builder.Default
    private Long totalCardSales = 0L;

    @Column(name = "deposit_cash_collected", nullable = false)
    @Builder.Default
    private Long depositCashCollected = 0L;

    @Column(name = "total_payouts", nullable = false)
    @Builder.Default
    private Long totalPayouts = 0L;

    @Column(name = "total_orders_settled", nullable = false)
    @Builder.Default
    private Integer totalOrdersSettled = 0;

    @Column(name = "discrepancy_reason", columnDefinition = "TEXT")
    private String discrepancyReason;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "OPEN"; // OPEN, PENDING_APPROVAL, CLOSED

    @Column(name = "verified_by")
    private UUID verifiedBy;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(name = "idempotency_key", unique = true, length = 100)
    private String idempotencyKey;

    @Column(name = "settle_idempotency_key", unique = true, length = 100)
    private String settleIdempotencyKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "opening_denominations", columnDefinition = "jsonb", nullable = false)
    @Builder.Default
    private String openingDenominations = "{}";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "closing_denominations", columnDefinition = "jsonb", nullable = false)
    @Builder.Default
    private String closingDenominations = "{}";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
