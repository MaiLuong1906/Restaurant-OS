package com.restaurantos.service;

import com.restaurantos.dto.CreatePrepBatchRequest;
import com.restaurantos.dto.CreateStockCountRequest;
import com.restaurantos.dto.CreateWastageRequest;
import com.restaurantos.dto.PrepBatchDto;
import com.restaurantos.dto.StockCountSessionDto;
import com.restaurantos.dto.StockItemWithStatusDto;
import com.restaurantos.dto.WasteLogDto;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.InventoryTransactionEntity;
import com.restaurantos.entity.KitchenWastageEntity;
import com.restaurantos.entity.PrepBatchEntity;
import com.restaurantos.entity.StockAuditItemEntity;
import com.restaurantos.entity.StockAuditSessionEntity;
import com.restaurantos.entity.UserEntity;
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
                .bom(null)
                .status(status)
                .build();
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
}
