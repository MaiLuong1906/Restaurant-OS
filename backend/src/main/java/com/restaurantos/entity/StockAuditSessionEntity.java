package com.restaurantos.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "stock_audit_sessions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockAuditSessionEntity {

    @Id
    private UUID id;

    @Column(name = "session_code", nullable = false, unique = true, length = 50)
    private String sessionCode;

    @Column(name = "session_date", nullable = false)
    private LocalDate sessionDate;

    @Column(name = "shift_type", nullable = false, length = 30)
    private String shiftType; // 'END_OF_DAY' cho kiểm kê cuối ca; 'ADHOC' dùng cho kiểm lẻ

    @Column(name = "audited_by", nullable = false)
    private UUID auditedBy;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(nullable = false, length = 30)
    private String status; // 'OPEN', 'APPROVED', 'REJECTED'

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "approved_at")
    private Instant approvedAt;
}
