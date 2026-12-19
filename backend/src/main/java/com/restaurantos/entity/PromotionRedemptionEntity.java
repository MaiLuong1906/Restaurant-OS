package com.restaurantos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "promotion_redemptions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromotionRedemptionEntity {

    @Id
    private UUID id;

    @Column(name = "promotion_id", nullable = false)
    private UUID promotionId;

    @Column(name = "order_id")
    private UUID orderId;

    @Column(name = "discount_amount_vnd", nullable = false)
    private Long discountAmountVnd;

    @Column(name = "final_subtotal_vnd", nullable = false)
    private Long finalSubtotalVnd;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 100)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
