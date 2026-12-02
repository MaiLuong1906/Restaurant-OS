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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Lưu vết Idempotency cấp thao tác cho nghiệp vụ Gộp / Tách bàn POS (UC_CASH_03).
 * Mỗi idempotencyKey ánh xạ duy nhất tới 1 thao tác MERGE hoặc SPLIT cùng snapshot kết quả.
 */
@Entity
@Table(name = "pos_table_operations")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PosTableOperationEntity {

    @Id
    @Builder.Default
    private UUID id = UUID.randomUUID();

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "operation_type", nullable = false, length = 30)
    private String operationType; // MERGE, SPLIT

    @Column(name = "request_fingerprint", nullable = false, length = 512)
    private String requestFingerprint;

    @Column(name = "master_table_id", nullable = false)
    private UUID masterTableId;

    @Column(name = "master_order_id")
    private UUID masterOrderId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response_payload", nullable = false, columnDefinition = "jsonb")
    private String responsePayload;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();
}
