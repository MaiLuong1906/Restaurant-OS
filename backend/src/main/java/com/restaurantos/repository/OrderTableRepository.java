package com.restaurantos.repository;

import com.restaurantos.entity.OrderTableEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrderTableRepository extends JpaRepository<OrderTableEntity, UUID> {

    List<OrderTableEntity> findByIsActiveTrue();

    List<OrderTableEntity> findByOrderId(UUID orderId);

    List<OrderTableEntity> findByOrderIdAndIsActiveTrue(UUID orderId);

    List<OrderTableEntity> findByOrderIdInAndIsActiveTrue(Collection<UUID> orderIds);

    Optional<OrderTableEntity> findByTableIdAndIsActiveTrue(UUID tableId);

    Optional<OrderTableEntity> findByOrderIdAndTableId(UUID orderId, UUID tableId);
}
