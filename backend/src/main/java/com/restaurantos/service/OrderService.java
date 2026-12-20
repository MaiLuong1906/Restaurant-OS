package com.restaurantos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.common.enums.DishCategory;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.dto.TableOrderRealtimeEvent;
import com.restaurantos.entity.*;
import com.restaurantos.enums.TableStatus;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.repository.*;
import com.restaurantos.security.CustomerTableAuthService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Slf4j
public class OrderService {

    private static final ObjectMapper OPTIONS_MAPPER = new ObjectMapper();

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final TableRepository tableRepository;
    private final DishRepository dishRepository;
    private final DishPortionRepository dishPortionRepository;
    private final CustomerTableAuthService customerTableAuthService;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    private final ObjectProvider<TableCartService> tableCartServiceProvider;
    private final DishRecipeRepository dishRecipeRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final ObjectProvider<OrderTableRepository> orderTableRepositoryProvider;

    public OrderService(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            TableRepository tableRepository,
            DishRepository dishRepository,
            DishPortionRepository dishPortionRepository,
            CustomerTableAuthService customerTableAuthService,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            ObjectProvider<TableCartService> tableCartServiceProvider
    ) {
        this(
                orderRepository,
                orderItemRepository,
                tableRepository,
                dishRepository,
                dishPortionRepository,
                customerTableAuthService,
                messagingTemplateProvider,
                tableCartServiceProvider,
                null,
                null,
                null
        );
    }

    public OrderService(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            TableRepository tableRepository,
            DishRepository dishRepository,
            DishPortionRepository dishPortionRepository,
            CustomerTableAuthService customerTableAuthService,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            ObjectProvider<TableCartService> tableCartServiceProvider,
            DishRecipeRepository dishRecipeRepository,
            InventoryItemRepository inventoryItemRepository
    ) {
        this(
                orderRepository,
                orderItemRepository,
                tableRepository,
                dishRepository,
                dishPortionRepository,
                customerTableAuthService,
                messagingTemplateProvider,
                tableCartServiceProvider,
                dishRecipeRepository,
                inventoryItemRepository,
                null
        );
    }

