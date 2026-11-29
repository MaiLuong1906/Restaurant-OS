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
@Table(name = "kitchen_wastages")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class KitchenWastageEntity {

    @Id
    private UUID id;

    @Column(name = "inventory_item_id")
    private UUID inventoryItemId;

    @Column(name = "dish_id")
    private UUID dishId;

    @Column(nullable = false, precision = 12, scale = 3)
    private BigDecimal quantity;

    @Column(name = "cost_loss", nullable = false)
    private Long costLoss;

    @Column(name = "reason_type", nullable = false, length = 50)
    private String reasonType;

    @Column(columnDefinition = "TEXT")
    private String note;

    @Column(name = "idempotency_key", length = 100, unique = true)
    private String idempotencyKey;

    @Column(name = "reported_by", nullable = false)
    private UUID reportedBy;

    @Column(name = "approved_by", nullable = false)
    private UUID approvedBy;

    @Column(name = "approved_at", nullable = false)
    private Instant approvedAt;
}
