package com.restaurantos.repository;

import com.restaurantos.entity.CashShiftEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface CashShiftRepository extends JpaRepository<CashShiftEntity, UUID> {

    Optional<CashShiftEntity> findFirstByStatusOrderByStartTimeDesc(String status);

    Optional<CashShiftEntity> findFirstByOrderByStartTimeDesc();

    Optional<CashShiftEntity> findFirstByCashierIdAndStatusOrderByStartTimeDesc(UUID cashierId, String status);

    Optional<CashShiftEntity> findByIdempotencyKey(String idempotencyKey);
}
