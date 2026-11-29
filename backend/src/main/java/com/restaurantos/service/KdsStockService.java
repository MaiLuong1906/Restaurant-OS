package com.restaurantos.service;

import com.restaurantos.dto.CreatePrepBatchRequest;
import com.restaurantos.dto.CreateStockCountRequest;
import com.restaurantos.dto.PrepBatchDto;
import com.restaurantos.dto.StockCountSessionDto;
import com.restaurantos.dto.StockItemWithStatusDto;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.PrepBatchEntity;
import com.restaurantos.entity.StockAuditItemEntity;
import com.restaurantos.entity.StockAuditSessionEntity;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.PrepBatchRepository;
import com.restaurantos.repository.StockAuditItemRepository;
import com.restaurantos.repository.StockAuditSessionRepository;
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
    private final StockAuditSessionRepository stockAuditSessionRepository;
    private final StockAuditItemRepository stockAuditItemRepository;

    private final Map<String, PrepBatchDto> prepBatchIdempotencyCache = new ConcurrentHashMap<>();
    private final List<PrepBatchDto> shiftPrepBatches = new ArrayList<>();
    private final List<StockCountSessionDto> shiftStockCounts = new ArrayList<>();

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

    /**
     * Case 8: Chốt phiên kiểm kho cuối ca (shift_type ADHOC).
     * Nếu lệch so với sổ (actualPortions != theoreticalPortions) thì reason bắt buộc 5-200 ký tự.
     */
    @Transactional
    public StockCountSessionDto createStockCount(CreateStockCountRequest req) {
        UUID sessionId = UUID.randomUUID();
        Instant now = Instant.now();
        UUID auditedBy = UUID.fromString("00000000-0000-0000-0000-000000000001");

        List<StockAuditItemEntity> auditItems = new ArrayList<>();
        List<StockCountSessionDto.StockCountItemDto> itemDtos = new ArrayList<>();
        List<DishPortionEntity> portionsToUpdate = new ArrayList<>();

        for (CreateStockCountRequest.StockCountItemInput input : req.getItems()) {
            DishPortionEntity portion = dishPortionRepository.findByDishIdAndIsDefaultTrue(input.getItemId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy món kiểm kho: " + input.getItemId()));

            int theoretical = portion.getAvailablePortions() != null ? portion.getAvailablePortions() : 0;
            int actual = input.getActualPortions();
            int variance = actual - theoretical;

            String trimmedReason = input.getReason() != null ? input.getReason().trim() : "";
            if (variance != 0) {
                if (trimmedReason.length() < 5 || trimmedReason.length() > 200) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Lý do lệch kho bắt buộc từ 5 đến 200 ký tự");
                }
            }

            portion.setAvailablePortions(actual);
            portionsToUpdate.add(portion);

            auditItems.add(StockAuditItemEntity.builder()
                    .id(UUID.randomUUID())
                    .sessionId(sessionId)
                    .portionId(portion.getId())
                    .theoreticalPortions(theoretical)
                    .actualPortions(actual)
                    .actionOnExcess("CARRY_FORWARD")
                    .reason(trimmedReason.isEmpty() ? null : trimmedReason)
                    .build());

            itemDtos.add(StockCountSessionDto.StockCountItemDto.builder()
                    .itemId(input.getItemId())
                    .theoreticalPortions(theoretical)
                    .actualPortions(actual)
                    .variance(variance)
                    .reason(trimmedReason.isEmpty() ? null : trimmedReason)
                    .build());
        }

        StockAuditSessionEntity session = StockAuditSessionEntity.builder()
                .id(sessionId)
                .sessionCode("AUDIT-" + sessionId.toString().substring(0, 8).toUpperCase())
                .sessionDate(LocalDate.now(ZoneId.systemDefault()))
                .shiftType("ADHOC")
                .auditedBy(auditedBy)
                .approvedBy(auditedBy)
                .status("APPROVED")
                .createdAt(now)
                .approvedAt(now)
                .build();

        stockAuditSessionRepository.save(session);
        stockAuditItemRepository.saveAll(auditItems);
        dishPortionRepository.saveAll(portionsToUpdate);

        StockCountSessionDto dto = StockCountSessionDto.builder()
                .id(sessionId)
                .countedAt(now)
                .countedBy(req.getCountedBy() != null && !req.getCountedBy().isBlank() ? req.getCountedBy() : "CHEF")
                .items(itemDtos)
                .build();

        shiftStockCounts.add(0, dto);
        return dto;
    }

    /**
     * Case 8: Lấy danh sách phiên kiểm kho đã chốt trong ca.
     */
    public List<StockCountSessionDto> listStockCounts() {
        return List.copyOf(shiftStockCounts);
    }
}
