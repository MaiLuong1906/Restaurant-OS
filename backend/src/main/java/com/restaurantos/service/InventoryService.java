package com.restaurantos.service;

import com.restaurantos.dto.InventoryItemDetailResponse;
import com.restaurantos.dto.InventoryItemStockResponse;
import com.restaurantos.dto.InventoryStockInRequest;
import com.restaurantos.dto.InventoryStockInResponse;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.InventoryTransactionEntity;
import com.restaurantos.entity.SupplierEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import com.restaurantos.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class InventoryService {

    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final InventoryItemRepository inventoryItemRepository;
    private final SupplierRepository supplierRepository;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final DishRecipeRepository dishRecipeRepository;
    private final DishRepository dishRepository;

    @Transactional(readOnly = true)
    public List<InventoryItemStockResponse> getInventoryItems(String status, String q) {
        return getInventoryItems(status, q, null);
    }

    @Transactional(readOnly = true)
    public List<InventoryItemStockResponse> getInventoryItems(String status, String q, Boolean lowStock) {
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
                .map(item -> toStockResponse(item, item.getPreferredSupplierId() == null
                        ? null : supplierNames.get(item.getPreferredSupplierId())))
                .filter(dto -> normalizedStatus == null || dto.getStatus().equals(normalizedStatus))
                .filter(dto -> !Boolean.TRUE.equals(lowStock)
                        || "low".equals(dto.getStatus()) || "out".equals(dto.getStatus()))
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

    @Transactional
    public InventoryStockInResponse stockIn(InventoryStockInRequest req) {
        if (req == null || req.getItemId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "itemId không được để trống");
        }
        if (req.getQuantity() == null || req.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số lượng nhập phải lớn hơn 0");
        }
        if (req.getUnitCost() == null || req.getUnitCost() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Đơn giá nhập không được âm");
        }
        if (req.getIdempotencyKey() == null || req.getIdempotencyKey().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "idempotencyKey không được để trống");
        }

        UUID performedBy = getCurrentUserId();

        String idemKey = req.getIdempotencyKey().trim();
        Optional<InventoryTransactionEntity> existingTx = inventoryTransactionRepository.findByIdempotencyKey(idemKey);
        if (existingTx.isPresent()) {
            InventoryTransactionEntity tx = existingTx.get();
            if (!tx.getInventoryItemId().equals(req.getItemId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "idempotencyKey đã được sử dụng cho nguyên liệu khác");
            }
            InventoryItemEntity currentItem = inventoryItemRepository.findById(tx.getInventoryItemId()).orElse(null);
            BigDecimal currentStock = currentItem != null ? currentItem.getCurrentStock() : tx.getBalanceAfter();
            Long currentCost = currentItem != null ? currentItem.getCostPerUnit() : tx.getCostPrice();
            return InventoryStockInResponse.builder()
                    .itemId(tx.getInventoryItemId())
                    .newStock(currentStock)
                    .newCostPerUnit(currentCost)
                    .balanceAfter(tx.getBalanceAfter())
                    .transactionId(tx.getId())
                    .build();
        }

        InventoryItemEntity item = inventoryItemRepository.findByIdForUpdate(req.getItemId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy nguyên liệu với ID: " + req.getItemId()));

        String supplierName = null;
        if (req.getSupplierId() != null) {
            SupplierEntity supplier = supplierRepository.findById(req.getSupplierId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Không tìm thấy nhà cung cấp với ID: " + req.getSupplierId()));
            supplierName = supplier.getName();
        }

        BigDecimal inQty = req.getQuantity().setScale(3, RoundingMode.HALF_UP);
        if (inQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số lượng nhập phải lớn hơn 0");
        }
        Instant now = ZonedDateTime.now(VIETNAM_ZONE).toInstant();
        String combinedNotes = buildStockInNotes(supplierName, req.getNotes());

        InventoryTransactionEntity tx = applyPurchaseIn(
                item, inQty, req.getUnitCost(), null, combinedNotes, idemKey, performedBy, now);

        return InventoryStockInResponse.builder()
                .itemId(item.getId())
                .newStock(item.getCurrentStock())
                .newCostPerUnit(item.getCostPerUnit())
                .balanceAfter(item.getCurrentStock())
                .transactionId(tx.getId())
                .build();
    }

    /**
     * Cộng tồn kho, tính lại giá vốn bình quân gia quyền (HALF_UP VND) và ghi sổ cái PURCHASE_IN.
     * Dùng chung cho nhập kho trực tiếp (INV-2) và nhận hàng theo PO (INV-3).
     */
    public InventoryTransactionEntity applyPurchaseIn(
            InventoryItemEntity item,
            BigDecimal inQty,
            Long unitCost,
            UUID referenceId,
            String notes,
            String idempotencyKey,
            UUID performedBy,
            Instant now) {
        BigDecimal oldStock = item.getCurrentStock() != null ? item.getCurrentStock() : BigDecimal.ZERO;
        BigDecimal effectiveOldStock = oldStock.max(BigDecimal.ZERO);
        long oldCost = item.getCostPerUnit() != null ? item.getCostPerUnit() : 0L;

        BigDecimal newStock = oldStock.add(inQty).setScale(3, RoundingMode.HALF_UP);

        BigDecimal oldTotalValue = effectiveOldStock.multiply(BigDecimal.valueOf(oldCost));
        BigDecimal inTotalValue = inQty.multiply(BigDecimal.valueOf(unitCost));
        BigDecimal denominator = effectiveOldStock.add(inQty);
        long newCostPerUnit = oldTotalValue.add(inTotalValue)
                .divide(denominator, 0, RoundingMode.HALF_UP)
                .longValueExact();

        item.setCurrentStock(newStock);
        item.setCostPerUnit(newCostPerUnit);
        item.setUpdatedAt(now);
        inventoryItemRepository.save(item);

        UUID txId = UUID.randomUUID();
        InventoryTransactionEntity tx = InventoryTransactionEntity.builder()
                .id(txId)
                .inventoryItemId(item.getId())
                .transactionType("PURCHASE_IN")
                .quantityChange(inQty)
                .balanceAfter(newStock)
                .costPrice(unitCost)
                .referenceId(referenceId)
                .notes(notes)
                .idempotencyKey(idempotencyKey)
                .performedBy(performedBy)
                .createdAt(now)
                .build();
        inventoryTransactionRepository.save(tx);
        return tx;
    }

    private String buildStockInNotes(String supplierName, String rawNotes) {
        String trimmedNotes = rawNotes != null && !rawNotes.isBlank() ? rawNotes.trim() : null;
        if (supplierName != null && !supplierName.isBlank() && trimmedNotes != null) {
            return "NCC: " + supplierName + " - " + trimmedNotes;
        }
        if (supplierName != null && !supplierName.isBlank()) {
            return "NCC: " + supplierName;
        }
        return trimmedNotes;
    }

    private UUID getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserEntity currentUser
                && currentUser.getId() != null) {
            return currentUser.getId();
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không xác định được người dùng hiện tại");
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
