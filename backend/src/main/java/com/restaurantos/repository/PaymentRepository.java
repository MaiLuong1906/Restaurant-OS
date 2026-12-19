package com.restaurantos.repository;

import com.restaurantos.entity.PaymentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentRepository extends JpaRepository<PaymentEntity, UUID> {

    Optional<PaymentEntity> findByIdempotencyKey(String idempotencyKey);

    List<PaymentEntity> findByBillId(UUID billId);

    List<PaymentEntity> findByBillIdIn(Collection<UUID> billIds);

    List<PaymentEntity> findByCreatedAtBetween(Instant from, Instant to);
}
