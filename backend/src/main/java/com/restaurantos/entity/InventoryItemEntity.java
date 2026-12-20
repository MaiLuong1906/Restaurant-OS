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
@Table(name = "inventory_items")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InventoryItemEntity {

    @Id
    private UUID id;

    @Column(length = 50)
    private String code;

    @Column(nullable = false, unique = true)
    private String name;

    @Column(nullable = false, length = 50)
    private String unit;

    @Column(name = "current_stock", nullable = false, precision = 12, scale = 3)
    private BigDecimal currentStock;

    @Column(name = "minimum_threshold", nullable = false, precision = 12, scale = 3)
    private BigDecimal minimumThreshold;

    @Column(name = "cost_per_unit", nullable = false)
    private Long costPerUnit;

    @Column(name = "preferred_supplier_id")
    private UUID preferredSupplierId;

    @Column(name = "item_type", length = 20)
    private String itemType;

    @Column(name = "shelf_life_hours")
    private Integer shelfLifeHours;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
