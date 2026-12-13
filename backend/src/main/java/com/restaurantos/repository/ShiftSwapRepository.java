package com.restaurantos.repository;

import com.restaurantos.entity.ShiftSwapEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface ShiftSwapRepository extends JpaRepository<ShiftSwapEntity, UUID> {

    List<ShiftSwapEntity> findAllByOrderByCreatedAtDesc();

    List<ShiftSwapEntity> findByStatusInOrderByCreatedAtDesc(List<String> statuses);
}
