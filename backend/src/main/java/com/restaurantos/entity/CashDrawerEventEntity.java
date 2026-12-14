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

/**
 * Nhật ký mở két tiền mặt thủ công không gắn hóa đơn thanh toán (No-Sale Drawer Open Audit).
 */
@Entity
@Table(name = "cash_drawer_events")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CashDrawerEventEntity {

    @Id
    private UUID id;

    @Column(name = "shift_id", nullable = false)
    private UUID shiftId;

    @Column(name = "event_type", nullable = false, length = 40)
    @Builder.Default
    private String eventType = "NO_SALE_OPEN";

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Column(name = "approver_id")
    private UUID approverId;

    @Column(name = "idempotency_key", unique = true, length = 100)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
