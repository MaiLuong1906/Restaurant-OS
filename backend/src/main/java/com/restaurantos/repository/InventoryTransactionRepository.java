package com.restaurantos.repository;

import com.restaurantos.entity.InventoryTransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface InventoryTransactionRepository extends JpaRepository<InventoryTransactionEntity, UUID> {
    List<InventoryTransactionEntity> findTop10ByInventoryItemIdOrderByCreatedAtDesc(UUID inventoryItemId);

    Optional<InventoryTransactionEntity> findByIdempotencyKey(String idempotencyKey);

    List<InventoryTransactionEntity> findByTransactionTypeStartingWithOrderByCreatedAtDesc(String prefix);
}
