package com.restaurantos.repository;

import com.restaurantos.entity.DishRecipeEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface DishRecipeRepository extends JpaRepository<DishRecipeEntity, UUID> {
    List<DishRecipeEntity> findByDishId(UUID dishId);
    List<DishRecipeEntity> findByDishIdIn(Collection<UUID> dishIds);
    List<DishRecipeEntity> findByInventoryItemId(UUID inventoryItemId);
    List<DishRecipeEntity> findByInventoryItemIdIn(Collection<UUID> inventoryItemIds);
    void deleteByDishId(UUID dishId);
}
