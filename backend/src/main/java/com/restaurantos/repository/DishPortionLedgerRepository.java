package com.restaurantos.repository;

import com.restaurantos.entity.DishPortionLedgerEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface DishPortionLedgerRepository extends JpaRepository<DishPortionLedgerEntity, UUID> {

    boolean existsByPortionIdAndReferenceIdAndReason(UUID portionId, UUID referenceId, String reason);
}
