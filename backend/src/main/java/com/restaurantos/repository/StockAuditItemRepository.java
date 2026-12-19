package com.restaurantos.repository;

import com.restaurantos.entity.StockAuditItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface StockAuditItemRepository extends JpaRepository<StockAuditItemEntity, UUID> {
    List<StockAuditItemEntity> findBySessionId(UUID sessionId);
}
