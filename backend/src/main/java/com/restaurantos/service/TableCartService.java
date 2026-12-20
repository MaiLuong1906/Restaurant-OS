package com.restaurantos.service;

import com.restaurantos.dto.CartDtos;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.OrderTableEntity;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.OrderTableRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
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
@Slf4j
public class TableCartService {

    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    private final DishRepository dishRepository;
    private final DishPortionRepository dishPortionRepository;
    private final ObjectProvider<OrderTableRepository> orderTableRepositoryProvider;

    public TableCartService(
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            DishRepository dishRepository,
            DishPortionRepository dishPortionRepository) {
        this(messagingTemplateProvider, dishRepository, dishPortionRepository, null);
    }

    @Autowired
    public TableCartService(
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            DishRepository dishRepository,
            DishPortionRepository dishPortionRepository,
            ObjectProvider<OrderTableRepository> orderTableRepositoryProvider) {
        this.messagingTemplateProvider = messagingTemplateProvider;
        this.dishRepository = dishRepository;
        this.dishPortionRepository = dishPortionRepository;
        this.orderTableRepositoryProvider = orderTableRepositoryProvider;
    }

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
     * Nếu bàn đang là bàn phụ trong nhóm bàn đã gộp, tự động ánh xạ sang giỏ hàng chung của bàn chính.
     */
    public CartDtos.TableCartDto getCart(UUID tableId) {
        UUID effectiveTableId = resolveEffectiveCartTableId(tableId);
        return getCartDirect(effectiveTableId);
    }

