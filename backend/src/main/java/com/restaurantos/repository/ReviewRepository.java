package com.restaurantos.repository;

import com.restaurantos.entity.ReviewEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ReviewRepository extends JpaRepository<ReviewEntity, UUID> {

    Optional<ReviewEntity> findByOrderId(UUID orderId);

    Optional<ReviewEntity> findByIdempotencyKey(String idempotencyKey);

    List<ReviewEntity> findTop20ByOrderByCreatedAtDesc();

    List<ReviewEntity> findAllByOrderByCreatedAtDesc();

    @Query("SELECT AVG(r.ratingStars) FROM ReviewEntity r")
    Double findAverageRatingStars();
}
