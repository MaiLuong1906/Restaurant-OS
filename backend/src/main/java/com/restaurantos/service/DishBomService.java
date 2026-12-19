package com.restaurantos.service;

import com.restaurantos.common.dto.bom.BomDtos;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Service quản trị công thức định lượng BOM, tính giá vốn VND và ngưỡng tồn kho an toàn (UC_OWN_03).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DishBomService {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private final DishRepository dishRepository;
    private final DishPortionRepository dishPortionRepository;
    private final DishRecipeRepository dishRecipeRepository;
    private final InventoryItemRepository inventoryItemRepository;

    @Transactional(readOnly = true)
    public BomDtos.DishBomResponse getDishBom(UUID dishId) {
        DishEntity dish = dishRepository.findById(dishId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy món ăn với ID: " + dishId));

        List<DishRecipeEntity> recipes = dishRecipeRepository.findByDishId(dishId);
        return buildDishBomResponse(dish, recipes);
    }

    @Transactional
    public BomDtos.DishBomResponse updateDishBom(UUID dishId, BomDtos.UpdateDishBomRequest request) {
        DishEntity dish = dishRepository.findById(dishId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy món ăn với ID: " + dishId));

        if (Boolean.TRUE.equals(dish.getIsCombo())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Không thể thiết lập BOM trực tiếp cho món Combo. Vui lòng thiết lập BOM trên từng món thành phần.");
        }

        List<BomDtos.BomIngredientInput> inputs = request.getIngredients() != null
                ? request.getIngredients()
                : List.of();

        Set<UUID> seenInventoryIds = new HashSet<>();
        for (BomDtos.BomIngredientInput input : inputs) {
            if (input.getInventoryItemId() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "inventoryItemId không được để trống");
            }
            if (!seenInventoryIds.add(input.getInventoryItemId())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Nguyên liệu bị trùng lặp trong công thức BOM: " + input.getInventoryItemId());
            }
            if (input.getQuantityRequired() == null || input.getQuantityRequired().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Định lượng nguyên liệu phải lớn hơn 0");
            }
            BigDecimal wastage = input.getWastageRate() != null ? input.getWastageRate() : BigDecimal.ZERO;
            if (wastage.compareTo(BigDecimal.ZERO) < 0 || wastage.compareTo(ONE_HUNDRED) > 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tỷ lệ hao hụt phải nằm trong khoảng 0% đến 100%");
            }
        }

        if (!seenInventoryIds.isEmpty()) {
            Map<UUID, InventoryItemEntity> existingItems = inventoryItemRepository.findAllById(seenInventoryIds)
                    .stream()
                    .collect(Collectors.toMap(InventoryItemEntity::getId, Function.identity()));
            for (UUID invId : seenInventoryIds) {
                if (!existingItems.containsKey(invId)) {
                    throw new ResourceNotFoundException("Không tìm thấy nguyên liệu với ID: " + invId);
                }
            }
        }

        Instant now = Instant.now();
        if (request.getAutoStockoutLock() != null) {
            dish.setAutoStockoutLock(request.getAutoStockoutLock());
            dish.setUpdatedAt(now);
            dishRepository.save(dish);
        }

        // Xóa công thức cũ và flush ngay để tránh xung đột unique constraint (dish_id, inventory_item_id) khi chèn lại
        dishRecipeRepository.deleteByDishId(dishId);
        dishRecipeRepository.flush();

        // Giữ liên kết portion_id về portion mặc định của món ăn (V3 schema)
        UUID defaultPortionId = dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)
                .map(DishPortionEntity::getId)
                .orElse(null);

        List<DishRecipeEntity> newRecipes = new ArrayList<>();
        for (BomDtos.BomIngredientInput input : inputs) {
            BigDecimal wastage = input.getWastageRate() != null
                    ? input.getWastageRate().setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            DishRecipeEntity entity = DishRecipeEntity.builder()
                    .id(UUID.randomUUID())
                    .dishId(dishId)
                    .portionId(defaultPortionId)
                    .inventoryItemId(input.getInventoryItemId())
                    .quantityRequired(input.getQuantityRequired().setScale(3, RoundingMode.HALF_UP))
                    .wastageRate(wastage)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
            newRecipes.add(entity);
        }

        List<DishRecipeEntity> saved = newRecipes.isEmpty()
                ? List.of()
                : dishRecipeRepository.saveAll(newRecipes);

        return buildDishBomResponse(dish, saved);
    }

    @Transactional
    public BomDtos.InventoryThresholdResponse updateInventoryThreshold(
            UUID inventoryItemId,
            BomDtos.UpdateInventoryThresholdRequest request) {
        InventoryItemEntity item = inventoryItemRepository.findById(inventoryItemId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nguyên liệu với ID: " + inventoryItemId));

        if (request.getMinimumThreshold() == null || request.getMinimumThreshold().compareTo(BigDecimal.ZERO) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngưỡng tồn kho tối thiểu không được âm");
        }

        Instant now = Instant.now();
        item.setMinimumThreshold(request.getMinimumThreshold().setScale(3, RoundingMode.HALF_UP));
        item.setUpdatedAt(now);
        inventoryItemRepository.save(item);

        return BomDtos.InventoryThresholdResponse.builder()
                .inventoryItemId(item.getId())
                .name(item.getName())
                .unit(item.getUnit())
                .currentStock(item.getCurrentStock())
                .minimumThreshold(item.getMinimumThreshold())
                .stockStatus(resolveStockStatus(item.getCurrentStock(), item.getMinimumThreshold()))
                .updatedAt(now)
                .build();
    }

    /**
     * Tính lượng nguyên liệu thực tế tiêu hao cho 1 suất ăn (đã cộng hao hụt sơ chế).
     */
    public static BigDecimal calculateEffectiveQuantity(BigDecimal quantityRequired, BigDecimal wastageRate) {
        if (quantityRequired == null) {
            return BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP);
        }
        BigDecimal safeWastage = wastageRate != null ? wastageRate : BigDecimal.ZERO;
        BigDecimal factor = BigDecimal.ONE.add(safeWastage.divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP));
        return quantityRequired.multiply(factor).setScale(3, RoundingMode.HALF_UP);
    }

    private BomDtos.DishBomResponse buildDishBomResponse(DishEntity dish, List<DishRecipeEntity> recipes) {
        Set<UUID> itemIds = recipes.stream()
                .map(DishRecipeEntity::getInventoryItemId)
                .collect(Collectors.toSet());

        Map<UUID, InventoryItemEntity> itemsById = itemIds.isEmpty()
                ? Map.of()
                : inventoryItemRepository.findAllById(itemIds).stream()
                        .collect(Collectors.toMap(InventoryItemEntity::getId, Function.identity()));

        List<BomDtos.BomIngredientDto> ingredientDtos = new ArrayList<>();
        long totalCostVnd = 0L;
        Integer maxAvailableServings = null;
        boolean hasLowStockWarning = false;
        Instant latestUpdatedAt = dish.getUpdatedAt();

        for (DishRecipeEntity recipe : recipes) {
            InventoryItemEntity inv = itemsById.get(recipe.getInventoryItemId());
            if (inv == null) {
                log.warn("Bỏ qua dòng BOM {} của món {} vì nguyên liệu {} không tồn tại trong inventory_items",
                        recipe.getId(), dish.getId(), recipe.getInventoryItemId());
                continue;
            }
            BigDecimal wastageRate = recipe.getWastageRate() != null ? recipe.getWastageRate() : BigDecimal.ZERO;
            BigDecimal effectiveQty = calculateEffectiveQuantity(recipe.getQuantityRequired(), wastageRate);
            long costPerUnit = inv.getCostPerUnit() != null ? inv.getCostPerUnit() : 0L;
            long lineCost = effectiveQty.multiply(BigDecimal.valueOf(costPerUnit))
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValue();
            totalCostVnd += lineCost;

            BigDecimal currentStock = inv.getCurrentStock() != null ? inv.getCurrentStock() : BigDecimal.ZERO;
            BigDecimal minThreshold = inv.getMinimumThreshold() != null ? inv.getMinimumThreshold() : BigDecimal.ZERO;
            String stockStatus = resolveStockStatus(currentStock, minThreshold);
            if (!"ok".equals(stockStatus)) {
                hasLowStockWarning = true;
            }

            int maxServings = 0;
            if (effectiveQty.compareTo(BigDecimal.ZERO) > 0 && currentStock.compareTo(BigDecimal.ZERO) > 0) {
                maxServings = currentStock.divideToIntegralValue(effectiveQty).intValue();
            }
            maxAvailableServings = maxAvailableServings == null
                    ? maxServings
                    : Math.min(maxAvailableServings, maxServings);

            if (recipe.getUpdatedAt() != null && (latestUpdatedAt == null || recipe.getUpdatedAt().isAfter(latestUpdatedAt))) {
                latestUpdatedAt = recipe.getUpdatedAt();
            }

            ingredientDtos.add(BomDtos.BomIngredientDto.builder()
                    .recipeId(recipe.getId())
                    .inventoryItemId(inv.getId())
                    .inventoryCode(inv.getCode())
                    .inventoryName(inv.getName())
                    .unit(inv.getUnit())
                    .quantityRequired(recipe.getQuantityRequired())
                    .wastageRate(wastageRate)
                    .effectiveQuantity(effectiveQty)
                    .costPerUnit(costPerUnit)
                    .lineCost(lineCost)
                    .currentStock(currentStock)
                    .minimumThreshold(minThreshold)
                    .stockStatus(stockStatus)
                    .maxServingsFromIngredient(maxServings)
                    .build());
        }

        ingredientDtos.sort(Comparator.comparing(
                BomDtos.BomIngredientDto::getInventoryName,
                Comparator.nullsLast(String::compareToIgnoreCase)));

        long dishPrice = dish.getPrice() != null ? dish.getPrice() : 0L;
        long grossProfitVnd = dishPrice - totalCostVnd;
        BigDecimal foodCostPercent = dishPrice > 0
                ? BigDecimal.valueOf(totalCostVnd)
                        .multiply(ONE_HUNDRED)
                        .divide(BigDecimal.valueOf(dishPrice), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        return BomDtos.DishBomResponse.builder()
                .dishId(dish.getId())
                .dishName(dish.getName())
                .dishPrice(dishPrice)
                .isAvailable(dish.getIsAvailable())
                .isCombo(Boolean.TRUE.equals(dish.getIsCombo()))
                .autoStockoutLock(dish.getAutoStockoutLock() == null || Boolean.TRUE.equals(dish.getAutoStockoutLock()))
                .ingredients(ingredientDtos)
                .totalCostVnd(totalCostVnd)
                .grossProfitVnd(grossProfitVnd)
                .foodCostPercent(foodCostPercent)
                .maxAvailableServings(maxAvailableServings)
                .hasLowStockWarning(hasLowStockWarning)
                .updatedAt(latestUpdatedAt)
                .build();
    }

    public static String resolveStockStatus(BigDecimal currentStock, BigDecimal minimumThreshold) {
        if (currentStock == null || currentStock.compareTo(BigDecimal.ZERO) <= 0) {
            return "out";
        }
        if (minimumThreshold != null && currentStock.compareTo(minimumThreshold) <= 0) {
            return "low";
        }
        return "ok";
    }
}
