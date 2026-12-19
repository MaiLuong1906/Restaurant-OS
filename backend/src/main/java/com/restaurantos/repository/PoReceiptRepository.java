package com.restaurantos.repository;

import com.restaurantos.entity.PoReceiptEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface PoReceiptRepository extends JpaRepository<PoReceiptEntity, UUID> {
    Optional<PoReceiptEntity> findByIdempotencyKey(String idempotencyKey);
}
