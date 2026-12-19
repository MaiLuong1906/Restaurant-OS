package com.restaurantos.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Entity
@Table(name = "stock_audit_items")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockAuditItemEntity {

    @Id
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "portion_id", nullable = false)
    private UUID portionId;

    @Column(name = "theoretical_portions", nullable = false)
    private Integer theoreticalPortions;

    @Column(name = "actual_portions", nullable = false)
    private Integer actualPortions;

    @Column(name = "action_on_excess", nullable = false, length = 20)
    private String actionOnExcess; // 'CARRY_FORWARD'

    @Column(columnDefinition = "TEXT")
    private String reason;
}
