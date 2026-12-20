package com.restaurantos.service;

import com.restaurantos.dto.CreatePrepBatchRequest;
import com.restaurantos.dto.IngredientCountDto;
import com.restaurantos.dto.PortionAdjustDto;
import com.restaurantos.dto.CreateStockCountRequest;
import com.restaurantos.dto.CreateWastageRequest;
import com.restaurantos.dto.PrepBatchDto;
import com.restaurantos.dto.StockCountSessionDto;
import com.restaurantos.dto.StockItemWithStatusDto;
import com.restaurantos.dto.WasteLogDto;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.DishPortionLedgerEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.InventoryTransactionEntity;
import com.restaurantos.entity.KitchenWastageEntity;
import com.restaurantos.entity.PrepBatchEntity;
import com.restaurantos.entity.StockAuditItemEntity;
import com.restaurantos.entity.StockAuditSessionEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.DishPortionLedgerRepository;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import com.restaurantos.repository.KitchenWastageRepository;
import com.restaurantos.repository.PrepBatchRepository;
import com.restaurantos.repository.StockAuditItemRepository;
import com.restaurantos.repository.StockAuditSessionRepository;
import com.restaurantos.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class KdsStockService {

    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final DishRepository dishRepository;
    private final DishPortionRepository dishPortionRepository;
    private final DishPortionLedgerRepository dishPortionLedgerRepository;
    private final DishRecipeRepository dishRecipeRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final PrepBatchRepository prepBatchRepository;
    private final StockAuditSessionRepository stockAuditSessionRepository;
    private final StockAuditItemRepository stockAuditItemRepository;
    private final KitchenWastageRepository kitchenWastageRepository;
    private final UserRepository userRepository;

    private static final Set<String> VALID_WASTE_REASONS = Set.of(
            "Nấu hỏng",
            "Nguyên liệu hết hạn",
            "Rơi vỡ",
            "Khách trả lại",
            "Lý do khác");

    /**
     * Case 6: Liệt kê tồn kho suất ăn KDS từ dishes + dish_portions (portion mặc
     * định).
     */
    public List<StockItemWithStatusDto> listStock() {
        List<DishEntity> dishes = dishRepository.findAll();
        Map<UUID, DishPortionEntity> defaultPortionByDish = dishPortionRepository.findAll().stream()
                .filter(p -> Boolean.TRUE.equals(p.getIsDefault()))
                .collect(Collectors.toMap(
                        DishPortionEntity::getDishId,
                        p -> p,
                        (a, b) -> a));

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
                .batchCooked(Boolean.TRUE.equals(dish.getIsBatchCooked()))
                .bom(null)
                .status(status)
                .build();
    }


    /** Bếp chỉnh trực tiếp số phần còn lại (tăng/giảm), ghi lịch sử, khóa/mở món tương ứng. */
    @Transactional
    public PortionAdjustDto.Result adjustDishPortions(UUID dishId, PortionAdjustDto.Request req) {
        DishEntity dish = dishRepository.findById(dishId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy món"));
        DishPortionEntity portion = dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Món chưa có khẩu phần để chỉnh"));
        int oldPortions = portion.getAvailablePortions() != null ? portion.getAvailablePortions() : 0;
        int newPortions = req.getPortions();
        Instant now = Instant.now();
        portion.setAvailablePortions(newPortions);
        dishPortionRepository.save(portion);
        if (newPortions == 0) {
            dish.setIsAvailable(false);
            dish.setSoldOutReason("Bếp báo hết: chỉnh số phần còn 0");
        } else {
            dish.setIsAvailable(true);
            dish.setSoldOutReason(null);
        }
        dish.setUpdatedAt(now);
        dishRepository.save(dish);
        String reason = req.getReason() != null ? req.getReason().trim().replace("|", "/") : "";
        String ledgerReason = "KDS_ADJUST|" + oldPortions + "->" + newPortions
                + (reason.isEmpty() ? "" : "|" + reason);
        if (ledgerReason.length() > 200) ledgerReason = ledgerReason.substring(0, 200);
        dishPortionLedgerRepository.save(DishPortionLedgerEntity.builder()
                .id(UUID.randomUUID())
                .portionId(portion.getId())
                .changeQty(newPortions - oldPortions)
                .balanceAfter(newPortions)
                .reason(ledgerReason)
                .performedBy(getCurrentUserId())
                .createdAt(now)
                .build());
        int threshold = portion.getLowStockThreshold() != null ? portion.getLowStockThreshold() : 3;
        return PortionAdjustDto.Result.builder()
                .dishId(dish.getId())
                .dishName(dish.getName())
                .oldPortions(oldPortions)
                .newPortions(newPortions)
                .status(newPortions == 0 ? "hết" : newPortions <= threshold ? "sắp hết" : "đủ")
                .isAvailable(newPortions > 0)
                .build();
    }

    /** Lịch sử chỉnh số phần cho quản lý xem; không người chốt. */
    public List<PortionAdjustDto.HistoryItem> listPortionAdjustmentHistory() {
        Map<UUID, DishPortionEntity> portionById = dishPortionRepository.findAll().stream()
                .collect(Collectors.toMap(DishPortionEntity::getId, p -> p));
        Map<UUID, String> dishNameById = dishRepository.findAll().stream()
                .collect(Collectors.toMap(DishEntity::getId, DishEntity::getName));
        return dishPortionLedgerRepository.findByReasonStartingWithOrderByCreatedAtDesc("KDS_ADJUST")
                .stream().limit(50).map(entry -> {
                    DishPortionEntity portion = portionById.get(entry.getPortionId());
                    String[] parts = entry.getReason().split("\\|", 3);
                    int newPortions = entry.getBalanceAfter() != null ? entry.getBalanceAfter() : 0;
                    int oldPortions = newPortions - (entry.getChangeQty() != null ? entry.getChangeQty() : 0);
                    return PortionAdjustDto.HistoryItem.builder()
                            .adjustedAt(entry.getCreatedAt())
                            .dishName(portion != null
                                    ? dishNameById.getOrDefault(portion.getDishId(), "Món")
                                    : "Món")
                            .oldPortions(oldPortions)
                            .newPortions(newPortions)
                            .reason(parts.length > 2 && !parts[2].isBlank() ? parts[2] : null)
                            .build();
                }).collect(Collectors.toList());
    }

    private UUID getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserEntity currentUser
                && currentUser.getId() != null) {
            return currentUser.getId();
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không xác định được người dùng hiện tại");
    }

    /**
     * Case 7: Ghi nhận mẻ chế biến mới trong 1 transaction.
     * Tăng available_portions + trừ kho theo dish_recipes + ghi 1 dòng prep_batches
     * cho nguyên liệu chính.
     */
    @Transactional
    public PrepBatchDto createPrepBatch(CreatePrepBatchRequest req, String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<PrepBatchEntity> existing = prepBatchRepository.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                PrepBatchEntity b = existing.get();
                UUID resolvedDishId = b.getDishId() != null ? b.getDishId() : req.getDishId();
                String resolvedDishName = dishRepository.findById(resolvedDishId)
                        .map(DishEntity::getName)
                        .orElse("Món ăn");
                return PrepBatchDto.builder()
                        .id(b.getId())
                        .dishId(resolvedDishId)
                        .dishName(resolvedDishName)
                        .portions(b.getPortions() != null ? b.getPortions() : req.getPortions())
                        .createdAt(b.getPreppedAt())
                        .build();
            }
        }

        DishEntity dish = dishRepository.findById(req.getDishId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy món ăn: " + req.getDishId()));

        // Tuân thủ Global Lock Ordering: khóa dish_portions TRƯỚC inventory_items (khớp BomStockDeductionService)
        DishPortionEntity portion = dishPortionRepository.findDefaultByDishIdForUpdate(req.getDishId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy portion mặc định của món: " + req.getDishId()));

        List<DishRecipeEntity> recipes = dishRecipeRepository.findByDishId(req.getDishId()).stream()
                .sorted(java.util.Comparator.comparing(DishRecipeEntity::getInventoryItemId))
                .toList();
        if (recipes.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Món ăn chưa có công thức định lượng (BOM)");
        }

        UUID batchId = UUID.randomUUID();
        Instant now = Instant.now();
        UUID performedBy = getCurrentUserId();

        BigDecimal multiplier = BigDecimal.valueOf(req.getPortions());
        List<InventoryItemEntity> itemsToSave = new ArrayList<>();
        List<InventoryTransactionEntity> ledgerEntries = new ArrayList<>();
        InventoryItemEntity primaryItem = null;
        BigDecimal primaryRequired = BigDecimal.ZERO;
        BigDecimal maxQtyRequired = BigDecimal.valueOf(-1);

        for (DishRecipeEntity recipe : recipes) {
            InventoryItemEntity inv = inventoryItemRepository.findByIdForUpdate(recipe.getInventoryItemId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Không tìm thấy nguyên liệu trong kho: " + recipe.getInventoryItemId()));
            BigDecimal effectivePerServing = DishBomService.calculateEffectiveQuantity(
                    recipe.getQuantityRequired(),
                    recipe.getWastageRate());
            BigDecimal required = effectivePerServing.multiply(multiplier).setScale(3, RoundingMode.HALF_UP);
            if (inv.getCurrentStock().compareTo(required) < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Không đủ nguyên liệu '" + inv.getName() + "' (cần " + required + ", còn "
                                + inv.getCurrentStock() + ")");
            }
            BigDecimal newStock = inv.getCurrentStock().subtract(required).setScale(3, RoundingMode.HALF_UP);
            inv.setCurrentStock(newStock);
            itemsToSave.add(inv);

            long costPrice = inv.getCostPerUnit() != null ? inv.getCostPerUnit() : 0L;
            ledgerEntries.add(InventoryTransactionEntity.builder()
                    .id(UUID.randomUUID())
                    .inventoryItemId(inv.getId())
                    .transactionType("SALE_BOM_OUT")
                    .quantityChange(required.negate())
                    .balanceAfter(newStock)
                    .costPrice(costPrice)
                    .referenceId(batchId)
                    .notes("Sơ chế " + dish.getName() + " x" + req.getPortions() + " suất — " + inv.getName())
                    .idempotencyKey("PREP-" + batchId + "-" + inv.getId())
                    .performedBy(performedBy)
                    .createdAt(now)
                    .build());

            if (recipe.getQuantityRequired().compareTo(maxQtyRequired) > 0) {
                maxQtyRequired = recipe.getQuantityRequired();
                primaryItem = inv;
                primaryRequired = required;
            }
        }

        if (req.getRawKg() != null && req.getRawKg().compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Khối lượng nguyên liệu thô (rawKg) phải lớn hơn 0");
        }
        if (req.getPreppedKg() != null && req.getPreppedKg().compareTo(BigDecimal.ZERO) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Khối lượng thành phẩm (preppedKg) không được âm");
        }

        BigDecimal rawWeight = req.getRawKg() != null ? req.getRawKg() : primaryRequired;
        BigDecimal usableWeight = req.getPreppedKg() != null ? req.getPreppedKg() : primaryRequired;
        if (usableWeight.compareTo(rawWeight) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Khối lượng thành phẩm không được lớn hơn khối lượng thô");
        }

        inventoryItemRepository.saveAll(itemsToSave);
        inventoryTransactionRepository.saveAll(ledgerEntries);

        int currentPortions = portion.getAvailablePortions() != null ? portion.getAvailablePortions() : 0;
        portion.setAvailablePortions(currentPortions + req.getPortions());
        dishPortionRepository.save(portion);

        Instant endOfDay = LocalDate.now(VIETNAM_ZONE).atTime(LocalTime.MAX).atZone(VIETNAM_ZONE)
                .toInstant();

        PrepBatchEntity batchEntity = PrepBatchEntity.builder()
                .id(batchId)
                .batchCode("PREP-" + batchId.toString().substring(0, 8).toUpperCase())
                .rawItemId(primaryItem.getId())
                .preppedItemId(primaryItem.getId())
                .rawWeight(rawWeight)
                .usableWeight(usableWeight)
                .preppedBy(performedBy)
                .preppedAt(now)
                .expiresAt(endOfDay)
                .isDepleted(false)
                .idempotencyKey(idempotencyKey != null && !idempotencyKey.isBlank() ? idempotencyKey : null)
                .dishId(dish.getId())
                .portions(req.getPortions())
                .build();
        prepBatchRepository.save(batchEntity);

        return PrepBatchDto.builder()
                .id(batchId)
                .dishId(dish.getId())
                .dishName(dish.getName())
                .portions(req.getPortions())
                .createdAt(now)
                .build();
    }

    /**
     * Case 7: Lấy danh sách mẻ chế biến trong ngày hôm nay từ DB (prep_batches).
     */
    public List<PrepBatchDto> listPrepBatches() {
        Instant startOfDay = LocalDate.now(VIETNAM_ZONE).atStartOfDay(VIETNAM_ZONE).toInstant();
        Map<UUID, String> dishNames = dishRepository.findAll().stream()
                .collect(Collectors.toMap(DishEntity::getId, DishEntity::getName, (a, b) -> a));
        return prepBatchRepository.findByPreppedAtGreaterThanEqualOrderByPreppedAtDesc(startOfDay).stream()
                .map(b -> PrepBatchDto.builder()
                        .id(b.getId())
                        .dishId(b.getDishId())
                        .dishName(b.getDishId() != null ? dishNames.getOrDefault(b.getDishId(), b.getBatchCode()) : b.getBatchCode())
                        .portions(b.getPortions() != null ? b.getPortions() : 0)
                        .createdAt(b.getPreppedAt())
                        .build())
                .collect(Collectors.toList());
    }

    /**
     * Case 8: Chốt phiên kiểm kho cuối ca (shift_type END_OF_DAY).
     * Nếu lệch so với sổ (actualPortions != theoreticalPortions) thì reason bắt
     * buộc 5-200 ký tự.
     */
    @Transactional
    public StockCountSessionDto createStockCount(CreateStockCountRequest req) {
        UUID sessionId = UUID.randomUUID();
        Instant now = Instant.now();
        UUID auditedBy = getCurrentUserId();

        List<StockAuditItemEntity> auditItems = new ArrayList<>();
        List<StockCountSessionDto.StockCountItemDto> itemDtos = new ArrayList<>();
        List<DishPortionEntity> portionsToUpdate = new ArrayList<>();

        for (CreateStockCountRequest.StockCountItemInput input : req.getItems()) {
            DishPortionEntity portion = dishPortionRepository.findByDishIdAndIsDefaultTrue(input.getItemId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                            "Không tìm thấy món kiểm kho: " + input.getItemId()));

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
                .sessionDate(LocalDate.now(VIETNAM_ZONE))
                .shiftType("END_OF_DAY")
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

        return dto;
    }

    /**
     * Case 8: Lấy danh sách phiên kiểm kho đã chốt trong ngày hôm nay từ DB.
     */
    public List<StockCountSessionDto> listStockCounts() {
        LocalDate today = LocalDate.now(VIETNAM_ZONE);
        Map<UUID, UUID> dishIdByPortionId = dishPortionRepository.findAll().stream()
                .collect(Collectors.toMap(DishPortionEntity::getId, DishPortionEntity::getDishId, (a, b) -> a));
        List<StockAuditSessionEntity> sessions = stockAuditSessionRepository
                .findBySessionDateOrderByCreatedAtDesc(today);
        Set<UUID> auditedByIds = sessions.stream()
                .map(StockAuditSessionEntity::getAuditedBy)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, UserEntity> usersById = auditedByIds.isEmpty()
                ? Map.of()
                : userRepository.findAllById(auditedByIds).stream()
                        .collect(Collectors.toMap(UserEntity::getId, u -> u, (a, b) -> a));

        return sessions.stream()
                .map(s -> {
                    List<StockCountSessionDto.StockCountItemDto> items = stockAuditItemRepository
                            .findBySessionId(s.getId()).stream()
                            .map(i -> StockCountSessionDto.StockCountItemDto.builder()
                                    .itemId(dishIdByPortionId.getOrDefault(i.getPortionId(), i.getPortionId()))
                                    .theoreticalPortions(i.getTheoreticalPortions())
                                    .actualPortions(i.getActualPortions())
                                    .variance(i.getActualPortions() - i.getTheoreticalPortions())
                                    .reason(i.getReason())
                                    .build())
                            .collect(Collectors.toList());
                    String countedByName = s.getAuditedBy() != null
                            ? resolveUserDisplayName(usersById.get(s.getAuditedBy()))
                            : "CHEF";
                    return StockCountSessionDto.builder()
                            .id(s.getId())
                            .countedAt(s.getCreatedAt())
                            .countedBy(countedByName)
                            .items(items)
                            .build();
                })
                .collect(Collectors.toList());
    }

    private String resolveUserDisplayName(UserEntity user) {
        if (user == null) {
            return "CHEF";
        }
        if (user.getFullName() != null && !user.getFullName().isBlank()) {
            return user.getFullName();
        }
        if (user.getEmployeeCode() != null && !user.getEmployeeCode().isBlank()) {
            return user.getEmployeeCode();
        }
        return "CHEF";
    }

    /**
     * Case 9: Ghi nhận hao hụt món ăn tại bếp.
     */
    @Transactional
    public WasteLogDto createWastage(CreateWastageRequest req, String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<KitchenWastageEntity> existing = kitchenWastageRepository.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                KitchenWastageEntity e = existing.get();
                String dName = e.getDishId() != null
                        ? dishRepository.findById(e.getDishId()).map(DishEntity::getName).orElse("Món ăn")
                        : "Món ăn";
                return toWasteLogDto(e, dName);
            }
        }

        if (!VALID_WASTE_REASONS.contains(req.getReason())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lý do hao hụt không hợp lệ");
        }
        if ("Lý do khác".equals(req.getReason())) {
            String note = req.getNote() != null ? req.getNote().trim() : "";
            if (note.length() < 5 || note.length() > 200) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Ghi chú cho 'Lý do khác' bắt buộc từ 5 đến 200 ký tự");
            }
        }

        DishEntity dish = dishRepository.findById(req.getDishId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy món ăn: " + req.getDishId()));

        long costLoss = 0L;
        List<DishRecipeEntity> recipes = dishRecipeRepository.findByDishId(req.getDishId());
        for (DishRecipeEntity r : recipes) {
            InventoryItemEntity inv = inventoryItemRepository.findById(r.getInventoryItemId()).orElse(null);
            if (inv != null && inv.getCostPerUnit() != null) {
                costLoss += r.getQuantityRequired()
                        .multiply(BigDecimal.valueOf(inv.getCostPerUnit()))
                        .multiply(BigDecimal.valueOf(req.getQuantity()))
                        .longValue();
            }
        }

        UUID chefId = getCurrentUserId();
        Instant now = Instant.now();
        KitchenWastageEntity entity = KitchenWastageEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dish.getId())
                .quantity(BigDecimal.valueOf(req.getQuantity()))
                .costLoss(costLoss)
                .reasonType(req.getReason())
                .note(req.getNote() != null ? req.getNote().trim() : null)
                .idempotencyKey(idempotencyKey != null && !idempotencyKey.isBlank() ? idempotencyKey : null)
                .reportedBy(chefId)
                .approvedBy(chefId)
                .approvedAt(now)
                .build();

        kitchenWastageRepository.save(entity);

        dishPortionRepository.findByDishIdAndIsDefaultTrue(dish.getId()).ifPresent(portion -> {
            int current = portion.getAvailablePortions() != null ? portion.getAvailablePortions() : 0;
            portion.setAvailablePortions(Math.max(0, current - req.getQuantity()));
            dishPortionRepository.save(portion);
        });

        return toWasteLogDto(entity, dish.getName());
    }

    /**
     * Case 9: Thống kê hao hụt trong ngày hôm nay.
     */
    public WasteLogDto.TodayWastageSummary getTodayWastages() {
        Instant startOfDay = LocalDate.now(VIETNAM_ZONE).atStartOfDay(VIETNAM_ZONE).toInstant();
        List<KitchenWastageEntity> entities = kitchenWastageRepository
                .findByApprovedAtGreaterThanEqualOrderByApprovedAtDesc(startOfDay);
        Map<UUID, String> dishNames = dishRepository.findAll().stream()
                .collect(Collectors.toMap(DishEntity::getId, DishEntity::getName, (a, b) -> a));

        List<WasteLogDto> items = entities.stream()
                .map(e -> toWasteLogDto(e,
                        e.getDishId() != null ? dishNames.getOrDefault(e.getDishId(), "Món ăn") : "Món ăn"))
                .collect(Collectors.toList());
        int totalQty = items.stream().mapToInt(WasteLogDto::getQuantity).sum();

        return WasteLogDto.TodayWastageSummary.builder()
                .items(items)
                .totalQuantity(totalQty)
                .logCount(items.size())
                .portionCount(totalQty)
                .build();
    }

    /**
     * Case 9: Danh sách món ăn để chọn khi ghi hao hụt.
     */
    public List<WasteLogDto.DishOptionDto> listWastageDishOptions() {
        Map<UUID, Integer> portionsByDish = dishPortionRepository.findAll().stream()
                .filter(p -> Boolean.TRUE.equals(p.getIsDefault()))
                .collect(Collectors.toMap(
                        DishPortionEntity::getDishId,
                        p -> p.getAvailablePortions() != null ? p.getAvailablePortions() : 0,
                        (a, b) -> a));
        return dishRepository.findAll().stream()
                .map(d -> WasteLogDto.DishOptionDto.builder()
                        .dishId(d.getId())
                        .dishName(d.getName())
                        .stockQuantity(portionsByDish.getOrDefault(d.getId(), 0))
                        .build())
                .collect(Collectors.toList());
    }

    private WasteLogDto toWasteLogDto(KitchenWastageEntity e, String dishName) {
        return WasteLogDto.builder()
                .id(e.getId())
                .dishId(e.getDishId())
                .dishName(dishName)
                .quantity(e.getQuantity().intValue())
                .reason(e.getReasonType())
                .note(e.getNote())
                .idempotencyKey(e.getIdempotencyKey())
                .recordedBy("CHEF")
                .recordedAt(e.getApprovedAt())
                .build();
    }

    // ================= Kiểm đếm cuối ca phía bếp: nguyên liệu + bán thành phẩm =================

    private static BigDecimal nz(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }

    /** Ngưỡng lệch bắt buộc lý do: lớn hơn 10% số hệ thống hoặc 0,05 đơn vị. */
    static boolean varianceNeedsReason(BigDecimal theoretical, BigDecimal variance) {
        BigDecimal threshold = nz(theoretical).abs()
                .multiply(new BigDecimal("0.10"))
                .max(new BigDecimal("0.05"));
        return variance.abs().compareTo(threshold) > 0;
    }

    public List<IngredientCountDto.Item> listIngredientCountItems() {
        Instant startOfDay = LocalDate.now(VIETNAM_ZONE).atStartOfDay(VIETNAM_ZONE).toInstant();
        Map<UUID, List<InventoryTransactionEntity>> txByItem = inventoryTransactionRepository.findAll().stream()
                .filter(tx -> tx.getCreatedAt() != null && !tx.getCreatedAt().isBefore(startOfDay))
                .collect(Collectors.groupingBy(InventoryTransactionEntity::getInventoryItemId));
        return inventoryItemRepository.findAll().stream()
                .sorted(java.util.Comparator
                        .comparing((InventoryItemEntity i) -> i.getItemType() == null ? "RAW" : i.getItemType())
                        .thenComparing(InventoryItemEntity::getName))
                .map(item -> {
                    List<InventoryTransactionEntity> txs = txByItem.getOrDefault(item.getId(), List.of());
                    BigDecimal imported = BigDecimal.ZERO, consumed = BigDecimal.ZERO,
                            wasted = BigDecimal.ZERO, adjustment = BigDecimal.ZERO, net = BigDecimal.ZERO;
                    for (InventoryTransactionEntity tx : txs) {
                        BigDecimal change = nz(tx.getQuantityChange());
                        net = net.add(change);
                        String type = tx.getTransactionType() != null ? tx.getTransactionType() : "";
                        if (type.contains("IMPORT") || type.contains("STOCK_IN")) {
                            imported = imported.add(change);
                        } else if (type.contains("BOM_DEDUCTION") || type.contains("CONSUM")) {
                            consumed = consumed.add(change.negate());
                        } else if (type.contains("WASTE") || type.contains("DISCARD")) {
                            wasted = wasted.add(change.negate());
                        } else {
                            adjustment = adjustment.add(change);
                        }
                    }
                    BigDecimal current = nz(item.getCurrentStock());
                    // Số hệ thống = đầu ca + nhập - tiêu hao theo công thức - hủy (+ điều chỉnh kiểm đếm)
                    return IngredientCountDto.Item.builder()
                            .id(item.getId())
                            .name(item.getName())
                            .unit(item.getUnit())
                            .itemType(item.getItemType() != null ? item.getItemType() : "RAW")
                            .currentStock(current)
                            .minimumThreshold(nz(item.getMinimumThreshold()))
                            .shelfLifeHours(item.getShelfLifeHours())
                            .openingStock(current.subtract(net))
                            .importedToday(imported)
                            .consumedToday(consumed)
                            .wastedToday(wasted)
                            .adjustmentToday(adjustment)
                            .theoreticalStock(current)
                            .build();
                })
                .collect(Collectors.toList());
    }

    @Transactional
    public IngredientCountDto.Result createIngredientCount(IngredientCountDto.CreateRequest req) {
        Instant now = Instant.now();
        UUID performedBy = getCurrentUserId();
        UUID countSessionId = UUID.randomUUID();
        List<IngredientCountDto.ResultItem> resultItems = new ArrayList<>();
        int discrepancies = 0;
        for (IngredientCountDto.Input input : req.getItems()) {
            InventoryItemEntity item = inventoryItemRepository.findByIdForUpdate(input.getInventoryItemId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                            "Không tìm thấy nguyên liệu kiểm đếm"));
            BigDecimal theoretical = nz(item.getCurrentStock());
            BigDecimal actual = nz(input.getActualStock()).setScale(3, RoundingMode.HALF_UP);
            BigDecimal variance = actual.subtract(theoretical);
            String reason = input.getReason() != null ? input.getReason().trim() : "";
            if (varianceNeedsReason(theoretical, variance)
                    && (reason.length() < 5 || reason.length() > 200)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Nguyên liệu '" + item.getName() + "' lệch quá ngưỡng, bắt buộc chọn/nhập lý do từ 5 đến 200 ký tự");
            }
            // Chỉ ghi lại số thực tế đã kiểm đếm.
            BigDecimal finalStock = actual;
            if (variance.signum() != 0) {
                discrepancies++;
            }
            BigDecimal change = finalStock.subtract(theoretical);
            item.setCurrentStock(finalStock);
            item.setUpdatedAt(now);
            inventoryItemRepository.save(item);
            // Luôn ghi 1 dòng lịch sử cho mỗi nguyên liệu (kể cả khớp) để quản lý truy vết.
            StringBuilder notes = new StringBuilder("Kiểm đếm cuối ca bếp");
            notes.append(" | Hệ thống: ").append(theoretical.toPlainString());
            notes.append(" | Thực tế: ").append(actual.toPlainString());
            notes.append(" | Lệch: ").append(variance.toPlainString());
            if (!reason.isEmpty()) notes.append(" | Lý do: ").append(reason.replace("|", "/"));
            inventoryTransactionRepository.save(InventoryTransactionEntity.builder()
                    .id(UUID.randomUUID())
                    .inventoryItemId(item.getId())
                    .transactionType(change.signum() != 0
                            ? "STOCK_COUNT_ADJUSTMENT" : "STOCK_COUNT_RECORDED")
                    .quantityChange(change)
                    .balanceAfter(finalStock)
                    .costPrice(item.getCostPerUnit() != null ? item.getCostPerUnit() : 0L)
                    .referenceId(countSessionId)
                    .notes(notes.toString())
                    .performedBy(performedBy)
                    .createdAt(now)
                    .build());
            resultItems.add(IngredientCountDto.ResultItem.builder()
                    .inventoryItemId(item.getId())
                    .name(item.getName())
                    .unit(item.getUnit())
                    .theoreticalStock(theoretical)
                    .actualStock(actual)
                        .variance(variance)
                    .build());
        }
        List<IngredientCountDto.DishPortionResult> dishPortions = recomputeDishPortionsFromIngredients(now);
        return IngredientCountDto.Result.builder()
                .countedAt(now)
                .countedBy(req.getCountedBy() != null && !req.getCountedBy().isBlank()
                        ? req.getCountedBy() : "CHEF")
                .totalItems(resultItems.size())
                .discrepancies(discrepancies)
                .items(resultItems)
                .dishPortions(dishPortions)
                .build();
    }


    /**
     * Lịch sử kiểm đếm cuối ca cho quản lý xem, gom theo lần chốt.
     * Chỉ trả thời gian + số liệu; không người chốt, không hạn dùng.
     */
    public List<IngredientCountDto.HistorySession> listIngredientCountHistory() {
        Map<UUID, InventoryItemEntity> invById = inventoryItemRepository.findAll().stream()
                .collect(Collectors.toMap(InventoryItemEntity::getId, i -> i));
        List<InventoryTransactionEntity> txs = inventoryTransactionRepository
                .findByTransactionTypeStartingWithOrderByCreatedAtDesc("STOCK_COUNT");
        Map<String, List<InventoryTransactionEntity>> bySession = new java.util.LinkedHashMap<>();
        for (InventoryTransactionEntity tx : txs) {
            String key = tx.getReferenceId() != null
                    ? tx.getReferenceId().toString()
                    : tx.getCreatedAt() + "|" + tx.getPerformedBy();
            bySession.computeIfAbsent(key, k -> new ArrayList<>()).add(tx);
        }
        List<IngredientCountDto.HistorySession> sessions = new ArrayList<>();
        for (List<InventoryTransactionEntity> group : bySession.values()) {
            if (sessions.size() >= 30) break;
            List<IngredientCountDto.HistoryItem> items = new ArrayList<>();
            int discrepancies = 0;
            for (InventoryTransactionEntity tx : group) {
                InventoryItemEntity inv = invById.get(tx.getInventoryItemId());
                String notes = tx.getNotes() != null ? tx.getNotes() : "";
                BigDecimal theoretical = parseNoteNumber(notes, "Hệ thống:");
                BigDecimal actual = parseNoteNumber(notes, "Thực tế:");
                BigDecimal variance = parseNoteNumber(notes, "Lệch:");
                if (theoretical == null) theoretical = nz(tx.getBalanceAfter()).subtract(nz(tx.getQuantityChange()));
                if (actual == null) actual = nz(tx.getBalanceAfter());
                if (variance == null) variance = actual.subtract(theoretical);
                if (variance.signum() != 0) discrepancies++;
                String reason = null;
                int rIdx = notes.indexOf("Lý do:");
                if (rIdx >= 0) {
                    reason = notes.substring(rIdx + "Lý do:".length()).split("\\|")[0].trim();
                    if (reason.isEmpty()) reason = null;
                }
                items.add(IngredientCountDto.HistoryItem.builder()
                        .name(inv != null ? inv.getName() : "Nguyên liệu")
                        .unit(inv != null ? inv.getUnit() : "")
                        .theoreticalStock(theoretical)
                        .actualStock(actual)
                        .variance(variance)
                        .reason(reason)
                        .build());
            }
            items.sort(java.util.Comparator.comparing(IngredientCountDto.HistoryItem::getName));
            sessions.add(IngredientCountDto.HistorySession.builder()
                    .countedAt(group.get(0).getCreatedAt())
                    .totalItems(items.size())
                    .discrepancies(discrepancies)
                    .items(items)
                    .build());
        }
        return sessions;
    }

    private static BigDecimal parseNoteNumber(String notes, String label) {
        int idx = notes.indexOf(label);
        if (idx < 0) return null;
        String rest = notes.substring(idx + label.length()).trim().split("\\|")[0].trim();
        try {
            return new BigDecimal(rest);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Số phần còn làm được tính ngược từ nguyên liệu theo công thức định lượng.
     * Nguyên liệu xuống ngưỡng tối thiểu hoặc hết phần -> khóa món tự động;
     * nguyên liệu hồi lại -> mở khóa tự động (không đụng món bếp báo hết thủ công).
     */
    @Transactional
    public List<IngredientCountDto.DishPortionResult> recomputeDishPortionsFromIngredients(Instant now) {
        Map<UUID, InventoryItemEntity> invById = inventoryItemRepository.findAll().stream()
                .collect(Collectors.toMap(InventoryItemEntity::getId, i -> i));
        Map<UUID, List<DishRecipeEntity>> recipesByDish = dishRecipeRepository.findAll().stream()
                .collect(Collectors.groupingBy(DishRecipeEntity::getDishId));
        List<IngredientCountDto.DishPortionResult> results = new ArrayList<>();
        for (Map.Entry<UUID, List<DishRecipeEntity>> entry : recipesByDish.entrySet()) {
            Optional<DishEntity> dishOpt = dishRepository.findById(entry.getKey());
            if (dishOpt.isEmpty()) continue;
            DishEntity dish = dishOpt.get();
            int portions = Integer.MAX_VALUE;
            String lacking = null;
            for (DishRecipeEntity recipe : entry.getValue()) {
                InventoryItemEntity inv = invById.get(recipe.getInventoryItemId());
                if (inv == null) continue;
                BigDecimal need = DishBomService.calculateEffectiveQuantity(
                        recipe.getQuantityRequired(), recipe.getWastageRate());
                if (need.signum() <= 0) continue;
                int canMake = nz(inv.getCurrentStock())
                        .divide(need, 0, RoundingMode.FLOOR).intValue();
                portions = Math.min(portions, canMake);
                if (nz(inv.getCurrentStock()).compareTo(nz(inv.getMinimumThreshold())) <= 0) {
                    lacking = inv.getName();
                }
            }
            if (portions == Integer.MAX_VALUE) continue;
            portions = Math.max(0, portions);
            final int computedPortions = portions;
            dishPortionRepository.findByDishIdAndIsDefaultTrue(dish.getId()).ifPresent(portion -> {
                portion.setAvailablePortions(computedPortions);
                dishPortionRepository.save(portion);
            });
            boolean autoLockEnabled = !Boolean.FALSE.equals(dish.getAutoStockoutLock());
            boolean manualOut = dish.getSoldOutReason() != null
                    && dish.getSoldOutReason().startsWith("Bếp báo hết");
            if (autoLockEnabled && !manualOut) {
                if (portions == 0 || lacking != null) {
                    dish.setIsAvailable(false);
                    dish.setSoldOutReason("Tự động khóa: nguyên liệu "
                            + (lacking != null ? lacking : "đã hết") + " xuống ngưỡng tối thiểu");
                    dish.setUpdatedAt(now);
                    dishRepository.save(dish);
                } else if (Boolean.FALSE.equals(dish.getIsAvailable())
                        && dish.getSoldOutReason() != null
                        && dish.getSoldOutReason().startsWith("Tự động khóa")) {
                    dish.setIsAvailable(true);
                    dish.setSoldOutReason(null);
                    dish.setUpdatedAt(now);
                    dishRepository.save(dish);
                }
            }
            results.add(IngredientCountDto.DishPortionResult.builder()
                    .dishId(dish.getId())
                    .dishName(dish.getName())
                    .portions(portions)
                    .isAvailable(Boolean.TRUE.equals(dish.getIsAvailable()))
                    .build());
        }
        results.sort(java.util.Comparator.comparing(IngredientCountDto.DishPortionResult::getDishName));
        return results;
    }
}
