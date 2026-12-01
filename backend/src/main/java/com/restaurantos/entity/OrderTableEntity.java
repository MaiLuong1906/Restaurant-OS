package com.restaurantos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * Entity ánh xạ bảng order_tables (Module 2 - V3__reconciled_enterprise_schema.sql)
 * Quản lý nhóm bàn gộp chung vào 1 đơn hàng chính (master order).
 */
@Entity
@Table(name = "order_tables")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderTableEntity {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "table_id", nullable = false)
    private UUID tableId;

    @Column(name = "is_primary", nullable = false)
    @Builder.Default
    private Boolean isPrimary = false;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "merged_at", nullable = false)
    @Builder.Default
    private Instant mergedAt = Instant.now();
}
