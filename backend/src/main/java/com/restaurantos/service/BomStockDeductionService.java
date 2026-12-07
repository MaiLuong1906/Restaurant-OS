package com.restaurantos.service;

import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.InventoryTransactionEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import com.restaurantos.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Service tự động trừ kho theo định lượng BOM khi bếp bắt đầu/hoàn tất chế biến
 * và tự động khóa món khi nguyên liệu xuống dưới ngưỡng an toàn (UC_OWN_03).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BomStockDeductionService {

    public static final String TRANSACTION_TYPE_BOM_DEDUCTION = "BOM_DEDUCTION";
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
    private final DishRepository dishRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;

    /**
     * Tự động trừ kho theo công thức BOM cho danh sách OrderItem vừa được bếp chế biến.
     * - Idempotent theo khóa BOM-{orderItemId}-{inventoryItemId}: gọi lại nhiều lần chỉ trừ 1 lần.
     * - Không chặn bếp nếu tồn kho thực tế thấp hơn lượng cần trừ (trừ tối đa về 0 + ghi log cảnh báo).
     * - Tự động khóa các món đang bật autoStockoutLock nếu nguyên liệu không còn đủ/dưới ngưỡng an toàn.
     */
    @Transactional
    public void deductForOrderItems(List<OrderItemEntity> items) {
        if (items == null || items.isEmpty()) {
            return;
        }

        List<OrderItemEntity> eligibleItems = items.stream()
                .filter(Objects::nonNull)
                .filter(i -> i.getId() != null && i.getDishId() != null && i.getQuantity() != null && i.getQuantity() > 0)
                .toList();
        if (eligibleItems.isEmpty()) {
            return;
        }

        Set<UUID> dishIds = eligibleItems.stream()
                .map(OrderItemEntity::getDishId)
                .collect(Collectors.toSet());

        List<DishRecipeEntity> allRecipes = dishRecipeRepository.findByDishIdIn(dishIds);
        if (allRecipes.isEmpty()) {
            return;
        }

        Map<UUID, List<DishRecipeEntity>> recipesByDish = allRecipes.stream()
                .collect(Collectors.groupingBy(DishRecipeEntity::getDishId));

        Set<UUID> inventoryItemIds = allRecipes.stream()
                .map(DishRecipeEntity::getInventoryItemId)
                .collect(Collectors.toSet());

        Map<UUID, InventoryItemEntity> inventoryMap = new HashMap<>(
                inventoryItemRepository.findAllById(inventoryItemIds).stream()
                        .collect(Collectors.toMap(InventoryItemEntity::getId, Function.identity()))
        );

        if (inventoryMap.isEmpty()) {
            return;
        }

        Instant now = Instant.now();
        UUID performedBy = resolveActorUserId();
        Set<UUID> touchedInventoryIds = new HashSet<>();
        List<InventoryTransactionEntity> ledgerEntries = new ArrayList<>();

        for (OrderItemEntity item : eligibleItems) {
            List<DishRecipeEntity> dishRecipes = recipesByDish.get(item.getDishId());
            if (dishRecipes == null || dishRecipes.isEmpty()) {
                continue;
            }

            BigDecimal servings = BigDecimal.valueOf(item.getQuantity());
            String dishLabel = item.getDish() != null && item.getDish().getName() != null
                    ? item.getDish().getName()
                    : item.getDishId().toString();

            for (DishRecipeEntity recipe : dishRecipes) {
                InventoryItemEntity inv = inventoryMap.get(recipe.getInventoryItemId());
                if (inv == null) {
                    continue;
                }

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

                if (performedBy != null) {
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
                            .notes("Tự động trừ kho BOM: " + dishLabel + " x" + item.getQuantity())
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

    private UUID resolveActorUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserEntity currentUser
                && currentUser.getId() != null) {
            return currentUser.getId();
        }
        return userRepository.findAll().stream()
                .map(UserEntity::getId)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    public static String buildIdempotencyKey(UUID orderItemId, UUID inventoryItemId) {
        return "BOM-" + orderItemId + "-" + inventoryItemId;
    }
}
