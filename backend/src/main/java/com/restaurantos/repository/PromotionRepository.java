package com.restaurantos.repository;

import com.restaurantos.entity.PromotionEntity;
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
public interface PromotionRepository extends JpaRepository<PromotionEntity, UUID> {

    List<PromotionEntity> findAllByOrderByCreatedAtDesc();

    List<PromotionEntity> findByIsActiveTrueOrderByCreatedAtDesc();

    Optional<PromotionEntity> findByCodeIgnoreCase(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PromotionEntity p WHERE p.id = :id")
    Optional<PromotionEntity> findByIdForUpdate(@Param("id") UUID id);
}
