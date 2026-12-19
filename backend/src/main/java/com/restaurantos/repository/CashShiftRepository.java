package com.restaurantos.repository;

import com.restaurantos.entity.CashShiftEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CashShiftRepository extends JpaRepository<CashShiftEntity, UUID> {

    Optional<CashShiftEntity> findFirstByStatusOrderByStartTimeDesc(String status);

    Optional<CashShiftEntity> findFirstByOrderByStartTimeDesc();

    List<CashShiftEntity> findTop30ByOrderByStartTimeDesc();

    List<CashShiftEntity> findByStatusOrderByStartTimeDesc(String status);

    Optional<CashShiftEntity> findByIdempotencyKey(String idempotencyKey);

    Optional<CashShiftEntity> findBySettleIdempotencyKey(String settleIdempotencyKey);

    List<CashShiftEntity> findByStartTimeBetweenOrderByStartTimeDesc(Instant from, Instant to);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CashShiftEntity c WHERE c.id = :id")
    Optional<CashShiftEntity> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CashShiftEntity c WHERE c.status = :status ORDER BY c.startTime DESC")
    List<CashShiftEntity> findByStatusOrderByStartTimeDescForUpdate(@Param("status") String status);
}
