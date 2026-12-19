package com.restaurantos.repository;

import com.restaurantos.entity.OrderItemEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrderItemRepository extends JpaRepository<OrderItemEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT oi FROM OrderItemEntity oi WHERE oi.id = :id")
    Optional<OrderItemEntity> findByIdForUpdate(@Param("id") UUID id);

    List<OrderItemEntity> findByOrderId(UUID orderId);

    List<OrderItemEntity> findByOrderIdAndSourceTableId(UUID orderId, UUID sourceTableId);

    List<OrderItemEntity> findByOrderIdIn(Collection<UUID> orderIds);

    List<OrderItemEntity> findByOrderIdOrderByCreatedAtAsc(UUID orderId);

    List<OrderItemEntity> findByOrderIdInOrderByCreatedAtAsc(Collection<UUID> orderIds);

    @Query("""
        SELECT oi FROM OrderItemEntity oi
        WHERE oi.status IN ('WAITING', 'READY')
        AND EXISTS (
            SELECT 1 FROM OrderEntity o
            WHERE o.id = oi.orderId
            AND o.status IN ('PLACED', 'CONFIRMED', 'SERVED')
        )
        ORDER BY oi.slaDeadline ASC NULLS LAST, oi.createdAt ASC
        """)
    List<OrderItemEntity> findActiveItems();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE OrderItemEntity oi
        SET oi.status = 'SERVED', oi.servedAt = :updatedAt, oi.updatedAt = :updatedAt
        WHERE oi.id = :itemId AND UPPER(oi.status) = 'READY'
        """)
    int markAsServedIfReady(@Param("itemId") UUID itemId, @Param("updatedAt") Instant updatedAt);
}
