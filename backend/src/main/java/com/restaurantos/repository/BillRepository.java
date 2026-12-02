package com.restaurantos.repository;

import com.restaurantos.entity.BillEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BillRepository extends JpaRepository<BillEntity, UUID> {

    Optional<BillEntity> findByBillCode(String billCode);

    boolean existsByBillCode(String billCode);

    List<BillEntity> findByOrderId(UUID orderId);

    List<BillEntity> findByCashierIdOrderByCreatedAtDesc(UUID cashierId);
}
