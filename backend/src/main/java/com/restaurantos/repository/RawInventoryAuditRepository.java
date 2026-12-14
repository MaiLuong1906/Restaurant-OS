package com.restaurantos.repository;

import com.restaurantos.entity.RawInventoryAuditEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RawInventoryAuditRepository extends JpaRepository<RawInventoryAuditEntity, UUID> {

    List<RawInventoryAuditEntity> findTop50ByOrderByCreatedAtDesc();

    Optional<RawInventoryAuditEntity> findByIdempotencyKey(String idempotencyKey);
}
