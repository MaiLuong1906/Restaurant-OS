package com.restaurantos.service;

import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.DishPortionLedgerEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.InventoryTransactionEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.DishPortionLedgerRepository;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Service tự động trừ kho theo định lượng BOM khi bếp hoàn tất chế biến
 * và tự động khóa món khi nguyên liệu xuống dưới ngưỡng an toàn (UC_OWN_03).
 *
 * Thứ tự khóa toàn cục (Global Lock Ordering — đồng bộ với KdsStockService.createPrepBatch):
 * 1. dish_portions (sort theo portionId/dishId tăng dần, PESSIMISTIC_WRITE)
 * 2. inventory_items (sort theo inventoryItemId tăng dần, PESSIMISTIC_WRITE)
 * => Triệt tiêu deadlock AB-BA với createPrepBatch và deadlock giữa các batch KDS đồng thời.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BomStockDeductionService {

    public static final String TRANSACTION_TYPE_BOM_DEDUCTION = "BOM_DEDUCTION";
    public static final String PORTION_LEDGER_REASON_SALE_ORDER = "SALE_ORDER";
    public static final String DISH_AVAILABILITY_TOPIC = "/topic/dishes/availability";
    public static final String INVENTORY_STOCK_TOPIC = "/topic/inventory/stock";

    public record DishAvailabilityEvent(UUID dishId, Boolean isAvailable, String soldOutReason, Instant timestamp) {}

    public record InventoryStockEvent(
            UUID inventoryItemId,
            BigDecimal currentStock,
            BigDecimal minimumThreshold,
            String stockStatus,
            Instant timestamp) {}

    private final DishRecipeRepository dishRecipeRepository;
    private final DishPortionRepository dishPortionRepository;
    private final DishPortionLedgerRepository dishPortionLedgerRepository;
    private final DishRepository dishRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final KdsStockService kdsStockService;

    /**
     * Tự động trừ kho theo công thức BOM cho danh sách OrderItem vừa chuyển READY trên KDS.
     * - Kiểm tra actor nhất quán ngay đầu hàm (401 UNAUTHORIZED nếu thiếu).
     * - Ưu tiên trừ available_portions (suất đã sơ chế) trước với idempotency guard trên dish_portion_ledger.
     * - Chỉ UPDATE các dish_portions thực sự có thay đổi số suất.
     * - Khóa bi quan (PESSIMISTIC_WRITE) theo thứ tự UUID tăng dần trên dish_portions rồi inventory_items.
     * - Idempotent theo khóa BOM-{orderItemId}-{inventoryItemId} cho nguyên liệu thô; bỏ qua dòng ledger 0-đồng.
     */
    @Transactional
    public void deductForOrderItems(List<OrderItemEntity> items) {
        if (items == null || items.isEmpty()) {
            return;
        }

        List<OrderItemEntity> eligibleItems = items.stream()
                .filter(Objects::nonNull)
                .filter(i -> i.getId() != null && i.getDishId() != null && i.getQuantity() != null && i.getQuantity() > 0)
                .sorted(Comparator.comparing(
                        (OrderItemEntity i) -> i.getPortionId() != null ? i.getPortionId() : i.getDishId())
                        .thenComparing(OrderItemEntity::getId))
                .toList();
        if (eligibleItems.isEmpty()) {
            return;
        }

        UUID performedBy = getCurrentUserId();
        Instant now = Instant.now();

        // Nạp trước thông tin món (1 truy vấn) để phân luồng Kho 3 Tầng:
        // - Món nấu mẻ sẵn (is_batch_cooked = TRUE): ưu tiên trừ available_portions (Tầng C) trước, thiếu mới trừ BOM thô.
        // - Món nấu tươi theo đơn (is_batch_cooked = FALSE): trừ thẳng nguyên liệu thô theo công thức BOM (dish_recipes).
        Set<UUID> allEligibleDishIds = eligibleItems.stream()
                .map(OrderItemEntity::getDishId)
                .collect(Collectors.toSet());
        Map<UUID, DishEntity> dishById = dishRepository.findAllById(allEligibleDishIds).stream()
                .collect(Collectors.toMap(DishEntity::getId, d -> d, (a, b) -> a));

        // Bước 1: Khóa dish_portions theo thứ tự UUID cố định & trừ suất đã sơ chế (chỉ áp dụng cho món nấu mẻ sẵn)
        Map<UUID, Integer> rawServingsByItemId = new LinkedHashMap<>();
        Map<UUID, DishPortionEntity> lockedPortions = new HashMap<>();
        Set<UUID> dirtyPortionIds = new HashSet<>();
        List<DishPortionLedgerEntity> portionLedgerEntries = new ArrayList<>();

        for (OrderItemEntity item : eligibleItems) {
            int requestedQty = item.getQuantity();
            DishEntity dish = dishById.get(item.getDishId());
            boolean isBatchCooked = dish != null && Boolean.TRUE.equals(dish.getIsBatchCooked());
            int remainingRaw = requestedQty;

            if (isBatchCooked) {
                DishPortionEntity portion = resolveAndLockPortion(item, lockedPortions);
                if (portion != null) {
                    // Idempotency guard sau khi đã giữ PESSIMISTIC_WRITE lock trên dòng dish_portions
                    boolean alreadyDeductedFromPrep = dishPortionLedgerRepository
                            .existsByPortionIdAndReferenceIdAndReason(
                                    portion.getId(), item.getId(), PORTION_LEDGER_REASON_SALE_ORDER);
                    if (alreadyDeductedFromPrep) {
                        continue;
                    }

                    if (portion.getAvailablePortions() != null && portion.getAvailablePortions() > 0) {
                        int avail = portion.getAvailablePortions();
                        int fromPrep = Math.min(avail, requestedQty);
                        int newAvail = avail - fromPrep;
                        portion.setAvailablePortions(newAvail);
                        dirtyPortionIds.add(portion.getId());
                        portionLedgerEntries.add(DishPortionLedgerEntity.builder()
                                .id(UUID.randomUUID())
                                .portionId(portion.getId())
                                .changeQty(-fromPrep)
                                .balanceAfter(newAvail)
                                .reason(PORTION_LEDGER_REASON_SALE_ORDER)
                                .referenceId(item.getId())
                                .performedBy(performedBy)
                                .createdAt(now)
                                .build());
                        remainingRaw = requestedQty - fromPrep;
                        log.debug("Trừ {} suất đã sơ chế (portion {}) cho orderItem {}, còn lại {} suất trừ nguyên liệu thô",
                                fromPrep, portion.getId(), item.getId(), remainingRaw);
                    }
                }
            }

            if (remainingRaw > 0) {
                rawServingsByItemId.put(item.getId(), remainingRaw);
            }
        }

        if (!dirtyPortionIds.isEmpty()) {
            List<DishPortionEntity> dirtyPortions = dirtyPortionIds.stream()
                    .map(lockedPortions::get)
                    .filter(Objects::nonNull)
                    .toList();
            dishPortionRepository.saveAll(dirtyPortions);
            dishPortionLedgerRepository.saveAll(portionLedgerEntries);
        }

        if (rawServingsByItemId.isEmpty()) {
            return;
        }

        List<OrderItemEntity> rawItems = eligibleItems.stream()
                .filter(i -> rawServingsByItemId.containsKey(i.getId()))
                .toList();

        Set<UUID> dishIds = rawItems.stream()
                .map(OrderItemEntity::getDishId)
                .collect(Collectors.toSet());

        List<DishRecipeEntity> allRecipes = dishRecipeRepository.findByDishIdIn(dishIds);
        if (allRecipes.isEmpty()) {
            return;
        }

        Map<UUID, List<DishRecipeEntity>> recipesByDish = allRecipes.stream()
                .collect(Collectors.groupingBy(DishRecipeEntity::getDishId));

        // Bước 2: Khóa dòng nguyên liệu theo thứ tự UUID tăng dần (PESSIMISTIC_WRITE) chống lost update & deadlock
        List<UUID> sortedInventoryIds = allRecipes.stream()
                .map(DishRecipeEntity::getInventoryItemId)
                .filter(Objects::nonNull)
                .distinct()
                .sorted(Comparator.naturalOrder())
                .toList();

        Map<UUID, InventoryItemEntity> inventoryMap = new HashMap<>();
        for (UUID invId : sortedInventoryIds) {
            inventoryItemRepository.findByIdForUpdate(invId)
                    .ifPresent(inv -> inventoryMap.put(inv.getId(), inv));
        }

        if (inventoryMap.isEmpty()) {
            return;
        }

        Set<UUID> touchedInventoryIds = new HashSet<>();
        List<InventoryTransactionEntity> ledgerEntries = new ArrayList<>();

        for (OrderItemEntity item : rawItems) {
            int rawServingsCount = rawServingsByItemId.getOrDefault(item.getId(), 0);
            if (rawServingsCount <= 0) {
                continue;
            }
            List<DishRecipeEntity> dishRecipes = recipesByDish.get(item.getDishId());
            if (dishRecipes == null || dishRecipes.isEmpty()) {
                continue;
            }

            BigDecimal servings = BigDecimal.valueOf(rawServingsCount);
            String dishLabel = item.getDish() != null && item.getDish().getName() != null
                    ? item.getDish().getName()
                    : (item.getDishNameSnapshot() != null ? item.getDishNameSnapshot() : item.getDishId().toString());

            for (DishRecipeEntity recipe : dishRecipes) {
                InventoryItemEntity inv = inventoryMap.get(recipe.getInventoryItemId());
                if (inv == null) {
                    continue;
                }

                // Kiểm tra idempotency SAU khi đã giữ PESSIMISTIC_WRITE lock trên dòng nguyên liệu
                String idempotencyKey = buildIdempotencyKey(item.getId(), inv.getId());
                if (inventoryTransactionRepository.findByIdempotencyKey(idempotencyKey).isPresent()) {
                    continue;
                }

                BigDecimal effectivePerServing = DishBomService.calculateEffectiveQuantity(
                        recipe.getQuantityRequired(),
                        recipe.getWastageRate());
                BigDecimal requiredTotal = effectivePerServing.multiply(servings)
                        .setScale(3, RoundingMode.HALF_UP);
                if (requiredTotal.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }

                BigDecimal currentStock = inv.getCurrentStock() != null
                        ? inv.getCurrentStock()
                        : BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP);
                BigDecimal newStock = currentStock.subtract(requiredTotal).setScale(3, RoundingMode.HALF_UP);
                BigDecimal actualDeducted = requiredTotal;

                if (newStock.compareTo(BigDecimal.ZERO) < 0) {
                    log.warn("Tồn kho nguyên liệu {} ({}) không đủ để trừ BOM ({} < {}), ép tồn về 0",
                            inv.getName(), inv.getId(), currentStock, requiredTotal);
                    actualDeducted = currentStock.max(BigDecimal.ZERO).setScale(3, RoundingMode.HALF_UP);
                    newStock = BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP);
                }

                inv.setCurrentStock(newStock);
                inv.setUpdatedAt(now);
                touchedInventoryIds.add(inv.getId());

                // Chỉ ghi sổ cái khi thực sự có lượng nguyên liệu bị trừ (> 0), tránh rác dòng 0-đồng
                if (actualDeducted.compareTo(BigDecimal.ZERO) > 0) {
                    long unitCost = inv.getCostPerUnit() != null ? inv.getCostPerUnit() : 0L;
                    long totalCostVnd = actualDeducted.multiply(BigDecimal.valueOf(unitCost))
                            .setScale(0, RoundingMode.HALF_UP)
                            .longValue();
                    ledgerEntries.add(InventoryTransactionEntity.builder()
                            .id(UUID.randomUUID())
                            .inventoryItemId(inv.getId())
                            .transactionType(TRANSACTION_TYPE_BOM_DEDUCTION)
                            .quantityChange(actualDeducted.negate())
                            .balanceAfter(newStock)
                            .costPrice(totalCostVnd)
                            .referenceId(item.getId())
                            .notes("Tự động trừ kho BOM: " + dishLabel + " x" + rawServingsCount)
                            .idempotencyKey(idempotencyKey)
                            .performedBy(performedBy)
                            .createdAt(now)
                            .build());
                }
            }
        }

        if (touchedInventoryIds.isEmpty()) {
            return;
        }

        List<InventoryItemEntity> updatedItems = touchedInventoryIds.stream()
                .map(inventoryMap::get)
                .filter(Objects::nonNull)
                .toList();
        inventoryItemRepository.saveAll(updatedItems);

        if (!ledgerEntries.isEmpty()) {
            inventoryTransactionRepository.saveAll(ledgerEntries);
        }

        List<InventoryStockEvent> stockEvents = updatedItems.stream()
                .map(inv -> new InventoryStockEvent(
                        inv.getId(),
                        inv.getCurrentStock(),
                        inv.getMinimumThreshold(),
                        DishBomService.resolveStockStatus(inv.getCurrentStock(), inv.getMinimumThreshold()),
                        now))
                .toList();
        publishInventoryStockAfterCommit(stockEvents);

        autoLockAffectedDishes(touchedInventoryIds, inventoryMap, now);

        // Tính lại số phần còn làm được từ nguyên liệu ngay sau khi trừ kho,
        // để màn tồn kho theo món và khóa món tự động cập nhật theo suất bán.
        if (kdsStockService != null) {
            kdsStockService.recomputeDishPortionsFromIngredients(now);
        }
    }

    private DishPortionEntity resolveAndLockPortion(
            OrderItemEntity item,
            Map<UUID, DishPortionEntity> lockedPortions) {
        if (item.getPortionId() != null) {
            if (lockedPortions.containsKey(item.getPortionId())) {
                return lockedPortions.get(item.getPortionId());
            }
            Optional<DishPortionEntity> locked = dishPortionRepository.findByIdForUpdate(item.getPortionId());
            if (locked.isPresent()) {
                lockedPortions.put(locked.get().getId(), locked.get());
                return locked.get();
            }
        }

        Optional<DishPortionEntity> defaultPortion = dishPortionRepository.findDefaultByDishIdForUpdate(item.getDishId());
        if (defaultPortion.isPresent()) {
            DishPortionEntity p = defaultPortion.get();
            lockedPortions.putIfAbsent(p.getId(), p);
            return lockedPortions.get(p.getId());
        }
        return null;
    }

    private void autoLockAffectedDishes(
            Set<UUID> touchedInventoryIds,
            Map<UUID, InventoryItemEntity> updatedInventoryMap,
            Instant now) {
        List<DishRecipeEntity> relatedRecipes = dishRecipeRepository.findByInventoryItemIdIn(touchedInventoryIds);
        if (relatedRecipes.isEmpty()) {
            return;
        }

        Set<UUID> candidateDishIds = relatedRecipes.stream()
                .map(DishRecipeEntity::getDishId)
                .collect(Collectors.toSet());

        List<DishEntity> candidateDishes = dishRepository.findAllById(candidateDishIds);
        Map<UUID, List<DishRecipeEntity>> recipesByDish = relatedRecipes.stream()
                .collect(Collectors.groupingBy(DishRecipeEntity::getDishId));

        List<DishEntity> dishesToLock = new ArrayList<>();
        List<DishAvailabilityEvent> events = new ArrayList<>();

        for (DishEntity dish : candidateDishes) {
            if (!Boolean.TRUE.equals(dish.getIsAvailable())) {
                continue;
            }
            if (Boolean.FALSE.equals(dish.getAutoStockoutLock())) {
                continue;
            }

            List<DishRecipeEntity> dishRecipes = recipesByDish.getOrDefault(dish.getId(), List.of());
            String lackingIngredientName = null;

            for (DishRecipeEntity recipe : dishRecipes) {
                InventoryItemEntity inv = updatedInventoryMap.get(recipe.getInventoryItemId());
                if (inv == null) {
                    continue;
                }
                BigDecimal currentStock = inv.getCurrentStock() != null ? inv.getCurrentStock() : BigDecimal.ZERO;
                BigDecimal minThreshold = inv.getMinimumThreshold() != null ? inv.getMinimumThreshold() : BigDecimal.ZERO;
                BigDecimal oneServingNeed = DishBomService.calculateEffectiveQuantity(
                        recipe.getQuantityRequired(),
                        recipe.getWastageRate());

                boolean belowSafeThreshold = minThreshold.compareTo(BigDecimal.ZERO) > 0
                        && currentStock.compareTo(minThreshold) <= 0;
                boolean cannotMakeOneServing = oneServingNeed.compareTo(BigDecimal.ZERO) > 0
                        && currentStock.compareTo(oneServingNeed) < 0;

                if (belowSafeThreshold || cannotMakeOneServing) {
                    lackingIngredientName = inv.getName();
                    break;
                }
            }

            if (lackingIngredientName != null) {
                String reason = "Tự động khóa: Hết/dưới ngưỡng nguyên liệu " + lackingIngredientName;
                dish.setIsAvailable(false);
                dish.setSoldOutReason(reason);
                dish.setUpdatedAt(now);
                dishesToLock.add(dish);
                events.add(new DishAvailabilityEvent(dish.getId(), false, reason, now));
                log.info("Tự động khóa món {} ({}) do {}", dish.getName(), dish.getId(), reason);
            }
        }

        if (!dishesToLock.isEmpty()) {
            dishRepository.saveAll(dishesToLock);
            publishDishAvailabilityAfterCommit(events);
        }
    }

    private void publishInventoryStockAfterCommit(List<InventoryStockEvent> events) {
        if (messagingTemplate == null || events.isEmpty()) {
            return;
        }
        Runnable sendTask = () -> {
            for (InventoryStockEvent event : events) {
                try {
                    messagingTemplate.convertAndSend(INVENTORY_STOCK_TOPIC, event);
                } catch (Exception ex) {
                    log.warn("Không thể broadcast tồn kho nguyên liệu {} qua STOMP: {}",
                            event.inventoryItemId(), ex.getMessage());
                }
            }
        };

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendTask.run();
                }
            });
        } else {
            sendTask.run();
        }
    }

    private void publishDishAvailabilityAfterCommit(List<DishAvailabilityEvent> events) {
        if (messagingTemplate == null || events.isEmpty()) {
            return;
        }
        Runnable sendTask = () -> {
            for (DishAvailabilityEvent event : events) {
                try {
                    messagingTemplate.convertAndSend(DISH_AVAILABILITY_TOPIC, event);
                } catch (Exception ex) {
                    log.warn("Không thể broadcast sự kiện khóa món {} qua STOMP: {}", event.dishId(), ex.getMessage());
                }
            }
        };

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendTask.run();
                }
            });
        } else {
            sendTask.run();
        }
    }

    private UUID getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserEntity currentUser
                && currentUser.getId() != null) {
            return currentUser.getId();
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không xác định được người dùng hiện tại");
    }

    public static String buildIdempotencyKey(UUID orderItemId, UUID inventoryItemId) {
        return "BOM-" + orderItemId + "-" + inventoryItemId;
    }
}
