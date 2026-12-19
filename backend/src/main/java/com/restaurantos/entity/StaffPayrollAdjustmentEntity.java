package com.restaurantos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Sổ ghi nhận nhanh Thưởng nóng / Phạt đi trễ / Vi phạm / Tạm ứng theo từng buổi làm việc.
 * Tự động cộng dồn và ánh xạ vào các cột bonus, deductions, advance_amount và payment_note của bảng payslips.
 */
@Entity
@Table(name = "staff_payroll_adjustments")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StaffPayrollAdjustmentEntity {

    @Id
    @Column(columnDefinition = "UUID", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "staff_id", nullable = false, columnDefinition = "UUID")
    private UUID staffId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Column(name = "month_key", nullable = false, length = 7)
    private String monthKey;

    @Column(nullable = false, length = 30)
    private String category; // LATE_PENALTY, VIOLATION, BONUS, ADVANCE

    @Column(name = "amount_vnd", nullable = false)
    private Long amountVnd;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "created_by", columnDefinition = "UUID")
    private UUID createdBy;

    @Builder.Default
    @Column(name = "created_at", nullable = false, columnDefinition = "TIMESTAMPTZ")
    private OffsetDateTime createdAt = OffsetDateTime.now();
}