    @Autowired
    public OrderService(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            TableRepository tableRepository,
            DishRepository dishRepository,
            DishPortionRepository dishPortionRepository,
            CustomerTableAuthService customerTableAuthService,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            ObjectProvider<TableCartService> tableCartServiceProvider,
            DishRecipeRepository dishRecipeRepository,
            InventoryItemRepository inventoryItemRepository,
            ObjectProvider<OrderTableRepository> orderTableRepositoryProvider
    ) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.tableRepository = tableRepository;
        this.dishRepository = dishRepository;
        this.dishPortionRepository = dishPortionRepository;
        this.customerTableAuthService = customerTableAuthService;
        this.messagingTemplateProvider = messagingTemplateProvider;
        this.tableCartServiceProvider = tableCartServiceProvider;
        this.dishRecipeRepository = dishRecipeRepository;
        this.inventoryItemRepository = inventoryItemRepository;
        this.orderTableRepositoryProvider = orderTableRepositoryProvider;
    }

    /**
     * Tạo đơn hàng mới. Idempotent nếu FE truyền idempotencyKey.
     */
    @Transactional
    public OrderDtos.OrderResponse createOrder(OrderDtos.CreateOrderRequest req) {

        UUID tableUuid = parseUuid(req.tableId(), "tableId");
        String normalizedIdempotencyKey = (req.idempotencyKey() != null && !req.idempotencyKey().isBlank())
                ? req.idempotencyKey().trim()
                : null;

        // 0. Nếu bàn gửi món đang là bàn phụ trong nhóm bàn đã gộp (order_tables), ánh xạ về đơn chính & bàn chính
        OrderEntity mergedMasterOrder = resolveMergedGroupOrder(tableUuid);
        UUID effectiveTableUuid = (mergedMasterOrder != null && mergedMasterOrder.getTableId() != null)
                ? mergedMasterOrder.getTableId()
                : tableUuid;

        // 1. Idempotency check sơ bộ (SF-2: đối chiếu tableId hoặc effectiveTableUuid để chặn dùng lại key của bàn khác)
        if (normalizedIdempotencyKey != null) {
            var existingOpt = orderRepository.findByIdempotencyKey(normalizedIdempotencyKey);
            if (existingOpt.isPresent()) {
                OrderEntity existing = existingOpt.get();
                if (!tableUuid.equals(existing.getTableId()) && !effectiveTableUuid.equals(existing.getTableId())) {
                    throw BusinessException.conflict(
                            "IDEMPOTENCY_KEY_REUSED",
                            "Idempotency key này đã được sử dụng cho một bàn khác.");
                }
                return toOrderResponse(existing, orderItemRepository.findByOrderId(existing.getId()));
            }
        }

        // 2. Validate & khóa dòng bàn để tuần tự hóa các lượt submit đồng thời trên cùng bàn (SF-3)
        // Nếu là bàn phụ trong nhóm gộp, khóa cả bàn phụ lẫn bàn chính theo thứ tự UUID tăng dần để tránh deadlock.
        TableEntity table;
        if (!effectiveTableUuid.equals(tableUuid)) {
            List<UUID> lockOrder = tableUuid.compareTo(effectiveTableUuid) < 0
                    ? List.of(tableUuid, effectiveTableUuid)
                    : List.of(effectiveTableUuid, tableUuid);
            for (UUID lockId : lockOrder) {
                tableRepository.findByIdForUpdate(lockId);
            }
            TableEntity requestedTable = tableRepository.findById(tableUuid)
                    .orElseThrow(() -> new IllegalArgumentException("Bàn không tồn tại: " + req.tableId()));
            if ("CLEANING".equalsIgnoreCase(requestedTable.getStatus())) {
                throw BusinessException.conflict(
                        "TABLE_LOCKED", "Bàn '" + requestedTable.getTableNumber() + "' đang dọn dẹp, chưa thể tạo đơn mới.");
            }
            table = tableRepository.findById(effectiveTableUuid)
                    .orElse(requestedTable);
        } else {
            table = tableRepository.findByIdForUpdate(tableUuid)
                    .or(() -> tableRepository.findById(tableUuid))
                    .orElseThrow(() -> new IllegalArgumentException("Bàn không tồn tại: " + req.tableId()));
        }

        // Re-resolve nhóm gộp sau khi giữ khóa để chống race condition nếu POS vừa gộp hoặc tách bàn ngay lúc khách bấm đặt
        OrderEntity lockedMergedMasterOrder = resolveMergedGroupOrder(tableUuid);
        mergedMasterOrder = lockedMergedMasterOrder;
        if (lockedMergedMasterOrder != null && lockedMergedMasterOrder.getTableId() != null) {
            effectiveTableUuid = lockedMergedMasterOrder.getTableId();
            if (!effectiveTableUuid.equals(table.getId())) {
                table = tableRepository.findById(effectiveTableUuid).orElse(table);
            }
        } else {
            effectiveTableUuid = tableUuid;
            if (!tableUuid.equals(table.getId())) {
                table = tableRepository.findById(tableUuid).orElse(table);
            }
        }

        // Kiểm tra lại idempotency sau khi giữ khóa bàn (nếu máy bạn cùng bàn vừa commit xong trước đó)
        if (normalizedIdempotencyKey != null) {
            var existingAfterLock = orderRepository.findByIdempotencyKey(normalizedIdempotencyKey);
            if (existingAfterLock.isPresent()) {
                OrderEntity existing = existingAfterLock.get();
                if (!tableUuid.equals(existing.getTableId()) && !effectiveTableUuid.equals(existing.getTableId())) {
                    throw BusinessException.conflict(
                            "IDEMPOTENCY_KEY_REUSED",
                            "Idempotency key này đã được sử dụng cho một bàn khác.");
                }
                return toOrderResponse(existing, orderItemRepository.findByOrderId(existing.getId()));
            }
        }

        // Chặn mở đơn trên bàn đang dọn dẹp (CLEANING)
        if ("CLEANING".equalsIgnoreCase(table.getStatus())) {
            throw BusinessException.conflict(
                    "TABLE_LOCKED", "Bàn '" + table.getTableNumber() + "' đang dọn dẹp, chưa thể tạo đơn mới.");
        }

        // Cập nhật trạng thái bàn sang SERVING nếu đang VACANT hoặc RESERVED
        if ("VACANT".equalsIgnoreCase(table.getStatus()) || "RESERVED".equalsIgnoreCase(table.getStatus())) {
            Instant tableNow = Instant.now();
            table.setStatus("SERVING");
            table.setOccupiedAt(tableNow);
            table.setUpdatedAt(tableNow);
            tableRepository.save(table);
            publishRealtimeEventAfterCommit(TableService.POS_TABLES_TOPIC, Map.of(
                    "eventType", "TABLE_STATUS_UPDATED",
                    "type", "TABLE_STATUS_CHANGED",
                    "tableId", table.getId(),
                    "tableNumber", table.getTableNumber(),
                    "status", "SERVING",
                    "tableStatus", "SERVING",
                    "timestamp", tableNow
            ));
        }

        // 3. Validate items
        if (req.items() == null || req.items().isEmpty()) {
            throw new IllegalArgumentException("Đơn hàng phải có ít nhất 1 món.");
        }

        // 4. Build order items & tính tổng tiền (gom toàn bộ món hết hàng / không đủ suất / thiếu nguyên liệu BOM)
        long totalAmount = 0L;
        List<OrderItemEntity> itemEntities = new ArrayList<>();
        List<Map<String, String>> unavailableItems = new ArrayList<>();
        Map<UUID, DishEntity> dishCache = new HashMap<>();
        Map<UUID, DishPortionEntity> portionCache = new HashMap<>();
        Map<UUID, Integer> requestedQtyByPortion = new LinkedHashMap<>();
        Map<UUID, DishEntity> dishByPortionId = new HashMap<>();
        Set<UUID> allowedSourceTableIds = resolveAllowedSourceTableIds(tableUuid, effectiveTableUuid, mergedMasterOrder);
        Instant now = Instant.now();

        for (OrderDtos.OrderItemRequest itemReq : req.items()) {
            if (itemReq.quantity() < 1) {
                throw new IllegalArgumentException("Số lượng phải >= 1 cho món: " + itemReq.dishId());
            }

            UUID dishUuid = parseUuid(itemReq.dishId(), "dishId");
            DishEntity dish = dishCache.computeIfAbsent(dishUuid, id -> dishRepository.findById(id)
                    .orElseThrow(() -> new IllegalArgumentException("Món không tồn tại: " + itemReq.dishId())));

            if (Boolean.FALSE.equals(dish.getIsAvailable())) {
                unavailableItems.add(Map.of(
                        "dishId", dish.getId().toString(),
                        "dishName", dish.getName(),
                        "code", "DISH_SOLD_OUT",
                        "reason", dish.getSoldOutReason() != null && !dish.getSoldOutReason().isBlank()
                                ? dish.getSoldOutReason()
                                : "Tạm hết hàng"
                ));
                continue;
            }

            // Determine portion and unit price
            DishPortionEntity resolvedPortion;
            UUID portionId;
            Long unitPrice;
            String portionName;

            // 1. Nếu khách có chỉ định portionId cụ thể
            if (itemReq.portionId() != null && !itemReq.portionId().isBlank()) {
                UUID reqPortionUuid = parseUuid(itemReq.portionId(), "portionId");
                DishPortionEntity specifiedPortion = dishPortionRepository.findById(reqPortionUuid)
                        .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phần ăn với ID: " + itemReq.portionId()));
                if (!dishUuid.equals(specifiedPortion.getDishId())) {
                    unavailableItems.add(Map.of(
                            "dishId", dish.getId().toString(),
                            "dishName", dish.getName(),
                            "code", "INVALID_PORTION",
                            "reason", "Phần ăn '" + specifiedPortion.getPortionName() + "' không hợp lệ"
                    ));
                    continue;
                }
                resolvedPortion = specifiedPortion;
                portionId = specifiedPortion.getId();
                unitPrice = specifiedPortion.getPrice();
                portionName = specifiedPortion.getPortionName();
            } else {
                // 2. Tìm portion mặc định của món
                var defaultPortion = dishPortionRepository.findByDishIdAndIsDefaultTrue(dishUuid);
                var anyPortion = defaultPortion.isPresent()
                        ? defaultPortion
                        : dishPortionRepository.findByDishId(dishUuid).stream().findFirst();

                if (anyPortion.isEmpty()) {
                    unavailableItems.add(Map.of(
                            "dishId", dish.getId().toString(),
                            "dishName", dish.getName(),
                            "code", "DISH_NO_PORTION",
                            "reason", "Chưa có định lượng phục vụ"
                    ));
                    continue;
                }

                resolvedPortion = anyPortion.get();
                portionId = resolvedPortion.getId();
                portionName = resolvedPortion.getPortionName();
                unitPrice = resolvedPortion.getPrice();
            }

            portionCache.put(portionId, resolvedPortion);
            dishByPortionId.put(portionId, dish);
            requestedQtyByPortion.merge(portionId, itemReq.quantity(), Integer::sum);

            // 3. Nếu là món Combo, ưu tiên giá Combo (dish.price) cho đơn hàng hiện tại (không sửa menu)
            if (Boolean.TRUE.equals(dish.getIsCombo())) {
                if (dish.getPrice() != null && dish.getPrice() > 0) {
                    unitPrice = dish.getPrice();
                }
                portionName = "Combo";
            }

            // 4. Cộng phụ thu Option/Topping (Server-authoritative: đọc trực tiếp extraPrice từ JSONB dishes.options)
            long optionsExtraPrice = computeOptionsExtraPrice(dish.getOptions(), itemReq.selectedOptionIds());
            unitPrice = unitPrice + optionsExtraPrice;

            totalAmount += unitPrice * itemReq.quantity();

            // Xác định bàn gốc của từng món (ưu tiên itemReq.sourceTableId() nếu thuộc cùng nhóm bàn gộp;
            // nếu không hợp lệ hoặc ngoài nhóm thì fallback về bàn phụ gửi đơn)
            UUID resolvedItemSourceTableId = null;
            boolean resolvedFromItem = false;
            if (itemReq.sourceTableId() != null && !itemReq.sourceTableId().isBlank()) {
                try {
                    UUID candidateSourceId = UUID.fromString(itemReq.sourceTableId().trim());
                    if (allowedSourceTableIds.contains(candidateSourceId)) {
                        resolvedItemSourceTableId = candidateSourceId.equals(effectiveTableUuid)
                                ? null
                                : candidateSourceId;
                        resolvedFromItem = true;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Bỏ qua sourceTableId không hợp lệ, dùng fallback theo bàn gửi đơn bên dưới
                }
            }
            if (!resolvedFromItem && !tableUuid.equals(effectiveTableUuid)) {
                resolvedItemSourceTableId = tableUuid;
            }

            itemEntities.add(OrderItemEntity.builder()
                    .id(UUID.randomUUID())
                    .orderId(null) // set sau khi lưu order
                    .dishId(dishUuid)
                    .quantity(itemReq.quantity())
                    .unitPrice(unitPrice)
                    .modifiers("[]")
                    .status("WAITING")
                    .notes(itemReq.notes())
                    .allergyNote(itemReq.allergyNote())
                    .portionId(portionId)
                    .dishNameSnapshot(dish.getName())
                    .portionNameSnapshot(portionName)
                    .sourceTableId(resolvedItemSourceTableId)
                    .slaDeadline(now.plus(Duration.ofMinutes(resolvePrepMinutes(dish))))
                    .isExpedited(false)
                    .nudgeCount(0)
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        }

        // 4.1 Kiểm tra giới hạn số suất còn lại (available_portions) cho từng phần ăn trong đơn
        for (Map.Entry<UUID, Integer> entry : requestedQtyByPortion.entrySet()) {
            DishPortionEntity portion = portionCache.get(entry.getKey());
            DishEntity dish = dishByPortionId.get(entry.getKey());
            if (portion != null && portion.getAvailablePortions() != null
                    && entry.getValue() > portion.getAvailablePortions()) {
                int avail = Math.max(0, portion.getAvailablePortions());
                unavailableItems.add(Map.of(
                        "dishId", dish.getId().toString(),
                        "dishName", dish.getName(),
                        "code", "INSUFFICIENT_PORTIONS",
                        "reason", avail == 0
                                ? "Đã hết suất phục vụ"
                                : "Chỉ còn " + avail + " suất phục vụ (bạn đang đặt " + entry.getValue() + ")"
                ));
            }
        }

        // 4.2 Kiểm tra đủ tồn kho nguyên liệu BOM cho các món nấu tươi trước khi xác nhận đơn (tránh nhận đơn ảo / trừ kho âm)
        if (dishRecipeRepository != null && inventoryItemRepository != null && !itemEntities.isEmpty()) {
            Map<UUID, Integer> rawDishQty = new LinkedHashMap<>();
            for (OrderItemEntity item : itemEntities) {
                DishEntity dish = dishCache.get(item.getDishId());
                if (dish != null && !Boolean.TRUE.equals(dish.getIsBatchCooked())) {
                    rawDishQty.merge(dish.getId(), item.getQuantity(), Integer::sum);
                }
            }
            if (!rawDishQty.isEmpty()) {
                List<DishRecipeEntity> recipes = dishRecipeRepository.findByDishIdIn(rawDishQty.keySet());
                if (recipes != null && !recipes.isEmpty()) {
                    Map<UUID, BigDecimal> requiredByInvId = new LinkedHashMap<>();
                    Map<UUID, Set<UUID>> dishesUsingInvId = new HashMap<>();
                    for (DishRecipeEntity recipe : recipes) {
                        if (recipe.getInventoryItemId() == null) {
                            continue;
                        }
                        int qty = rawDishQty.getOrDefault(recipe.getDishId(), 0);
                        if (qty <= 0) {
                            continue;
                        }
                        BigDecimal perServing = DishBomService.calculateEffectiveQuantity(
                                recipe.getQuantityRequired(), recipe.getWastageRate());
                        BigDecimal needed = perServing.multiply(BigDecimal.valueOf(qty))
                                .setScale(3, RoundingMode.HALF_UP);
                        if (needed.compareTo(BigDecimal.ZERO) > 0) {
                            requiredByInvId.merge(recipe.getInventoryItemId(), needed, BigDecimal::add);
                            dishesUsingInvId
                                    .computeIfAbsent(recipe.getInventoryItemId(), k -> new java.util.LinkedHashSet<>())
                                    .add(recipe.getDishId());
                        }
                    }
                    if (!requiredByInvId.isEmpty()) {
                        Map<UUID, InventoryItemEntity> invById = inventoryItemRepository
                                .findAllById(requiredByInvId.keySet())
                                .stream()
                                .collect(Collectors.toMap(InventoryItemEntity::getId, inv -> inv, (a, b) -> a));
                        Set<UUID> flaggedDishIds = unavailableItems.stream()
                                .map(m -> m.get("dishId"))
                                .filter(Objects::nonNull)
                                .map(UUID::fromString)
                                .collect(Collectors.toSet());
                        for (Map.Entry<UUID, BigDecimal> reqEntry : requiredByInvId.entrySet()) {
                            InventoryItemEntity inv = invById.get(reqEntry.getKey());
                            if (inv == null) {
                                continue;
                            }
                            BigDecimal currentStock = inv.getCurrentStock() != null
                                    ? inv.getCurrentStock()
                                    : BigDecimal.ZERO;
                            if (currentStock.compareTo(reqEntry.getValue()) < 0) {
                                for (UUID affectedDishId : dishesUsingInvId.getOrDefault(inv.getId(), Set.of())) {
                                    if (flaggedDishIds.add(affectedDishId)) {
                                        DishEntity affectedDish = dishCache.get(affectedDishId);
                                        if (affectedDish != null) {
                                            unavailableItems.add(Map.of(
                                                    "dishId", affectedDish.getId().toString(),
                                                    "dishName", affectedDish.getName(),
                                                    "code", "INSUFFICIENT_STOCK",
                                                    "reason", "Không đủ nguyên liệu (" + inv.getName() + ")"
                                            ));
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!unavailableItems.isEmpty()) {
            List<String> dishNames = unavailableItems.stream()
                    .map(m -> m.get("dishName"))
                    .distinct()
                    .toList();
            String joinedNames = String.join(", ", dishNames);
            boolean hasSoldOut = unavailableItems.stream()
                    .anyMatch(m -> "DISH_SOLD_OUT".equals(m.get("code")));
            boolean hasInsufficientPortions = unavailableItems.stream()
                    .anyMatch(m -> "INSUFFICIENT_PORTIONS".equals(m.get("code")));
            boolean hasInsufficientStock = unavailableItems.stream()
                    .anyMatch(m -> "INSUFFICIENT_STOCK".equals(m.get("code")));
            String code = hasSoldOut
                    ? "DISH_SOLD_OUT"
                    : hasInsufficientPortions
                        ? "INSUFFICIENT_PORTIONS"
                        : hasInsufficientStock
                            ? "INSUFFICIENT_STOCK"
                            : unavailableItems.get(0).get("code");
            String message = hasSoldOut
                    ? "Món tạm hết: " + joinedNames
                    : hasInsufficientPortions
                        ? "Không đủ suất phục vụ: " + joinedNames + ". Vui lòng giảm số lượng."
                        : hasInsufficientStock
                            ? "Không đủ nguyên liệu chế biến cho: " + joinedNames + ". Vui lòng giảm số lượng hoặc chọn món khác."
                            : "Món chưa sẵn sàng phục vụ (" + joinedNames + "). Vui lòng xóa món này hoặc liên hệ nhân viên.";
            throw BusinessException.badRequest(
                    code,
                    message,
                    Map.of("unavailableItems", unavailableItems)
            );
        }

        // 5. Kiểm tra bàn đã có Order đang phục vụ chưa (ưu tiên đơn chung của nhóm bàn gộp nếu có)
        // Nếu đã có Order -> Thêm món vào Order cũ (không tạo Order mới để tránh vi phạm uq_active_table_assignment)
        var activeOrdersForTable = mergedMasterOrder != null
                ? List.of(mergedMasterOrder)
                : orderRepository.findByTableIdAndStatusIn(
                        effectiveTableUuid, List.of("PLACED", "CONFIRMED", "SERVED"));

        OrderEntity order;
        try {
            if (!activeOrdersForTable.isEmpty()) {
                // Trường hợp: Bàn đang phục vụ gọi thêm món mới
                order = activeOrdersForTable.get(0);

                // Kiểm tra Idempotency cho lượt gọi thêm món: nếu trùng key lượt trước -> trả về luôn tránh nhân đôi món
                if (normalizedIdempotencyKey != null
                        && normalizedIdempotencyKey.equals(order.getIdempotencyKey())) {
                    List<OrderItemEntity> existingItems = orderItemRepository.findByOrderId(order.getId());
                    return toOrderResponse(order, existingItems);
                }

                order.setTotalAmount(order.getTotalAmount() + totalAmount);
                if ("SERVED".equalsIgnoreCase(order.getStatus())) {
                    order.setStatus("PLACED"); // Có món mới WAITING nên không còn ở trạng thái đã phục vụ hết
                }
                if (normalizedIdempotencyKey != null) {
                    order.setIdempotencyKey(normalizedIdempotencyKey); // Lưu idempotency key của lượt gọi thêm này
                }
                order.setUpdatedAt(now);
                if (req.customerNotes() != null && !req.customerNotes().isBlank()) {
                    String existingNotes = order.getCustomerNotes() != null ? order.getCustomerNotes() + " | " : "";
                    order.setCustomerNotes(existingNotes + req.customerNotes());
                }
                order = orderRepository.save(order);
                orderRepository.flush();
            } else {
                // Trường hợp: Bàn mới mở đơn
                String orderCode = "ORD-" + System.currentTimeMillis();
                order = OrderEntity.builder()
                        .id(UUID.randomUUID())
                        .tableId(effectiveTableUuid)
                        .status("PLACED")
                        .totalAmount(totalAmount)
                        .idempotencyKey(normalizedIdempotencyKey)
                        .customerNotes(req.customerNotes())
                        .orderCode(orderCode)
                        .openedAt(now)
                        .createdAt(now)
                        .updatedAt(now)
                        .build();
                order = orderRepository.save(order);
                orderRepository.flush();
            }
        } catch (DataIntegrityViolationException ex) {
            log.warn("Xung đột ràng buộc duy nhất khi lưu đơn cho bàn {} (effectiveTable={}, idempotencyKey={}): {}",
                    tableUuid, effectiveTableUuid, normalizedIdempotencyKey, ex.getMessage());
            throw BusinessException.conflict(
                    "ORDER_IDEMPOTENCY_CONFLICT",
                    "Đơn hàng đang được xử lý hoặc idempotencyKey đã được sử dụng. Vui lòng tải lại đơn của bàn.");
        }

        // 6. Lưu Order Items (gắn orderId; sourceTableId từng món đã được xác định theo bàn thực tế thêm món ở bước 4)
        final UUID orderId = order.getId();
        for (OrderItemEntity item : itemEntities) {
            item.setOrderId(orderId);
        }
        orderItemRepository.saveAll(itemEntities);

        // Lấy tất cả items của order (bao gồm các món cũ + món mới)
        List<OrderItemEntity> allItems = orderItemRepository.findByOrderId(orderId);

        TableStatus resolvedTableStatus;
        try {
            resolvedTableStatus = table.getStatus() != null
                    ? TableStatus.valueOf(table.getStatus().trim().toUpperCase(Locale.ROOT))
                    : TableStatus.SERVING;
        } catch (IllegalArgumentException ex) {
            resolvedTableStatus = TableStatus.SERVING;
        }

        Map<String, Object> orderUpdatedEvent = new LinkedHashMap<>();
        orderUpdatedEvent.put("eventType", "ORDER_UPDATED");
        orderUpdatedEvent.put("type", "ORDER_UPDATED");
        orderUpdatedEvent.put("orderId", orderId);
        orderUpdatedEvent.put("tableId", table.getId());
        orderUpdatedEvent.put("tableNumber", table.getTableNumber());
        orderUpdatedEvent.put("status", resolvedTableStatus.name());
        orderUpdatedEvent.put("tableStatus", resolvedTableStatus.name());
        orderUpdatedEvent.put("timestamp", now);
        publishRealtimeEventAfterCommit(TableService.POS_TABLES_TOPIC, orderUpdatedEvent);

        Map<String, Object> kdsCreatePayload = new LinkedHashMap<>();
        kdsCreatePayload.put("action", "CREATE_ITEM");
        kdsCreatePayload.put("orderId", orderId.toString());
        kdsCreatePayload.put("orderCode", order.getOrderCode());
        kdsCreatePayload.put("tableId", table.getId().toString());
        kdsCreatePayload.put("tableNumber", table.getTableNumber());
        kdsCreatePayload.put("itemCount", itemEntities.size());
        kdsCreatePayload.put("timestamp", now.toString());
        publishRealtimeEventAfterCommit("/topic/kds/orders", kdsCreatePayload);

        // 7. SF-5: Chỉ xóa giỏ hàng nhóm & broadcast ORDER_SUBMITTED khi đơn được gửi từ giỏ nhóm của khách (fromSharedCart = true),
        // tránh việc nhân viên/POS tạo đơn làm xóa mất giỏ hàng khách đang chọn trên điện thoại.
        final UUID cartClearTableId = effectiveTableUuid;
        if (Boolean.TRUE.equals(req.fromSharedCart()) && tableCartServiceProvider != null) {
            TableCartService cartService = tableCartServiceProvider.getIfAvailable();
            if (cartService != null) {
                Runnable clearAction = () -> {
                    try {
                        cartService.clearCartOnOrderPlaced(cartClearTableId, orderId);
                    } catch (Exception ex) {
                        log.warn("Không thể xóa giỏ hàng nhóm cho bàn {}: {}", cartClearTableId, ex.getMessage());
                    }
                };
                if (TransactionSynchronizationManager.isSynchronizationActive()) {
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            clearAction.run();
                        }
                    });
                } else {
                    clearAction.run();
                }
            }
        }

        return toOrderResponse(order, allItems);
    }

    private Set<UUID> resolveAllowedSourceTableIds(
            UUID requestTableId,
            UUID effectiveTableId,
            OrderEntity mergedMasterOrder
    ) {
        Set<UUID> allowed = new java.util.HashSet<>();
        if (requestTableId != null) {
            allowed.add(requestTableId);
        }
        if (effectiveTableId != null) {
            allowed.add(effectiveTableId);
        }
        if (mergedMasterOrder != null && mergedMasterOrder.getId() != null && orderTableRepositoryProvider != null) {
            OrderTableRepository orderTableRepo = orderTableRepositoryProvider.getIfAvailable();
            if (orderTableRepo != null) {
                for (OrderTableEntity ot : orderTableRepo.findByOrderIdAndIsActiveTrue(mergedMasterOrder.getId())) {
                    if (ot.getTableId() != null) {
                        allowed.add(ot.getTableId());
                    }
                }
            }
        }
        return allowed;
    }

    /**
     * Nếu bàn đang nằm trong một nhóm bàn gộp active (order_tables), trả về đơn chung đang phục vụ của nhóm đó.
     */
    private OrderEntity resolveMergedGroupOrder(UUID tableUuid) {
        if (orderTableRepositoryProvider == null || tableUuid == null) {
            return null;
        }
        OrderTableRepository orderTableRepo = orderTableRepositoryProvider.getIfAvailable();
        if (orderTableRepo == null) {
            return null;
        }
        Optional<OrderTableEntity> activeLink = orderTableRepo.findByTableIdAndIsActiveTrue(tableUuid);
        if (activeLink.isEmpty() || activeLink.get().getOrderId() == null) {
            return null;
        }
        OrderEntity linkedOrder = orderRepository.findById(activeLink.get().getOrderId()).orElse(null);
        if (linkedOrder == null || linkedOrder.getStatus() == null) {
            return null;
        }
        String status = linkedOrder.getStatus().trim().toUpperCase(Locale.ROOT);
        if ("PLACED".equals(status) || "CONFIRMED".equals(status) || "SERVED".equals(status)) {
            return linkedOrder;
        }
        return null;
    }

    /**
     * Lấy chi tiết order theo ID.
     */
    @Transactional(readOnly = true)
    public OrderDtos.OrderResponse getOrder(UUID orderId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order không tồn tại: " + orderId));
        List<OrderItemEntity> items = orderItemRepository.findByOrderId(orderId);
        return toOrderResponse(order, items);
    }

    /**
     * Lấy danh sách tất cả các order đang hoạt động (chưa hoàn tất hoặc hủy).
     * Khắc phục N+1 query: Dùng findByOrderIdIn() gom 1 câu query duy nhất cho toàn bộ items.
     */
    @Transactional(readOnly = true)
    public List<OrderDtos.OrderResponse> getActiveOrders() {
        List<OrderEntity> orders = orderRepository.findByStatusIn(List.of("PLACED", "CONFIRMED", "SERVED"));
        if (orders.isEmpty()) {
            return List.of();
        }

        List<UUID> orderIds = orders.stream().map(OrderEntity::getId).toList();
        java.util.Map<UUID, List<OrderItemEntity>> itemsByOrderId = orderItemRepository.findByOrderIdIn(orderIds)
                .stream()
                .collect(java.util.stream.Collectors.groupingBy(OrderItemEntity::getOrderId));

        return orders.stream()
                .map(order -> toOrderResponse(order, itemsByOrderId.getOrDefault(order.getId(), List.of())))
                .toList();
    }

    /**
     * Phục vụ xác nhận đã giao 1 món cho khách (READY -> SERVED).
     * Dùng atomic conditional update để chống giao trùng hoặc race condition khi 2 phục vụ bấm cùng lúc.
     * Nếu toàn bộ món hợp lệ (không bị REJECTED) trong đơn đều đã SERVED, tự đồng bộ trạng thái đơn sang SERVED
     * nhưng KHÔNG tự giải phóng bàn sang VACANT.
     */
    @Transactional
    public OrderDtos.OrderItemResponse serveOrderItem(UUID itemId) {
        OrderItemEntity item = orderItemRepository.findById(itemId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy món với ID: " + itemId));

        String currentStatus = item.getStatus() != null ? item.getStatus().toUpperCase() : "";
        if ("SERVED".equals(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Món '" + item.getDishNameSnapshot() + "' đã được giao cho khách trước đó.");
        }
        if ("WAITING".equals(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Món '" + item.getDishNameSnapshot() + "' đang chờ bếp chế biến, chưa thể giao.");
        }
        if ("REJECTED".equals(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Món '" + item.getDishNameSnapshot() + "' đã bị bếp từ chối, không thể giao.");
        }
        if (!"READY".equals(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Trạng thái món không hợp lệ để giao: " + item.getStatus());
        }

        Instant now = Instant.now();
        int updated = orderItemRepository.markAsServedIfReady(itemId, now);
        if (updated == 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Món '" + item.getDishNameSnapshot() + "' đã được cập nhật bởi thao tác khác.");
        }

        item.setStatus("SERVED");
        item.setServedAt(now);
        item.setUpdatedAt(now);

        // Đồng bộ trạng thái Order sang SERVED nếu tất cả món không bị REJECTED đều đã SERVED.
        // Lưu ý: markAsServedIfReady dùng @Modifying(clearAutomatically = true) nên item đã bị detach;
        // luôn nạp OrderEntity trực tiếp qua orderRepository thay vì gọi item.getOrder() (tránh LazyInitializationException).
        OrderEntity order = item.getOrderId() != null
                ? orderRepository.findById(item.getOrderId()).orElse(null)
                : null;

        if (item.getOrderId() != null) {
            List<OrderItemEntity> orderItems = orderItemRepository.findByOrderId(item.getOrderId());
            boolean hasUnserved = orderItems.stream()
                    .anyMatch(i -> "WAITING".equalsIgnoreCase(i.getStatus()) || "READY".equalsIgnoreCase(i.getStatus()));
            boolean hasServed = orderItems.stream()
                    .anyMatch(i -> "SERVED".equalsIgnoreCase(i.getStatus()));
            if (!hasUnserved && hasServed && order != null) {
                if ("PLACED".equalsIgnoreCase(order.getStatus()) || "CONFIRMED".equalsIgnoreCase(order.getStatus())) {
                    order.setStatus("SERVED");
                    order.setUpdatedAt(now);
                    orderRepository.save(order);
                }
            }
        }

        Map<String, Object> servedEvent = new LinkedHashMap<>();
        servedEvent.put("eventType", "ORDER_ITEM_SERVED");
        servedEvent.put("type", "ORDER_ITEM_SERVED");
        servedEvent.put("orderId", item.getOrderId());
        servedEvent.put("itemId", item.getId());
        servedEvent.put("status", "SERVED");
        servedEvent.put("servedAt", now);
        publishRealtimeEventAfterCommit(TableService.POS_TABLES_TOPIC, servedEvent);

        if (order != null && order.getTableId() != null) {
            TableOrderRealtimeEvent customerEvent = TableOrderRealtimeEvent.itemStatusUpdated(
                    order.getTableId(),
                    order.getId(),
                    order.getOrderCode(),
                    item.getId(),
                    "SERVED",
                    now
            );
            publishRealtimeEventAfterCommit(
                    TableOrderRealtimeEvent.topicForTable(order.getTableId()),
                    customerEvent
            );
        }

        String imageUrl = dishRepository.findById(item.getDishId())
                .map(DishEntity::getImageUrl)
                .orElse(null);
        return toOrderItemResponse(item, imageUrl);
    }

    /**
     * POST /api/v1/customer/orders/items/{itemId}/nudge
     * Khách giục bếp cho món ăn đang chờ:
     * - Khóa bi quan dòng món (SELECT ... FOR UPDATE) để chống lost update khi khách bấm đúp (MF-4).
     * - Yêu cầu xác thực X-Table-Token khớp bàn của đơn hàng.
     * - Trạng thái món phải là WAITING.
     * - SLA Gatekeeper: Thời gian chờ đã vượt slaDeadline của món (mặc định 15 phút nếu món không gán slaDeadline).
     * - Cooldown Gatekeeper: Cách lần giục gần nhất >= 5 phút (300 giây).
     * - Broadcast tới KDS (/topic/kds/orders, /topic/kitchen-orders) và Waiter (/topic/waiter/alerts).
     */
    @Transactional
    public OrderDtos.CustomerNudgeResponse nudgeOrderItem(UUID itemId, String tableToken) {
        OrderItemEntity item = orderItemRepository.findByIdForUpdate(itemId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy món với ID: " + itemId));

        OrderEntity order = orderRepository.findById(item.getOrderId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng chứa món này"));

        // 1. Xác thực X-Table-Token thuộc đúng bàn
        customerTableAuthService.verifyCanViewOrder(order.getTableId(), tableToken, null);

        // 2. Kiểm tra trạng thái món
        String currentStatus = item.getStatus() != null ? item.getStatus().toUpperCase() : "";
        if (!"WAITING".equals(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Chỉ có thể nhắc bếp cho món đang ở trạng thái chờ chế biến (WAITING). Trạng thái hiện tại: " + currentStatus);
        }

        Instant now = Instant.now();

        // 3. SLA Gatekeeper linh hoạt theo slaDeadline của món (mặc định 15 phút nếu chưa gán slaDeadline)
        Instant effectiveSlaDeadline = item.getSlaDeadline() != null
                ? item.getSlaDeadline()
                : item.getCreatedAt().plus(Duration.ofMinutes(15));
        long secondsSinceCreated = Duration.between(item.getCreatedAt(), now).getSeconds();
        if (now.isBefore(effectiveSlaDeadline)) {
            long secondsUntilSla = Duration.between(now, effectiveSlaDeadline).getSeconds();
            long minutesLeft = (secondsUntilSla + 59) / 60;
            long expectedPrepMinutes = Math.max(1, Duration.between(item.getCreatedAt(), effectiveSlaDeadline).toMinutes());
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Bếp đang chế biến đúng giờ (~" + expectedPrepMinutes + "p). Bạn có thể nhắc bếp sau khoảng " + minutesLeft + " phút nữa.");
        }

        // 4. Anti-Spam 5-minute Cooldown (300s)
        if (item.getLastNudgedAt() != null) {
            long secondsSinceLastNudge = java.time.Duration.between(item.getLastNudgedAt(), now).getSeconds();
            if (secondsSinceLastNudge < 300) {
                long cooldownLeft = 300 - secondsSinceLastNudge;
                throw new ResponseStatusException(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "Bạn vừa nhắc bếp cho món này. Vui lòng đợi thêm " + cooldownLeft + " giây trước khi nhắc lại.");
            }
        }

        // 5. Cập nhật số lần giục và thời gian giục
        int newNudgeCount = (item.getNudgeCount() != null ? item.getNudgeCount() : 0) + 1;
        item.setNudgeCount(newNudgeCount);
        item.setLastNudgedAt(now);
        item.setUpdatedAt(now);
        orderItemRepository.save(item);

        // 6. Lấy số bàn để hiển thị trong thông báo KDS và Waiter
        TableEntity table = tableRepository.findById(order.getTableId()).orElse(null);
        String tableNumber = table != null ? table.getTableNumber() : "N/A";
        String dishName = item.getDishNameSnapshot() != null ? item.getDishNameSnapshot() : "Món ăn";

        // 7. Broadcast tới KDS (/topic/kds/orders & /topic/kitchen-orders)
        Map<String, Object> kdsPayload = new LinkedHashMap<>();
        kdsPayload.put("action", "ITEM_NUDGED");
        kdsPayload.put("orderItemId", item.getId().toString());
        kdsPayload.put("orderId", order.getId().toString());
        kdsPayload.put("tableId", order.getTableId().toString());
        kdsPayload.put("tableNumber", tableNumber);
        kdsPayload.put("dishName", dishName);
        kdsPayload.put("quantity", item.getQuantity());
        kdsPayload.put("nudgeCount", newNudgeCount);
        kdsPayload.put("lastNudgedAt", now.toString());
        kdsPayload.put("waitingMinutes", secondsSinceCreated / 60);

        publishRealtimeEventAfterCommit("/topic/kds/orders", kdsPayload);
        publishRealtimeEventAfterCommit("/topic/kitchen-orders", kdsPayload);

        // 8. Broadcast cảnh báo rung cho Waiter (/topic/waiter/alerts)
        Map<String, Object> waiterPayload = new LinkedHashMap<>();
        waiterPayload.put("action", "WAITER_NUDGE_ALERT");
        waiterPayload.put("orderItemId", item.getId().toString());
        waiterPayload.put("tableId", order.getTableId().toString());
        waiterPayload.put("tableNumber", tableNumber);
        waiterPayload.put("dishName", dishName);
        waiterPayload.put("nudgeCount", newNudgeCount);
        waiterPayload.put("message", "Bàn " + tableNumber + " đang đợi món " + dishName + " (nhắc lần " + newNudgeCount + ")");

        publishRealtimeEventAfterCommit("/topic/waiter/alerts", waiterPayload);

        return new OrderDtos.CustomerNudgeResponse(
                item.getId(),
                newNudgeCount,
                now,
                300L,
                "Đã gửi yêu cầu nhắc bếp thành công.");
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private void publishRealtimeEventAfterCommit(String topic, Object payload) {
        SimpMessagingTemplate template = messagingTemplateProvider != null
                ? messagingTemplateProvider.getIfAvailable()
                : null;
        if (template == null) {
            return;
        }
        Runnable sendAction = () -> {
            try {
                template.convertAndSend(topic, payload);
            } catch (Exception ex) {
                log.warn("Không thể gửi STOMP event tới {}: {}", topic, ex.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendAction.run();
                }
            });
        } else {
            sendAction.run();
        }
    }

    /**
     * SF-6: Định mức thời gian chế biến dự kiến (SLA) căn khớp với từ vựng DishCategory chuẩn của hệ thống:
     * - DRINK / DESSERT: 5 phút
     * - APPETIZER / SIDE_DISH: 10 phút
     * - MAIN / COMBO (và mặc định): 15 phút
     */
    private long resolvePrepMinutes(DishEntity dish) {
        if (dish == null || dish.getCategory() == null) {
            return 15L;
        }
        return DishCategory.fromCode(dish.getCategory())
                .map(category -> switch (category) {
                    case DRINK, DESSERT -> 5L;
                    case APPETIZER, SIDE_DISH -> 10L;
                    case MAIN, COMBO -> 15L;
                })
                .orElse(15L);
    }

    private UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("'" + field + "' không phải UUID hợp lệ: " + value);
        }
    }

    private OrderDtos.OrderItemResponse toOrderItemResponse(OrderItemEntity item, String imageUrl) {
        return new OrderDtos.OrderItemResponse(
                item.getId(),
                item.getDishId(),
                item.getDishNameSnapshot(),
                item.getPortionId(),
                item.getPortionNameSnapshot(),
                item.getQuantity(),
                item.getUnitPrice(),
                item.getStatus(),
                item.getNotes(),
                item.getAllergyNote(),
                item.getCreatedAt(),
                item.getSlaDeadline(),
                item.getUpdatedAt(),
                imageUrl,
                item.getNudgeCount() != null ? item.getNudgeCount() : 0,
                item.getLastNudgedAt(),
                Boolean.TRUE.equals(item.getIsExpedited()),
                item.getSourceTableId()
        );
    }

    private OrderDtos.OrderResponse toOrderResponse(OrderEntity order, List<OrderItemEntity> items) {
        // Nạp trước ảnh của tất cả các món trong 1 truy vấn duy nhất (khắc phục N+1 query)
        List<UUID> dishIds = items.stream().map(OrderItemEntity::getDishId).distinct().toList();
        Map<UUID, String> imageByDishId = dishRepository.findAllById(dishIds).stream()
                .filter(d -> d.getImageUrl() != null && !d.getImageUrl().isBlank())
                .collect(java.util.stream.Collectors.toMap(DishEntity::getId, DishEntity::getImageUrl, (a, b) -> a));

        List<OrderDtos.OrderItemResponse> itemResponses = items.stream()
                .map(item -> toOrderItemResponse(item, imageByDishId.get(item.getDishId())))
                .toList();

        return new OrderDtos.OrderResponse(
                order.getId(),
                order.getTableId(),
                order.getOrderCode(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getCustomerNotes(),
                order.getOpenedAt(),
                order.getCreatedAt(),
                itemResponses
        );
    }

    private long computeOptionsExtraPrice(String optionsJson, List<String> selectedOptionIds) {
        if (optionsJson == null || optionsJson.isBlank() || selectedOptionIds == null || selectedOptionIds.isEmpty()) {
            return 0L;
        }
        try {
            JsonNode root = OPTIONS_MAPPER.readTree(optionsJson);
            if (!root.isArray()) {
                return 0L;
            }
            java.util.Set<String> wanted = new java.util.HashSet<>();
            for (String rawId : selectedOptionIds) {
                if (rawId != null && !rawId.isBlank()) {
                    wanted.add(rawId.trim());
                }
            }
            if (wanted.isEmpty()) {
                return 0L;
            }
            long extra = 0L;
            for (JsonNode group : root) {
                JsonNode items = group.path("items");
                if (!items.isArray()) continue;
                for (JsonNode item : items) {
                    String id = item.path("id").asText("");
                    if (id.isEmpty() || !wanted.contains(id)) continue;
                    if (item.has("isAvailable") && !item.path("isAvailable").asBoolean(true)) continue;
                    long price = item.path("extraPrice").asLong(0L);
                    if (price > 0L) {
                        extra += price;
                    }
                }
            }
            return extra;
        } catch (Exception ex) {
            log.warn("Không thể phân tích JSONB options để tính phụ thu: {}", ex.getMessage());
            return 0L;
        }
    }
}
