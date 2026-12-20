package com.restaurantos.repository;

import com.restaurantos.entity.DishPortionLedgerEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface DishPortionLedgerRepository extends JpaRepository<DishPortionLedgerEntity, UUID> {

    java.util.List<DishPortionLedgerEntity> findByReasonStartingWithOrderByCreatedAtDesc(String prefix);

    boolean existsByPortionIdAndReferenceIdAndReason(UUID portionId, UUID referenceId, String reason);
}
