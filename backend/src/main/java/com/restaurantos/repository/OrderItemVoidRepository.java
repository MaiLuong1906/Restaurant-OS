package com.restaurantos.repository;

import com.restaurantos.entity.OrderItemVoidEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrderItemVoidRepository extends JpaRepository<OrderItemVoidEntity, UUID> {

    @Query("""
            SELECT v FROM OrderItemVoidEntity v
            JOIN FETCH v.orderItem oi
            JOIN FETCH oi.order o
            LEFT JOIN FETCH o.table t
            WHERE v.approvedAt >= :startOfDay
            ORDER BY v.approvedAt DESC
            """)
    List<OrderItemVoidEntity> findTodayAlertsWithOrderDetails(@Param("startOfDay") Instant startOfDay);

    @Query("""
            SELECT v FROM OrderItemVoidEntity v
            JOIN FETCH v.orderItem oi
            JOIN FETCH oi.order o
            LEFT JOIN FETCH o.table t
            WHERE v.id = :id
            """)
    Optional<OrderItemVoidEntity> findByIdWithDetails(@Param("id") UUID id);

    Optional<OrderItemVoidEntity> findByIdempotencyKey(String idempotencyKey);

    List<OrderItemVoidEntity> findByOrderItemId(UUID orderItemId);

    List<OrderItemVoidEntity> findByOrderItemIdIn(java.util.Collection<UUID> orderItemIds);
}
