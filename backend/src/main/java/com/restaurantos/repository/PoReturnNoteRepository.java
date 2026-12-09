package com.restaurantos.repository;

import com.restaurantos.entity.PoReturnNoteEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PoReturnNoteRepository extends JpaRepository<PoReturnNoteEntity, UUID> {

    List<PoReturnNoteEntity> findTop50ByOrderByCreatedAtDesc();

    List<PoReturnNoteEntity> findByPurchaseOrderIdOrderByCreatedAtDesc(UUID purchaseOrderId);

    Optional<PoReturnNoteEntity> findByIdempotencyKey(String idempotencyKey);
}
