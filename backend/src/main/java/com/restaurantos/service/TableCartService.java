package com.restaurantos.service;

import com.restaurantos.dto.CartDtos;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Quản lý trạng thái Giỏ hàng nhóm thời gian thực (Collaborative Shared Cart) theo từng bàn.
 * Lưu ý kiến trúc (SF-10): Giỏ hàng nháp trước khi đặt đơn (cartCache) và danh sách idempotencyKey gần nhất
 * (processedIdempotencyKeys, tối đa 1000 keys/bàn) được giữ trong bộ nhớ của tiến trình hiện tại (single-instance).
 * Khi tạo đơn chính thức (OrderService.createOrder), toàn bộ món và giá tiền được đối chiếu và lưu bền vững xuống PostgreSQL.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TableCartService {

    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    private final DishRepository dishRepository;
    private final DishPortionRepository dishPortionRepository;

    // Cache giỏ hàng nhóm trong bộ nhớ thread-safe: key = tableId
    private final Map<UUID, CartDtos.TableCartDto> cartCache = new ConcurrentHashMap<>();
    // Khóa đồng bộ per-table để tránh race condition khi nhiều khách cùng thao tác
    private final Map<UUID, Object> tableLocks = new ConcurrentHashMap<>();
    // Lưu vết idempotencyKey gần nhất theo từng bàn (giới hạn 1000 keys/bàn) để chống nhân đôi thao tác
    private final Map<UUID, Set<String>> processedIdempotencyKeys = new ConcurrentHashMap<>();
    // NEW-MF-3: Lưu danh tính (deviceId, fallback actorName) của người đang giữ khóa LOCK_SUBMIT theo bàn
    private final Map<UUID, String> submitLockOwnerByTable = new ConcurrentHashMap<>();

    private static final int SUBMIT_LOCK_TTL_SECONDS = 10;
    private static final int MAX_ITEM_QUANTITY = 99;
    private static final int MAX_IDEMPOTENCY_KEYS_PER_TABLE = 1000;

    /**
     * Lấy snapshot giỏ hàng nhóm hiện tại (hỗ trợ Reconnect REST Sync - AC-06).
     */
    public CartDtos.TableCartDto getCart(UUID tableId) {
        Object lock = tableLocks.computeIfAbsent(tableId, k -> new Object());
        synchronized (lock) {
            CartDtos.TableCartDto cart = cartCache.computeIfAbsent(tableId, id ->
                    new CartDtos.TableCartDto(id, Collections.emptyList(), 0L, false, null, null, 1L));

            // Kiểm tra và giải phóng khóa nộp đơn nếu đã hết hạn
            if (cart.isSubmitLocked() && cart.submitLockExpiresAt() != null) {
                if (Instant.now().isAfter(cart.submitLockExpiresAt())) {
                    cart = new CartDtos.TableCartDto(
                            cart.tableId(),
                            cart.items(),
                            cart.totalAmount(),
                            false,
                            null,
                            null,
                            cart.version() + 1,
                            cart.customerNotes(),
                            cart.tableAllergyNote(),
                            cart.lastSubmittedOrderId()
                    );
                    cartCache.put(tableId, cart);
                    submitLockOwnerByTable.remove(tableId);
                }
            }
            return cart;
        }
    }

    /**
     * Thực hiện thao tác trên giỏ hàng nhóm (ADD_ITEM, UPDATE_QTY, UPDATE_NOTE, UPDATE_CUSTOMER_NOTES,
     * UPDATE_ALLERGY_NOTE, REMOVE_ITEM, LOCK_SUBMIT, UNLOCK_SUBMIT, CLEAR)
     * và broadcast tới Topic STOMP: /topic/table/{tableId}/cart.
     */
    public CartDtos.TableCartDto applyAction(UUID tableId, CartDtos.CartActionRequest request) {
        if (request == null || request.action() == null || request.action().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thao tác giỏ hàng không hợp lệ");
        }

        Object lock = tableLocks.computeIfAbsent(tableId, k -> new Object());
        CartDtos.TableCartDto updatedCart;

        synchronized (lock) {
            CartDtos.TableCartDto current = getCart(tableId);

            // Kiểm tra Idempotency Key (tránh cộng dồn món hoặc kéo dài TTL khóa khi client retry mạng)
            String idempotencyKey = request.idempotencyKey();
            if (idempotencyKey != null && !idempotencyKey.isBlank()) {
                Set<String> tableKeys = processedIdempotencyKeys.computeIfAbsent(
                        tableId, k -> new LinkedHashSet<>());
                if (tableKeys.contains(idempotencyKey.trim())) {
                    return current;
                }
            }

            String action = request.action().trim().toUpperCase(Locale.ROOT);
            Instant now = Instant.now();

            // 1. Thao tác Khóa gửi bếp (Distributed Submit Lock - AC-05, SF-4 & NEW-MF-3)
            String requesterLockOwner = resolveLockOwner(request);
            if ("LOCK_SUBMIT".equals(action)) {
                if (current.isSubmitLocked() && current.submitLockExpiresAt() != null && now.isBefore(current.submitLockExpiresAt())) {
                    String currentOwner = submitLockOwnerByTable.get(tableId);
                    if (currentOwner != null && !currentOwner.equals(requesterLockOwner)) {
                        throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Giỏ hàng đang được gửi bởi " + current.submitLockedBy() + ". Vui lòng chờ trong giây lát.");
                    }
                }
                Instant expiresAt = now.plusSeconds(SUBMIT_LOCK_TTL_SECONDS);
                updatedCart = new CartDtos.TableCartDto(
                        tableId,
                        current.items(),
                        current.totalAmount(),
                        true,
                        request.actorName() != null ? request.actorName() : "Thành viên",
                        expiresAt,
                        current.version() + 1,
                        current.customerNotes(),
                        current.tableAllergyNote(),
                        current.lastSubmittedOrderId()
                );
                cartCache.put(tableId, updatedCart);
                submitLockOwnerByTable.put(tableId, requesterLockOwner);
                recordIdempotencyKey(tableId, idempotencyKey);
                broadcastCart(tableId, updatedCart);
                return updatedCart;
            }

            // 2. Thao tác Mở khóa gửi bếp (SF-4 & NEW-MF-3: chỉ đúng người đang giữ khóa mới được mở)
            if ("UNLOCK_SUBMIT".equals(action)) {
                if (current.isSubmitLocked() && current.submitLockExpiresAt() != null && now.isBefore(current.submitLockExpiresAt())) {
                    String currentOwner = submitLockOwnerByTable.get(tableId);
                    if (currentOwner != null && !currentOwner.equals(requesterLockOwner)) {
                        throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Chỉ " + current.submitLockedBy() + " mới có thể hủy khóa gửi đơn hiện tại.");
                    }
                }
                updatedCart = new CartDtos.TableCartDto(
                        tableId,
                        current.items(),
                        current.totalAmount(),
                        false,
                        null,
                        null,
                        current.version() + 1,
                        current.customerNotes(),
                        current.tableAllergyNote(),
                        current.lastSubmittedOrderId()
                );
                cartCache.put(tableId, updatedCart);
                submitLockOwnerByTable.remove(tableId);
                recordIdempotencyKey(tableId, idempotencyKey);
                broadcastCart(tableId, updatedCart);
                return updatedCart;
            }

            // Nếu đang trong thời gian khóa submit, chặn các thao tác sửa đổi giỏ hàng
            if (current.isSubmitLocked() && current.submitLockExpiresAt() != null && now.isBefore(current.submitLockExpiresAt())) {
                throw new ResponseStatusException(
                        HttpStatus.LOCKED,
                        "Giỏ hàng đang được gửi xuống bếp bởi " + current.submitLockedBy() + ". Không thể chỉnh sửa lúc này.");
            }

            List<CartDtos.CartItemDto> newItems = new ArrayList<>(current.items());
            String nextCustomerNotes = current.customerNotes() != null ? current.customerNotes() : "";
            String nextAllergyNote = current.tableAllergyNote() != null ? current.tableAllergyNote() : "";
            UUID nextLastSubmittedOrderId = current.lastSubmittedOrderId();

            switch (action) {
                case "ADD_ITEM" -> {
                    nextLastSubmittedOrderId = null;
                    if (request.item() == null) {
                        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu thông tin món cần thêm");
                    }
                    CartDtos.CartItemDto itemToAdd = request.item();

                    // MF-5: Chặn số lượng âm, bằng 0 hoặc vượt ngưỡng cho phép
                    if (itemToAdd.quantity() < 1 || itemToAdd.quantity() > MAX_ITEM_QUANTITY) {
                        throw new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "Số lượng món thêm vào giỏ phải từ 1 đến " + MAX_ITEM_QUANTITY);
                    }
                    if (itemToAdd.dishId() == null) {
                        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "dishId không được để trống");
                    }

                    // SF-1: Đối chiếu món và phần ăn trực tiếp từ DB, lấy unitPrice chuẩn từ server thay vì tin client
                    CartDtos.CartItemDto verifiedItem = verifyAndNormalizeCartItem(itemToAdd, now);

                    String key = verifiedItem.itemKey();
                    int existingIndex = -1;
                    for (int i = 0; i < newItems.size(); i++) {
                        if (Objects.equals(newItems.get(i).itemKey(), key)) {
                            existingIndex = i;
                            break;
                        }
                    }

                    if (existingIndex >= 0) {
                        CartDtos.CartItemDto old = newItems.get(existingIndex);
                        // NEW-MF-3: Chặn client gửi trùng itemKey kèm dishId/portionId khác để ghi đè món cũ
                        if (!Objects.equals(old.dishId(), verifiedItem.dishId())
                                || !Objects.equals(old.portionId(), verifiedItem.portionId())) {
                            throw new ResponseStatusException(
                                    HttpStatus.BAD_REQUEST,
                                    "itemKey '" + key + "' không khớp với món hoặc phần ăn đã tồn tại trong giỏ.");
                        }
                        int mergedQty = old.quantity() + verifiedItem.quantity();
                        if (mergedQty > MAX_ITEM_QUANTITY) {
                            throw new ResponseStatusException(
                                    HttpStatus.BAD_REQUEST,
                                    "Tổng số lượng cho một dòng món không được vượt quá " + MAX_ITEM_QUANTITY);
                        }
                        CartDtos.CartItemDto merged = new CartDtos.CartItemDto(
                                old.itemKey(),
                                verifiedItem.dishId(),
                                verifiedItem.dishName(),
                                verifiedItem.portionId(),
                                verifiedItem.portionName(),
                                verifiedItem.unitPrice(),
                                mergedQty,
                                verifiedItem.notes() != null ? verifiedItem.notes() : old.notes(),
                                verifiedItem.modifiers() != null ? verifiedItem.modifiers() : old.modifiers(),
                                verifiedItem.addedByDeviceId() != null ? verifiedItem.addedByDeviceId() : old.addedByDeviceId(),
                                verifiedItem.addedByName() != null ? verifiedItem.addedByName() : old.addedByName(),
                                now
                        );
                        newItems.set(existingIndex, merged);
                    } else {
                        newItems.add(verifiedItem);
                    }
                }

                case "UPDATE_QTY" -> {
                    String key = request.itemKey();
                    int delta = request.delta() != null ? request.delta() : 0;
                    for (int i = 0; i < newItems.size(); i++) {
                        CartDtos.CartItemDto it = newItems.get(i);
                        if (Objects.equals(it.itemKey(), key)) {
                            int newQty = it.quantity() + delta;
                            if (newQty <= 0) {
                                newItems.remove(i);
                            } else {
                                if (newQty > MAX_ITEM_QUANTITY) {
                                    throw new ResponseStatusException(
                                            HttpStatus.BAD_REQUEST,
                                            "Tổng số lượng cho một dòng món không được vượt quá " + MAX_ITEM_QUANTITY);
                                }
                                CartDtos.CartItemDto updated = new CartDtos.CartItemDto(
                                        it.itemKey(),
                                        it.dishId(),
                                        it.dishName(),
                                        it.portionId(),
                                        it.portionName(),
                                        it.unitPrice(),
                                        newQty,
                                        it.notes(),
                                        it.modifiers(),
                                        request.deviceId() != null ? request.deviceId() : it.addedByDeviceId(),
                                        request.actorName() != null ? request.actorName() : it.addedByName(),
                                        it.addedAt()
                                );
                                newItems.set(i, updated);
                            }
                            break;
                        }
                    }
                }

                case "UPDATE_NOTE" -> {
                    String key = request.itemKey();
                    String updatedNote = request.notes() != null ? request.notes().trim() : "";
                    for (int i = 0; i < newItems.size(); i++) {
                        CartDtos.CartItemDto it = newItems.get(i);
                        if (Objects.equals(it.itemKey(), key)) {
                            CartDtos.CartItemDto updated = new CartDtos.CartItemDto(
                                    it.itemKey(),
                                    it.dishId(),
                                    it.dishName(),
                                    it.portionId(),
                                    it.portionName(),
                                    it.unitPrice(),
                                    it.quantity(),
                                    updatedNote.isEmpty() ? null : updatedNote,
                                    it.modifiers(),
                                    it.addedByDeviceId(),
                                    it.addedByName(),
                                    it.addedAt()
                            );
                            newItems.set(i, updated);
                            break;
                        }
                    }
                }

                case "UPDATE_CUSTOMER_NOTES" -> {
                    nextCustomerNotes = request.customerNotes() != null
                            ? request.customerNotes()
                            : (request.notes() != null ? request.notes() : "");
                }

                case "UPDATE_ALLERGY_NOTE" -> {
                    nextAllergyNote = request.tableAllergyNote() != null
                            ? request.tableAllergyNote()
                            : (request.notes() != null ? request.notes() : "");
                }

                case "REMOVE_ITEM" -> {
                    String key = request.itemKey();
                    newItems.removeIf(it -> Objects.equals(it.itemKey(), key));
                }

                case "CLEAR" -> {
                    newItems.clear();
                    nextCustomerNotes = "";
                    nextAllergyNote = "";
                }

                default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hành động không hỗ trợ: " + action);
            }

            // Tính toán lại tổng tiền số nguyên VND dựa trên unitPrice chuẩn từ DB
            long total = 0L;
            for (CartDtos.CartItemDto it : newItems) {
                total += (it.unitPrice() != null ? it.unitPrice() : 0L) * it.quantity();
            }

            updatedCart = new CartDtos.TableCartDto(
                    tableId,
                    Collections.unmodifiableList(newItems),
                    total,
                    false,
                    null,
                    null,
                    current.version() + 1,
                    nextCustomerNotes,
                    nextAllergyNote,
                    nextLastSubmittedOrderId
            );
            cartCache.put(tableId, updatedCart);
            recordIdempotencyKey(tableId, idempotencyKey);
        }

        broadcastCart(tableId, updatedCart);
        return updatedCart;
    }

    /**
     * SF-1: Tra cứu món & khẩu phần từ DB để chống client giả mạo unitPrice hoặc thêm món không tồn tại / hết hàng.
     */
    private CartDtos.CartItemDto verifyAndNormalizeCartItem(CartDtos.CartItemDto rawItem, Instant now) {
        DishEntity dish = dishRepository.findById(rawItem.dishId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Món ăn không tồn tại: " + rawItem.dishId()));

        if (Boolean.FALSE.equals(dish.getIsAvailable())) {
            String reason = (dish.getSoldOutReason() != null && !dish.getSoldOutReason().isBlank())
                    ? dish.getSoldOutReason()
                    : "Tạm hết hàng";
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Món '" + dish.getName() + "' hiện không thể gọi (" + reason + ")");
        }

        DishPortionEntity resolvedPortion;
        if (rawItem.portionId() != null) {
            resolvedPortion = dishPortionRepository.findById(rawItem.portionId())
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.BAD_REQUEST, "Phần ăn không tồn tại: " + rawItem.portionId()));
            if (!dish.getId().equals(resolvedPortion.getDishId())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Phần ăn '" + resolvedPortion.getPortionName() + "' không thuộc món '" + dish.getName() + "'");
            }
        } else {
            Optional<DishPortionEntity> defaultPortion = dishPortionRepository.findByDishIdAndIsDefaultTrue(dish.getId());
            resolvedPortion = defaultPortion
                    .or(() -> dishPortionRepository.findByDishId(dish.getId()).stream().findFirst())
                    .orElse(null);

            // NEW-MF-2: Đồng nhất với OrderService (order_items.portion_id NOT NULL) — mọi món kể cả Combo đều phải có portion
            if (resolvedPortion == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Món '" + dish.getName() + "' hiện chưa có định lượng phục vụ");
            }
        }

        UUID portionId = resolvedPortion.getId();
        String portionName = resolvedPortion.getPortionName();
        Long serverUnitPrice = resolvedPortion.getPrice();

        if (Boolean.TRUE.equals(dish.getIsCombo())) {
            if (dish.getPrice() != null && dish.getPrice() > 0) {
                serverUnitPrice = dish.getPrice();
            }
            portionName = "Combo";
        }

        if (serverUnitPrice == null || serverUnitPrice < 0L) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Giá món '" + dish.getName() + "' trên hệ thống chưa hợp lệ");
        }

        String resolvedItemKey = (rawItem.itemKey() != null && !rawItem.itemKey().isBlank())
                ? rawItem.itemKey().trim()
                : dish.getId() + "::" + (portionId != null ? portionId : "default");

        return new CartDtos.CartItemDto(
                resolvedItemKey,
                dish.getId(),
                dish.getName(),
                portionId,
                portionName,
                serverUnitPrice,
                rawItem.quantity(),
                rawItem.notes(),
                rawItem.modifiers(),
                rawItem.addedByDeviceId(),
                rawItem.addedByName(),
                rawItem.addedAt() != null ? rawItem.addedAt() : now
        );
    }

    private void recordIdempotencyKey(UUID tableId, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return;
        }
        Set<String> tableKeys = processedIdempotencyKeys.computeIfAbsent(tableId, k -> new LinkedHashSet<>());
        if (tableKeys.size() >= MAX_IDEMPOTENCY_KEYS_PER_TABLE) {
            Iterator<String> it = tableKeys.iterator();
            if (it.hasNext()) {
                String evicted = it.next();
                it.remove();
                log.warn("Đã xóa idempotencyKey cũ nhất ({}) của giỏ bàn {} do đạt ngưỡng {} keys",
                        evicted, tableId, MAX_IDEMPOTENCY_KEYS_PER_TABLE);
            }
        }
        tableKeys.add(idempotencyKey.trim());
    }

    private String resolveLockOwner(CartDtos.CartActionRequest request) {
        if (request.deviceId() != null && !request.deviceId().isBlank()) {
            return "DEV:" + request.deviceId().trim();
        }
        if (request.actorName() != null && !request.actorName().isBlank()) {
            return "ACTOR:" + request.actorName().trim();
        }
        return "ANONYMOUS";
    }

    /**
     * Dọn sạch giỏ hàng nhóm và lịch sử idempotency khi phiên bàn đóng (VACANT).
     */
    public void clearCartForClosedSession(UUID tableId) {
        Object lock = tableLocks.computeIfAbsent(tableId, k -> new Object());
        synchronized (lock) {
            cartCache.remove(tableId);
            processedIdempotencyKeys.remove(tableId);
            submitLockOwnerByTable.remove(tableId);
        }
    }

    /**
     * Xóa giỏ hàng khi đơn từ giỏ nhóm đã tạo thành công và broadcast tới bàn để chuyển hướng sang /orders (AC-05).
     */
    public void clearCartOnOrderPlaced(UUID tableId, UUID orderId) {
        Object lock = tableLocks.computeIfAbsent(tableId, k -> new Object());
        synchronized (lock) {
            submitLockOwnerByTable.remove(tableId);
            CartDtos.TableCartDto clearedCart = new CartDtos.TableCartDto(
                    tableId,
                    Collections.emptyList(),
                    0L,
                    false,
                    null,
                    null,
                    System.currentTimeMillis(),
                    "",
                    "",
                    orderId
            );
            cartCache.put(tableId, clearedCart);

            // Broadcast thông báo đơn đã gửi bếp thành công
            SimpMessagingTemplate template = messagingTemplateProvider != null ? messagingTemplateProvider.getIfAvailable() : null;
            if (template != null) {
                try {
                    Map<String, Object> payload = Map.of(
                            "action", "ORDER_SUBMITTED",
                            "tableId", tableId.toString(),
                            "orderId", orderId.toString(),
                            "cart", clearedCart
                    );
                    template.convertAndSend("/topic/table/" + tableId + "/cart", payload);
                } catch (Exception ex) {
                    log.warn("Lỗi broadcast ORDER_SUBMITTED tới bàn {}: {}", tableId, ex.getMessage());
                }
            }
        }
    }

    private void broadcastCart(UUID tableId, CartDtos.TableCartDto cart) {
        SimpMessagingTemplate template = messagingTemplateProvider != null ? messagingTemplateProvider.getIfAvailable() : null;
        if (template != null) {
            try {
                template.convertAndSend("/topic/table/" + tableId + "/cart", cart);
            } catch (Exception ex) {
                log.warn("Lỗi broadcast cart tới bàn {}: {}", tableId, ex.getMessage());
            }
        }
    }
}
