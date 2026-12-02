package com.restaurantos.repository;

import com.restaurantos.entity.PurchaseOrderItemEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface PurchaseOrderItemRepository extends JpaRepository<PurchaseOrderItemEntity, UUID> {

    List<PurchaseOrderItemEntity> findByPoId(UUID poId);

    List<PurchaseOrderItemEntity> findByPoIdIn(Collection<UUID> poIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM PurchaseOrderItemEntity i WHERE i.poId = :poId")
    List<PurchaseOrderItemEntity> findByPoIdForUpdate(@Param("poId") UUID poId);
}
