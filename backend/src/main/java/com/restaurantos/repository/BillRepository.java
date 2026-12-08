package com.restaurantos.repository;

import com.restaurantos.entity.BillEntity;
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
public interface BillRepository extends JpaRepository<BillEntity, UUID> {

    Optional<BillEntity> findTopByOrderIdAndStatusOrderByPaidAtDesc(UUID orderId, String status);

    Optional<BillEntity> findTopByOrderIdOrderByCreatedAtDesc(UUID orderId);

    List<BillEntity> findByOrderId(UUID orderId);

    Optional<BillEntity> findByVoidIdempotencyKey(String voidIdempotencyKey);

    List<BillEntity> findAllByOrderByCreatedAtDesc();

    List<BillEntity> findByCreatedAtBetweenOrderByCreatedAtDesc(Instant from, Instant to);

    List<BillEntity> findTop20ByOrderByCreatedAtDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM BillEntity b WHERE b.id = :id")
    Optional<BillEntity> findByIdForUpdate(@Param("id") UUID id);
}