    private CartDtos.TableCartDto getCartDirect(UUID tableId) {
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
     * và broadcast tới Topic STOMP: /topic/table/{tableId}/cart (bao gồm toàn bộ bàn trong nhóm gộp nếu có).
     */
    public CartDtos.TableCartDto applyAction(UUID tableId, CartDtos.CartActionRequest request) {
        if (request == null || request.action() == null || request.action().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thao tác giỏ hàng không hợp lệ");
        }

        final UUID originTableId = tableId;
        tableId = resolveEffectiveCartTableId(tableId);
        Object lock = tableLocks.computeIfAbsent(tableId, k -> new Object());
        CartDtos.TableCartDto updatedCart;

        synchronized (lock) {
            CartDtos.TableCartDto current = getCartDirect(tableId);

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
                    CartDtos.CartItemDto verifiedItem = verifyAndNormalizeCartItem(itemToAdd, originTableId, now);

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
                                now,
                                old.addedByTableId() != null ? old.addedByTableId() : verifiedItem.addedByTableId()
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
                                        it.addedAt(),
                                        it.addedByTableId()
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
                                    it.addedAt(),
                                    it.addedByTableId()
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
    private CartDtos.CartItemDto verifyAndNormalizeCartItem(CartDtos.CartItemDto rawItem, UUID originTableId, Instant now) {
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
                rawItem.addedAt() != null ? rawItem.addedAt() : now,
                rawItem.addedByTableId() != null ? rawItem.addedByTableId() : originTableId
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
     * Gộp giỏ hàng nháp của các bàn phụ vào giỏ hàng chung của bàn chính sau khi POS gộp bàn,
     * đồng thời broadcast snapshot mới nhất tới toàn bộ các bàn trong nhóm để đồng bộ tức thì.
     */
    public void mergeCartsOnTableMerge(UUID masterTableId, Collection<UUID> memberTableIds, UUID masterOrderId) {
        if (masterTableId == null) {
            return;
        }
        List<CartDtos.CartItemDto> collectedMemberItems = new ArrayList<>();
        List<String> memberCustomerNotes = new ArrayList<>();
        List<String> memberAllergyNotes = new ArrayList<>();
        long maxMemberVersion = 0L;
        Set<UUID> allGroupTables = new LinkedHashSet<>();
        allGroupTables.add(masterTableId);

        if (memberTableIds != null) {
            for (UUID memberId : memberTableIds) {
                if (memberId == null || memberId.equals(masterTableId)) {
                    continue;
                }
                allGroupTables.add(memberId);
                Object memberLock = tableLocks.computeIfAbsent(memberId, k -> new Object());
                synchronized (memberLock) {
                    CartDtos.TableCartDto memberCart = cartCache.remove(memberId);
                    submitLockOwnerByTable.remove(memberId);
                    if (memberCart != null) {
                        maxMemberVersion = Math.max(maxMemberVersion, memberCart.version());
                        if (memberCart.items() != null && !memberCart.items().isEmpty()) {
                            for (CartDtos.CartItemDto memberItem : memberCart.items()) {
                                if (memberItem.addedByTableId() != null) {
                                    collectedMemberItems.add(memberItem);
                                } else {
                                    collectedMemberItems.add(new CartDtos.CartItemDto(
                                            memberItem.itemKey(),
                                            memberItem.dishId(),
                                            memberItem.dishName(),
                                            memberItem.portionId(),
                                            memberItem.portionName(),
                                            memberItem.unitPrice(),
                                            memberItem.quantity(),
                                            memberItem.notes(),
                                            memberItem.modifiers(),
                                            memberItem.addedByDeviceId(),
                                            memberItem.addedByName(),
                                            memberItem.addedAt(),
                                            memberId
                                    ));
                                }
                            }
                        }
                        if (memberCart.customerNotes() != null && !memberCart.customerNotes().isBlank()) {
                            memberCustomerNotes.add(memberCart.customerNotes().trim());
                        }
                        if (memberCart.tableAllergyNote() != null && !memberCart.tableAllergyNote().isBlank()) {
                            memberAllergyNotes.add(memberCart.tableAllergyNote().trim());
                        }
                    }
                }
            }
        }

        Object masterLock = tableLocks.computeIfAbsent(masterTableId, k -> new Object());
        CartDtos.TableCartDto mergedCart;
        synchronized (masterLock) {
            CartDtos.TableCartDto current = getCartDirect(masterTableId);
            List<CartDtos.CartItemDto> mergedItems = new ArrayList<>(current.items());

            for (CartDtos.CartItemDto memberItem : collectedMemberItems) {
                int existingIdx = -1;
                for (int i = 0; i < mergedItems.size(); i++) {
                    if (Objects.equals(mergedItems.get(i).itemKey(), memberItem.itemKey())) {
                        existingIdx = i;
                        break;
                    }
                }
                if (existingIdx >= 0) {
                    CartDtos.CartItemDto existing = mergedItems.get(existingIdx);
                    int nextQty = Math.min(MAX_ITEM_QUANTITY, existing.quantity() + memberItem.quantity());
                    mergedItems.set(existingIdx, new CartDtos.CartItemDto(
                            existing.itemKey(),
                            existing.dishId(),
                            existing.dishName(),
                            existing.portionId(),
                            existing.portionName(),
                            existing.unitPrice(),
                            nextQty,
                            existing.notes() != null ? existing.notes() : memberItem.notes(),
                            existing.modifiers(),
                            existing.addedByDeviceId(),
                            existing.addedByName(),
                            existing.addedAt(),
                            existing.addedByTableId() != null ? existing.addedByTableId() : memberItem.addedByTableId()
                    ));
                } else {
                    mergedItems.add(memberItem);
                }
            }

            long total = 0L;
            for (CartDtos.CartItemDto it : mergedItems) {
                total += (it.unitPrice() != null ? it.unitPrice() : 0L) * it.quantity();
            }

            String mergedCustomerNotes = mergeNoteStrings(current.customerNotes(), memberCustomerNotes);
            String mergedAllergyNote = mergeNoteStrings(current.tableAllergyNote(), memberAllergyNotes);
            long nextVersion = Math.max(current.version(), maxMemberVersion) + 1;

            mergedCart = new CartDtos.TableCartDto(
                    masterTableId,
                    Collections.unmodifiableList(mergedItems),
                    total,
                    false,
                    null,
                    null,
                    nextVersion,
                    mergedCustomerNotes,
                    mergedAllergyNote,
                    masterOrderId != null ? masterOrderId : current.lastSubmittedOrderId()
            );
            cartCache.put(masterTableId, mergedCart);
            submitLockOwnerByTable.remove(masterTableId);
        }

        // Bổ sung cả các bàn phụ cũ đã nằm sẵn trong nhóm gộp trước đó (gộp dây chuyền)
        allGroupTables.addAll(resolveGroupTableIds(masterTableId));
        broadcastCartToTargets(allGroupTables, mergedCart);
    }

    private String mergeNoteStrings(String primaryNote, List<String> memberNotes) {
        LinkedHashSet<String> parts = new LinkedHashSet<>();
        if (primaryNote != null && !primaryNote.isBlank()) {
            parts.add(primaryNote.trim());
        }
        if (memberNotes != null) {
            for (String note : memberNotes) {
                if (note != null && !note.isBlank()) {
                    parts.add(note.trim());
                }
            }
        }
        return String.join(" | ", parts);
    }

    /**
     * Xóa giỏ hàng khi đơn từ giỏ nhóm đã tạo thành công và broadcast tới toàn bộ các bàn trong nhóm để chuyển hướng sang /orders (AC-05).
     */
    public void clearCartOnOrderPlaced(UUID tableId, UUID orderId) {
        UUID effectiveTableId = resolveEffectiveCartTableId(tableId);
        Object lock = tableLocks.computeIfAbsent(effectiveTableId, k -> new Object());
        synchronized (lock) {
            submitLockOwnerByTable.remove(effectiveTableId);
            CartDtos.TableCartDto clearedCart = new CartDtos.TableCartDto(
                    effectiveTableId,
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
            cartCache.put(effectiveTableId, clearedCart);

            // Broadcast thông báo đơn đã gửi bếp thành công tới toàn bộ bàn trong nhóm (bàn chính + bàn phụ)
            SimpMessagingTemplate template = messagingTemplateProvider != null ? messagingTemplateProvider.getIfAvailable() : null;
            if (template != null) {
                for (UUID targetId : resolveGroupTableIds(effectiveTableId)) {
                    try {
                        Map<String, Object> payload = Map.of(
                                "action", "ORDER_SUBMITTED",
                                "tableId", targetId.toString(),
                                "orderId", orderId.toString(),
                                "cart", clearedCart
                        );
                        template.convertAndSend("/topic/table/" + targetId + "/cart", payload);
                    } catch (Exception ex) {
                        log.warn("Lỗi broadcast ORDER_SUBMITTED tới bàn {}: {}", targetId, ex.getMessage());
                    }
                }
            }
        }
    }

    private void broadcastCart(UUID tableId, CartDtos.TableCartDto cart) {
        broadcastCartToTargets(resolveGroupTableIds(tableId), cart);
    }

    private void broadcastCartToTargets(Collection<UUID> targetTableIds, CartDtos.TableCartDto cart) {
        SimpMessagingTemplate template = messagingTemplateProvider != null ? messagingTemplateProvider.getIfAvailable() : null;
        if (template == null || targetTableIds == null) {
            return;
        }
        for (UUID targetId : targetTableIds) {
            try {
                template.convertAndSend("/topic/table/" + targetId + "/cart", cart);
            } catch (Exception ex) {
                log.warn("Lỗi broadcast cart tới bàn {}: {}", targetId, ex.getMessage());
            }
        }
    }

    /**
     * Ánh xạ tableId của bàn phụ đang gộp về masterTableId của nhóm bàn gộp để dùng chung 1 giỏ hàng nhóm.
     */
    private UUID resolveEffectiveCartTableId(UUID tableId) {
        if (tableId == null || orderTableRepositoryProvider == null) {
            return tableId;
        }
        OrderTableRepository orderTableRepo = orderTableRepositoryProvider.getIfAvailable();
        if (orderTableRepo == null) {
            return tableId;
        }
        Optional<OrderTableEntity> activeLinkOpt = orderTableRepo.findByTableIdAndIsActiveTrue(tableId);
        if (activeLinkOpt.isEmpty()) {
            return tableId;
        }
        OrderTableEntity activeLink = activeLinkOpt.get();
        if (Boolean.TRUE.equals(activeLink.getIsPrimary()) || activeLink.getOrderId() == null) {
            return tableId;
        }
        return orderTableRepo.findByOrderIdAndIsActiveTrue(activeLink.getOrderId())
                .stream()
                .filter(ot -> Boolean.TRUE.equals(ot.getIsPrimary()) && ot.getTableId() != null)
                .map(OrderTableEntity::getTableId)
                .findFirst()
                .orElse(tableId);
    }

    /**
     * Trả về tất cả tableId thuộc cùng nhóm bàn gộp active (luôn bao gồm chính tableId truyền vào).
     */
    private Set<UUID> resolveGroupTableIds(UUID tableId) {
        Set<UUID> targets = new LinkedHashSet<>();
        if (tableId == null) {
            return targets;
        }
        targets.add(tableId);
        if (orderTableRepositoryProvider == null) {
            return targets;
        }
        OrderTableRepository orderTableRepo = orderTableRepositoryProvider.getIfAvailable();
        if (orderTableRepo == null) {
            return targets;
        }
        Optional<OrderTableEntity> activeLinkOpt = orderTableRepo.findByTableIdAndIsActiveTrue(tableId);
        if (activeLinkOpt.isEmpty() || activeLinkOpt.get().getOrderId() == null) {
            return targets;
        }
        for (OrderTableEntity link : orderTableRepo.findByOrderIdAndIsActiveTrue(activeLinkOpt.get().getOrderId())) {
            if (link.getTableId() != null) {
                targets.add(link.getTableId());
            }
        }
        return targets;
    }
}
