package com.restaurantos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "raw_inventory_audits")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RawInventoryAuditEntity {

    @Id
    private UUID id;

    @Column(name = "audit_code", nullable = false, unique = true, length = 50)
    private String auditCode;

    @Column(name = "inventory_item_id", nullable = false)
    private UUID inventoryItemId;

    @Column(name = "theoretical_quantity", nullable = false, precision = 12, scale = 3)
    private BigDecimal theoreticalQuantity;

    @Column(name = "actual_quantity", nullable = false, precision = 12, scale = 3)
    private BigDecimal actualQuantity;

    @Column(name = "variance_quantity", nullable = false, precision = 12, scale = 3)
    private BigDecimal varianceQuantity;

    @Column(name = "variance_percent", nullable = false, precision = 8, scale = 2)
    private BigDecimal variancePercent;

    @Column(name = "cost_impact_vnd", nullable = false)
    private Long costImpactVnd;

    @Column(name = "discrepancy_report", columnDefinition = "TEXT")
    private String discrepancyReport;

    @Column(nullable = false, length = 30)
    private String status; // COMPLETED, FLAGGED

    @Column(name = "audited_by", nullable = false)
    private UUID auditedBy;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "idempotency_key", unique = true, length = 100)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
