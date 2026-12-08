package com.restaurantos.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "dish_portion_ledger")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DishPortionLedgerEntity {

    @Id
    private UUID id;

    @Column(name = "portion_id", nullable = false)
    private UUID portionId;

    @Column(name = "change_qty", nullable = false)
    private Integer changeQty;

    @Column(name = "balance_after", nullable = false)
    private Integer balanceAfter;

    @Column(nullable = false, length = 50)
    private String reason;

    @Column(name = "reference_id")
    private UUID referenceId;

    @Column(name = "performed_by")
    private UUID performedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
