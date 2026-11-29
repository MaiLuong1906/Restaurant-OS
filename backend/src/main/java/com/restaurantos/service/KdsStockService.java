package com.restaurantos.service;

import com.restaurantos.dto.CreatePrepBatchRequest;
import com.restaurantos.dto.PrepBatchDto;
import com.restaurantos.dto.StockItemWithStatusDto;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.PrepBatchEntity;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.PrepBatchRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class KdsStockService {

    private final DishRepository dishRepository;
    private final DishPortionRepository dishPortionRepository;
    private final DishRecipeRepository dishRecipeRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final PrepBatchRepository prepBatchRepository;

    private final Map<String, PrepBatchDto> prepBatchIdempotencyCache = new ConcurrentHashMap<>();
    private final List<PrepBatchDto> shiftPrepBatches = new ArrayList<>();

    /**
     * Case 6: Liệt kê tồn kho suất ăn KDS từ dishes + dish_portions (portion mặc định).
     */
    public List<StockItemWithStatusDto> listStock() {
        List<DishEntity> dishes = dishRepository.findAll();
        Map<UUID, DishPortionEntity> defaultPortionByDish = dishPortionRepository.findAll().stream()
                .filter(p -> Boolean.TRUE.equals(p.getIsDefault()))
                .collect(Collectors.toMap(
                        DishPortionEntity::getDishId,
                        p -> p,
                        (a, b) -> a
                ));

        return dishes.stream()
                .map(dish -> toStockItem(dish, defaultPortionByDish.get(dish.getId())))
                .collect(Collectors.toList());
    }

    /**
     * Case 6: Lấy chi tiết tồn kho 1 món theo dishId.
     */
    public Optional<StockItemWithStatusDto> getStockById(UUID dishId) {
        return dishRepository.findById(dishId)
                .map(dish -> {
                    DishPortionEntity portion = dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)
                            .orElse(null);
                    return toStockItem(dish, portion);
                });
    }

    private StockItemWithStatusDto toStockItem(DishEntity dish, DishPortionEntity portion) {
        int portions = portion != null && portion.getAvailablePortions() != null
                ? portion.getAvailablePortions()
                : 0;
        int threshold = portion != null && portion.getLowStockThreshold() != null
                ? portion.getLowStockThreshold()
                : 3;

        boolean manualOut = Boolean.FALSE.equals(dish.getIsAvailable());
        boolean autoOut = portions == 0;

        String status;
        if (manualOut || autoOut) {
            status = "hết";
        } else if (portions <= threshold) {
            status = "sắp hết";
        } else {
            status = "đủ";
        }

        return StockItemWithStatusDto.builder()
                .id(dish.getId())
                .name(dish.getName())
                .portions(portions)
                .manualOut(manualOut)
                .autoOut(autoOut)
                .bom(null)
                .status(status)
                .build();
    }

    /**
     * Case 7: Ghi nhận mẻ chế biến mới trong 1 transaction.
     * Tăng available_portions + trừ kho theo dish_recipes + ghi 1 dòng prep_batches cho nguyên liệu chính.
     */
    @Transactional
    public PrepBatchDto createPrepBatch(CreatePrepBatchRequest req, String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            PrepBatchDto cached = prepBatchIdempotencyCache.get(idempotencyKey);
            if (cached != null) {
                return cached;
            }
        }

        DishEntity dish = dishRepository.findById(req.getDishId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy món ăn: " + req.getDishId()));

        DishPortionEntity portion = dishPortionRepository.findByDishIdAndIsDefaultTrue(req.getDishId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy portion mặc định của món: " + req.getDishId()));

        List<DishRecipeEntity> recipes = dishRecipeRepository.findByDishId(req.getDishId());
        if (recipes.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Món ăn chưa có công thức định lượng (BOM)");
        }

        BigDecimal multiplier = BigDecimal.valueOf(req.getPortions());
        List<InventoryItemEntity> itemsToSave = new ArrayList<>();
        InventoryItemEntity primaryItem = null;
        BigDecimal primaryRequired = BigDecimal.ZERO;

        for (DishRecipeEntity recipe : recipes) {
            InventoryItemEntity inv = inventoryItemRepository.findById(recipe.getInventoryItemId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không tìm thấy nguyên liệu trong kho: " + recipe.getInventoryItemId()));
            BigDecimal required = recipe.getQuantityRequired().multiply(multiplier);
            if (inv.getCurrentStock().compareTo(required) < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Không đủ nguyên liệu '" + inv.getName() + "' (cần " + required + ", còn " + inv.getCurrentStock() + ")");
            }
            inv.setCurrentStock(inv.getCurrentStock().subtract(required));
            itemsToSave.add(inv);
            if (primaryItem == null) {
                primaryItem = inv;
                primaryRequired = required;
            }
        }

        inventoryItemRepository.saveAll(itemsToSave);

        int currentPortions = portion.getAvailablePortions() != null ? portion.getAvailablePortions() : 0;
        portion.setAvailablePortions(currentPortions + req.getPortions());
        dishPortionRepository.save(portion);

        Instant now = Instant.now();
        Instant endOfDay = LocalDate.now(ZoneId.systemDefault()).atTime(LocalTime.MAX).atZone(ZoneId.systemDefault()).toInstant();
        UUID batchId = UUID.randomUUID();

        PrepBatchEntity batchEntity = PrepBatchEntity.builder()
                .id(batchId)
                .batchCode("PREP-" + batchId.toString().substring(0, 8).toUpperCase())
                .rawItemId(primaryItem.getId())
                .preppedItemId(primaryItem.getId())
                .rawWeight(primaryRequired)
                .usableWeight(primaryRequired)
                .preppedBy(UUID.fromString("00000000-0000-0000-0000-000000000001"))
                .preppedAt(now)
                .expiresAt(endOfDay)
                .isDepleted(false)
                .build();
        prepBatchRepository.save(batchEntity);

        PrepBatchDto dto = PrepBatchDto.builder()
                .id(batchId)
                .dishId(dish.getId())
                .dishName(dish.getName())
                .portions(req.getPortions())
                .createdAt(now)
                .build();

        shiftPrepBatches.add(0, dto);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            prepBatchIdempotencyCache.put(idempotencyKey, dto);
        }
        return dto;
    }

    /**
     * Case 7: Lấy danh sách mẻ chế biến trong ca.
     */
    public List<PrepBatchDto> listPrepBatches() {
        return List.copyOf(shiftPrepBatches);
    }
}
