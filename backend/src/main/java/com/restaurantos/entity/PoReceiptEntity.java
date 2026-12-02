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
@Table(name = "po_receipts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PoReceiptEntity {

    @Id
    private UUID id;

    @Column(name = "po_id", nullable = false)
    private UUID poId;

    @Column(name = "idempotency_key", unique = true, length = 100)
    private String idempotencyKey;

    @Column(name = "received_by")
    private UUID receivedBy;

    @Column(name = "payload_summary")
    private String payloadSummary;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
