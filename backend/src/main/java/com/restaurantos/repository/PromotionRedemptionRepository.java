package com.restaurantos.repository;

import com.restaurantos.entity.PromotionRedemptionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface PromotionRedemptionRepository extends JpaRepository<PromotionRedemptionEntity, UUID> {

    Optional<PromotionRedemptionEntity> findByIdempotencyKey(String idempotencyKey);

    Optional<PromotionRedemptionEntity> findByPromotionIdAndOrderId(UUID promotionId, UUID orderId);

    boolean existsByPromotionId(UUID promotionId);
}
