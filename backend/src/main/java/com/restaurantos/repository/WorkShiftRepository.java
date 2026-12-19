package com.restaurantos.repository;

import com.restaurantos.entity.WorkShiftEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkShiftRepository extends JpaRepository<WorkShiftEntity, UUID> {

    List<WorkShiftEntity> findByShiftDateBetweenOrderByShiftDateAscStartTimeAsc(LocalDate from, LocalDate to);

    List<WorkShiftEntity> findByUserIdAndShiftDateBetween(UUID userId, LocalDate from, LocalDate to);

    List<WorkShiftEntity> findByUserIdAndShiftDateBetweenOrderByShiftDateAscStartTimeAsc(UUID userId, LocalDate from, LocalDate to);

    List<WorkShiftEntity> findByUserIdAndShiftDateOrderByStartTimeAsc(UUID userId, LocalDate shiftDate);

    Optional<WorkShiftEntity> findFirstByUserIdAndShiftDate(UUID userId, LocalDate shiftDate);

    Optional<WorkShiftEntity> findFirstByUserIdAndShiftDateAndShiftType(UUID userId, LocalDate shiftDate, String shiftType);
}
