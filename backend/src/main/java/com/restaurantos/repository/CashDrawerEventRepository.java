package com.restaurantos.repository;

import com.restaurantos.entity.CashDrawerEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CashDrawerEventRepository extends JpaRepository<CashDrawerEventEntity, UUID> {

    List<CashDrawerEventEntity> findByShiftIdOrderByCreatedAtDesc(UUID shiftId);

    Optional<CashDrawerEventEntity> findByIdempotencyKey(String idempotencyKey);
}
