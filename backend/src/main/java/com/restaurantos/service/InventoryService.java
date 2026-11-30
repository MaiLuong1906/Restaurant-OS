package com.restaurantos.service;

import com.restaurantos.dto.InventoryItemDetailResponse;
import com.restaurantos.dto.InventoryItemStockResponse;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.SupplierEntity;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import com.restaurantos.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class InventoryService {

    private final InventoryItemRepository inventoryItemRepository;
    private final SupplierRepository supplierRepository;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final DishRecipeRepository dishRecipeRepository;
    private final DishRepository dishRepository;

    @Transactional(readOnly = true)
    public List<InventoryItemStockResponse> getInventoryItems(String status, String q) {
        List<InventoryItemEntity> items = inventoryItemRepository.findAll(Sort.by(Sort.Direction.ASC, "name"));

        Set<UUID> supplierIds = items.stream()
                .map(InventoryItemEntity::getPreferredSupplierId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<UUID, String> supplierNames = supplierIds.isEmpty()
                ? Map.of()
                : supplierRepository.findAllById(supplierIds).stream()
                        .collect(Collectors.toMap(SupplierEntity::getId, SupplierEntity::getName));

        String normalizedStatus = status != null && !status.isBlank()
                ? status.trim().toLowerCase(Locale.ROOT)
                : null;
        String normalizedQuery = q != null && !q.isBlank()
                ? q.trim().toLowerCase(Locale.ROOT)
                : null;

        return items.stream()
                .map(item -> toStockResponse(item, supplierNames.get(item.getPreferredSupplierId())))
                .filter(dto -> normalizedStatus == null || dto.getStatus().equals(normalizedStatus))
                .filter(dto -> normalizedQuery == null || matchesQuery(dto, normalizedQuery))
                .toList();
    }

    @Transactional(readOnly = true)
    public InventoryItemDetailResponse getInventoryItemDetail(UUID id) {
        InventoryItemEntity item = inventoryItemRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nguyên liệu với ID: " + id));

        String supplierName = item.getPreferredSupplierId() != null
                ? supplierRepository.findById(item.getPreferredSupplierId())
                        .map(SupplierEntity::getName)
                        .orElse(null)
                : null;

        List<InventoryItemDetailResponse.TransactionDto> recentTransactions =
                inventoryTransactionRepository.findTop10ByInventoryItemIdOrderByCreatedAtDesc(id).stream()
                        .map(tx -> InventoryItemDetailResponse.TransactionDto.builder()
                                .id(tx.getId())
                                .transactionType(tx.getTransactionType())
                                .quantityChange(tx.getQuantityChange())
                                .balanceAfter(tx.getBalanceAfter())
                                .costPrice(tx.getCostPrice())
                                .referenceId(tx.getReferenceId())
                                .notes(tx.getNotes())
                                .performedBy(tx.getPerformedBy())
                                .createdAt(tx.getCreatedAt())
                                .build())
                        .toList();

        List<DishRecipeEntity> recipes = dishRecipeRepository.findByInventoryItemId(id);
        Set<UUID> dishIds = recipes.stream()
                .map(DishRecipeEntity::getDishId)
                .collect(Collectors.toSet());
        Map<UUID, String> dishNames = dishIds.isEmpty()
                ? Map.of()
                : dishRepository.findAllById(dishIds).stream()
                        .collect(Collectors.toMap(DishEntity::getId, DishEntity::getName));

        List<InventoryItemDetailResponse.BomDishDto> usedInDishes = recipes.stream()
                .map(recipe -> InventoryItemDetailResponse.BomDishDto.builder()
                        .dishId(recipe.getDishId())
                        .dishName(dishNames.getOrDefault(recipe.getDishId(), ""))
                        .quantityRequired(recipe.getQuantityRequired())
                        .build())
                .toList();

        return InventoryItemDetailResponse.builder()
                .id(item.getId())
                .code(item.getCode())
                .name(item.getName())
                .unit(item.getUnit())
                .currentStock(item.getCurrentStock())
                .minimumThreshold(item.getMinimumThreshold())
                .costPerUnit(item.getCostPerUnit())
                .totalValue(calculateTotalValue(item.getCurrentStock(), item.getCostPerUnit()))
                .status(resolveStatus(item.getCurrentStock(), item.getMinimumThreshold()))
                .preferredSupplierId(item.getPreferredSupplierId())
                .preferredSupplierName(supplierName)
                .recentTransactions(recentTransactions)
                .usedInDishes(usedInDishes)
                .build();
    }

    private InventoryItemStockResponse toStockResponse(InventoryItemEntity item, String supplierName) {
        return InventoryItemStockResponse.builder()
                .id(item.getId())
                .code(item.getCode())
                .name(item.getName())
                .unit(item.getUnit())
                .currentStock(item.getCurrentStock())
                .minimumThreshold(item.getMinimumThreshold())
                .costPerUnit(item.getCostPerUnit())
                .totalValue(calculateTotalValue(item.getCurrentStock(), item.getCostPerUnit()))
                .status(resolveStatus(item.getCurrentStock(), item.getMinimumThreshold()))
                .preferredSupplierId(item.getPreferredSupplierId())
                .preferredSupplierName(supplierName)
                .build();
    }

    private long calculateTotalValue(BigDecimal currentStock, Long costPerUnit) {
        if (currentStock == null || costPerUnit == null) {
            return 0L;
        }
        return currentStock.multiply(BigDecimal.valueOf(costPerUnit))
                .setScale(0, RoundingMode.HALF_UP)
                .longValue();
    }

    private String resolveStatus(BigDecimal currentStock, BigDecimal minimumThreshold) {
        if (currentStock == null || currentStock.compareTo(BigDecimal.ZERO) <= 0) {
            return "out";
        }
        if (minimumThreshold != null && currentStock.compareTo(minimumThreshold) <= 0) {
            return "low";
        }
        return "ok";
    }

    private boolean matchesQuery(InventoryItemStockResponse dto, String query) {
        boolean nameMatch = dto.getName() != null && dto.getName().toLowerCase(Locale.ROOT).contains(query);
        boolean codeMatch = dto.getCode() != null && dto.getCode().toLowerCase(Locale.ROOT).contains(query);
        return nameMatch || codeMatch;
    }
}
