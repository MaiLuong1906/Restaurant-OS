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
@Table(name = "po_return_notes")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PoReturnNoteEntity {

    @Id
    private UUID id;

    @Column(name = "return_code", nullable = false, unique = true, length = 50)
    private String returnCode;

    @Column(name = "purchase_order_id", nullable = false)
    private UUID purchaseOrderId;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "inventory_item_id", nullable = false)
    private UUID inventoryItemId;

    @Column(name = "returned_quantity", nullable = false, precision = 12, scale = 3)
    private BigDecimal returnedQuantity;

    @Column(name = "unit_cost_vnd", nullable = false)
    private Long unitCostVnd;

    @Column(name = "debt_offset_vnd", nullable = false)
    private Long debtOffsetVnd;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "evidence_image_url", columnDefinition = "TEXT")
    private String evidenceImageUrl;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "idempotency_key", unique = true, length = 100)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
