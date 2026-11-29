package com.restaurantos.repository;

import com.restaurantos.entity.KitchenWastageEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface KitchenWastageRepository extends JpaRepository<KitchenWastageEntity, UUID> {
    List<KitchenWastageEntity> findByApprovedAtGreaterThanEqualOrderByApprovedAtDesc(Instant startOfDay);
    Optional<KitchenWastageEntity> findByIdempotencyKey(String idempotencyKey);
}
