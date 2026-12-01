package com.restaurantos.repository;

import com.restaurantos.entity.PosTableOperationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface PosTableOperationRepository extends JpaRepository<PosTableOperationEntity, UUID> {

    Optional<PosTableOperationEntity> findByIdempotencyKey(String idempotencyKey);
}
