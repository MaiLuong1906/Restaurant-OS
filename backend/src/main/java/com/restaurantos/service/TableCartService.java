package com.restaurantos.service;

import com.restaurantos.dto.CartDtos;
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

@Service
@RequiredArgsConstructor
@Slf4j
public class TableCartService {

    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    // Cache giỏ hàng nhóm trong bộ nhớ thread-safe: key = tableId
    private final Map<UUID, CartDtos.TableCartDto> cartCache = new ConcurrentHashMap<>();
    // Khóa đồng bộ per-table để tránh race condition khi nhiều khách cùng thao tác
    private final Map<UUID, Object> tableLocks = new ConcurrentHashMap<>();
    // Lưu vết idempotencyKey gần nhất theo từng bàn (giới hạn 200 keys/bàn) để chống nhân đôi thao tác
    private final Map<UUID, Set<String>> processedIdempotencyKeys = new ConcurrentHashMap<>();

    private static final int SUBMIT_LOCK_TTL_SECONDS = 10;
    private static final int MAX_IDEMPOTENCY_KEYS_PER_TABLE = 200;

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
                }
            }
            return cart;
        }
    }

    /**
     * Thực hiện thao tác trên giỏ hàng nhóm (ADD_ITEM, UPDATE_QTY, REMOVE_ITEM, LOCK_SUBMIT, UNLOCK_SUBMIT, CLEAR)
     * và broadcast tới Topic STOMP: /topic/table/{tableId}/cart.
     */
    public CartDtos.TableCartDto applyAction(UUID tableId, CartDtos.CartActionRequest request) {
        if (request == null || request.action() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thao tác giỏ hàng không hợp lệ");
        }

        Object lock = tableLocks.computeIfAbsent(tableId, k -> new Object());
        CartDtos.TableCartDto updatedCart;

        synchronized (lock) {
            CartDtos.TableCartDto current = getCart(tableId);

            // Kiểm tra Idempotency Key (tránh cộng dồn món khi client retry mạng)
            String idempotencyKey = request.idempotencyKey();
            if (idempotencyKey != null && !idempotencyKey.isBlank()) {
                Set<String> tableKeys = processedIdempotencyKeys.computeIfAbsent(
                        tableId, k -> new LinkedHashSet<>());
                if (tableKeys.contains(idempotencyKey.trim())) {
                    return current;
                }
            }

            String action = request.action().toUpperCase(Locale.ROOT);
            Instant now = Instant.now();

            // 1. Thao tác Khóa gửi bếp (Distributed Submit Lock - AC-05)
            if ("LOCK_SUBMIT".equals(action)) {
                if (current.isSubmitLocked() && current.submitLockExpiresAt() != null && now.isBefore(current.submitLockExpiresAt())) {
                    if (!Objects.equals(current.submitLockedBy(), request.actorName())) {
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
                broadcastCart(tableId, updatedCart);
                return updatedCart;
            }

            // 2. Thao tác Mở khóa gửi bếp
            if ("UNLOCK_SUBMIT".equals(action)) {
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
                    String key = itemToAdd.itemKey();
                    int existingIndex = -1;
                    for (int i = 0; i < newItems.size(); i++) {
                        if (Objects.equals(newItems.get(i).itemKey(), key)) {
                            existingIndex = i;
                            break;
                        }
                    }

                    if (existingIndex >= 0) {
                        CartDtos.CartItemDto old = newItems.get(existingIndex);
                        CartDtos.CartItemDto merged = new CartDtos.CartItemDto(
                                old.itemKey(),
                                old.dishId(),
                                old.dishName(),
                                old.portionId(),
                                old.portionName(),
                                old.unitPrice(),
                                old.quantity() + itemToAdd.quantity(),
                                itemToAdd.notes() != null ? itemToAdd.notes() : old.notes(),
                                itemToAdd.modifiers() != null ? itemToAdd.modifiers() : old.modifiers(),
                                itemToAdd.addedByDeviceId() != null ? itemToAdd.addedByDeviceId() : old.addedByDeviceId(),
                                itemToAdd.addedByName() != null ? itemToAdd.addedByName() : old.addedByName(),
                                now
                        );
                        newItems.set(existingIndex, merged);
                    } else {
                        newItems.add(itemToAdd);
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

            // Tính toán lại tổng tiền số nguyên VND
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

    private void recordIdempotencyKey(UUID tableId, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return;
        }
        Set<String> tableKeys = processedIdempotencyKeys.computeIfAbsent(tableId, k -> new LinkedHashSet<>());
        if (tableKeys.size() >= MAX_IDEMPOTENCY_KEYS_PER_TABLE) {
            Iterator<String> it = tableKeys.iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        tableKeys.add(idempotencyKey.trim());
    }

    /**
     * Dọn sạch giỏ hàng nhóm và lịch sử idempotency khi phiên bàn đóng (VACANT).
     */
    public void clearCartForClosedSession(UUID tableId) {
        Object lock = tableLocks.computeIfAbsent(tableId, k -> new Object());
        synchronized (lock) {
            cartCache.remove(tableId);
            processedIdempotencyKeys.remove(tableId);
        }
    }

    /**
     * Xóa giỏ hàng khi đơn đã tạo thành công và broadcast tới bàn để chuyển hướng sang /orders (AC-05).
     */
    public void clearCartOnOrderPlaced(UUID tableId, UUID orderId) {
        Object lock = tableLocks.computeIfAbsent(tableId, k -> new Object());
        synchronized (lock) {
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
