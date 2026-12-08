package com.restaurantos.repository;

import com.restaurantos.entity.PromotionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PromotionRepository extends JpaRepository<PromotionEntity, UUID> {

    List<PromotionEntity> findAllByOrderByCreatedAtDesc();

    List<PromotionEntity> findByIsActiveTrueOrderByCreatedAtDesc();

    Optional<PromotionEntity> findByCodeIgnoreCase(String code);
}
