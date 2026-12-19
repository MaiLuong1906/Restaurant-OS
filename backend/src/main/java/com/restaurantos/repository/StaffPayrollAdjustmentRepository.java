package com.restaurantos.repository;

import com.restaurantos.entity.StaffPayrollAdjustmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface StaffPayrollAdjustmentRepository extends JpaRepository<StaffPayrollAdjustmentEntity, UUID> {
    List<StaffPayrollAdjustmentEntity> findByMonthKeyOrderByWorkDateDescCreatedAtDesc(String monthKey);
    List<StaffPayrollAdjustmentEntity> findByMonthKeyAndStaffIdOrderByWorkDateAscCreatedAtAsc(String monthKey, UUID staffId);
}
