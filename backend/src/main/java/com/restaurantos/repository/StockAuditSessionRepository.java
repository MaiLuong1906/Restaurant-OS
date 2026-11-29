package com.restaurantos.repository;

import com.restaurantos.entity.StockAuditSessionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
public interface StockAuditSessionRepository extends JpaRepository<StockAuditSessionEntity, UUID> {
    List<StockAuditSessionEntity> findBySessionDateOrderByCreatedAtDesc(LocalDate sessionDate);
}
