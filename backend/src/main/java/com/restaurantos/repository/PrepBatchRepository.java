package com.restaurantos.repository;

import com.restaurantos.entity.PrepBatchEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PrepBatchRepository extends JpaRepository<PrepBatchEntity, UUID> {
    List<PrepBatchEntity> findByPreppedAtGreaterThanEqualOrderByPreppedAtDesc(Instant startOfDay);
    Optional<PrepBatchEntity> findByIdempotencyKey(String idempotencyKey);
}
