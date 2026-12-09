package com.restaurantos.repository;

import com.restaurantos.entity.OperatingExpenseEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface OperatingExpenseRepository extends JpaRepository<OperatingExpenseEntity, UUID> {

    List<OperatingExpenseEntity> findByPeriodMonthInOrderByPeriodMonthDescCreatedAtDesc(Collection<String> periodMonths);

    List<OperatingExpenseEntity> findAllByOrderByPeriodMonthDescCreatedAtDesc();
}
