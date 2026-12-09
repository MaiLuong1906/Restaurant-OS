package com.restaurantos.repository;

import com.restaurantos.entity.PosDeviceEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface PosDeviceRepository extends JpaRepository<PosDeviceEntity, UUID> {
    List<PosDeviceEntity> findAllByOrderByCreatedAtAsc();
    List<PosDeviceEntity> findByBranchIdOrderByCreatedAtAsc(UUID branchId);
}
