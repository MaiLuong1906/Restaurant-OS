package com.restaurantos.repository;

import com.restaurantos.entity.OrderEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {

    Optional<OrderEntity> findByIdempotencyKey(String idempotencyKey);

    Optional<OrderEntity> findByOrderCodeIgnoreCase(String orderCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OrderEntity o WHERE o.id = :id")
    Optional<OrderEntity> findByIdForUpdate(@Param("id") UUID id);

    List<OrderEntity> findByTableId(UUID tableId);

    boolean existsByTableId(UUID tableId);

    List<OrderEntity> findByTableIdAndStatusIn(UUID tableId, List<String> statuses);

    List<OrderEntity> findByTableIdAndStatusInOrderByOpenedAtAscCreatedAtAsc(UUID tableId, List<String> statuses);

    List<OrderEntity> findByStatusIn(List<String> statuses);

    List<OrderEntity> findByStatusInOrderByOpenedAtAscCreatedAtAsc(List<String> statuses);

    List<OrderEntity> findTop20ByOrderByCreatedAtDesc();

    List<OrderEntity> findByCreatedAtBetweenOrderByCreatedAtDesc(Instant from, Instant to);

    @Query("""
        SELECT o FROM OrderEntity o
        LEFT JOIN FETCH o.table
        WHERE EXISTS (
            SELECT 1 FROM OrderItemEntity oi
            WHERE oi.orderId = o.id
            AND oi.status = 'WAITING'
        )
        ORDER BY
            CASE WHEN EXISTS (
                SELECT 1 FROM OrderItemEntity oi2
                WHERE oi2.orderId = o.id
                AND oi2.allergyNote IS NOT NULL
                AND TRIM(oi2.allergyNote) <> ''
            ) THEN 0 ELSE 1 END ASC,
            (
                SELECT MIN(oi3.slaDeadline) FROM OrderItemEntity oi3
                WHERE oi3.orderId = o.id
                AND oi3.status IN ('WAITING', 'READY')
            ) ASC NULLS LAST,
            COALESCE(o.openedAt, o.createdAt) ASC
        """)
    List<OrderEntity> findActiveOrdersByPriority();
}
