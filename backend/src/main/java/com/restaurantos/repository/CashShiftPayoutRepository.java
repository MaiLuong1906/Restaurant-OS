package com.restaurantos.repository;

import com.restaurantos.entity.CashShiftPayoutEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CashShiftPayoutRepository extends JpaRepository<CashShiftPayoutEntity, UUID> {

    List<CashShiftPayoutEntity> findByShiftIdOrderByCreatedAtDesc(UUID shiftId);

    Optional<CashShiftPayoutEntity> findByIdempotencyKey(String idempotencyKey);
}
