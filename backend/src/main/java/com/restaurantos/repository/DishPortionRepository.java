package com.restaurantos.repository;

import com.restaurantos.entity.DishPortionEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

@Repository
public interface DishPortionRepository extends JpaRepository<DishPortionEntity, UUID> {

    Optional<DishPortionEntity> findByDishIdAndIsDefaultTrue(UUID dishId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM DishPortionEntity p WHERE p.id = :id")
    Optional<DishPortionEntity> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM DishPortionEntity p WHERE p.dishId = :dishId AND p.isDefault = true")
    Optional<DishPortionEntity> findDefaultByDishIdForUpdate(@Param("dishId") UUID dishId);

    List<DishPortionEntity> findByDishId(UUID dishId);

    List<DishPortionEntity> findByDishIdIn(Collection<UUID> dishIds);
}
