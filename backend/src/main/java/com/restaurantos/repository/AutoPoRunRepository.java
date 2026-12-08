package com.restaurantos.repository;

import com.restaurantos.entity.AutoPoRunEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface AutoPoRunRepository extends JpaRepository<AutoPoRunEntity, UUID> {

    Optional<AutoPoRunEntity> findByIdempotencyKey(String idempotencyKey);
}
