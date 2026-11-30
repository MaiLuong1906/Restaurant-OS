package com.restaurantos.repository;

import com.restaurantos.entity.DishRecipeEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface DishRecipeRepository extends JpaRepository<DishRecipeEntity, UUID> {
    List<DishRecipeEntity> findByDishId(UUID dishId);
    List<DishRecipeEntity> findByInventoryItemId(UUID inventoryItemId);
}
