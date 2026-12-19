package com.restaurantos.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "prep_batches")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PrepBatchEntity {

    @Id
    private UUID id;

    @Column(name = "batch_code", nullable = false, unique = true, length = 50)
    private String batchCode;

    @Column(name = "raw_item_id", nullable = false)
    private UUID rawItemId;

    @Column(name = "prepped_item_id", nullable = false)
    private UUID preppedItemId;

    @Column(name = "raw_weight", nullable = false, precision = 12, scale = 3)
    private BigDecimal rawWeight;

    @Column(name = "usable_weight", nullable = false, precision = 12, scale = 3)
    private BigDecimal usableWeight;

    @Column(name = "prepped_by", nullable = false)
    private UUID preppedBy;

    @Column(name = "prepped_at", nullable = false)
    private Instant preppedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "is_depleted", nullable = false)
    private Boolean isDepleted;

    @Column(name = "idempotency_key", length = 100, unique = true)
    private String idempotencyKey;

    @Column(name = "dish_id")
    private UUID dishId;

    @Column(nullable = false)
    private Integer portions;
}
