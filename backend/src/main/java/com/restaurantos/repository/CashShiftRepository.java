package com.restaurantos.repository;

import com.restaurantos.entity.CashShiftEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CashShiftRepository extends JpaRepository<CashShiftEntity, UUID> {

    Optional<CashShiftEntity> findFirstByStatusOrderByStartTimeDesc(String status);

    Optional<CashShiftEntity> findFirstByOrderByStartTimeDesc();

    Optional<CashShiftEntity> findFirstByCashierIdAndStatusOrderByStartTimeDesc(UUID cashierId, String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM CashShiftEntity s WHERE s.id = :id")
    Optional<CashShiftEntity> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM CashShiftEntity s WHERE s.cashierId = :cashierId AND s.status = :status ORDER BY s.startTime DESC")
    List<CashShiftEntity> findByCashierIdAndStatusOrderByStartTimeDescForUpdate(
            @Param("cashierId") UUID cashierId,
            @Param("status") String status
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM CashShiftEntity s WHERE s.status = :status ORDER BY s.startTime DESC")
    List<CashShiftEntity> findByStatusOrderByStartTimeDescForUpdate(@Param("status") String status);

    Optional<CashShiftEntity> findByIdempotencyKey(String idempotencyKey);

    Optional<CashShiftEntity> findBySettleIdempotencyKey(String settleIdempotencyKey);
}
