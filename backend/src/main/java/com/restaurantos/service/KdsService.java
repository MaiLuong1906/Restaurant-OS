package com.restaurantos.service;

import com.restaurantos.dto.KdsItemDto;
import com.restaurantos.dto.KdsTicketDto;
import com.restaurantos.dto.OrderChangeAlertDto;
import com.restaurantos.dto.CompleteBatchRequest;
import com.restaurantos.dto.CompleteTicketRequest;
import com.restaurantos.dto.TableOrderRealtimeEvent;
import com.restaurantos.dto.UpdateItemStatusRequest;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.OrderItemVoidEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderItemVoidRepository;
import com.restaurantos.repository.OrderRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Slf4j
@Transactional(readOnly = true)
public class KdsService {

    public static final String KDS_ORDERS_TOPIC = "/topic/kds/orders";

    public record KdsOrderEvent(String action, KdsOrderEventData data) {}

    public record KdsOrderEventData(UUID id, String status) {}

    private record ItemStatusTransition(
            UUID itemId,
            String status,
            UUID tableId,
            UUID orderId,
            String orderCode,
            Long updatedOrderTotal,
            Instant timestamp
    ) {}

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderItemVoidRepository orderItemVoidRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final BomStockDeductionService bomStockDeductionService;

    public KdsService(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            OrderItemVoidRepository orderItemVoidRepository,
            SimpMessagingTemplate messagingTemplate) {
        this(orderRepository, orderItemRepository, orderItemVoidRepository, messagingTemplate, null);
    }

    @Autowired
    public KdsService(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            OrderItemVoidRepository orderItemVoidRepository,
            SimpMessagingTemplate messagingTemplate,
            BomStockDeductionService bomStockDeductionService) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.orderItemVoidRepository = orderItemVoidRepository;
        this.messagingTemplate = messagingTemplate;
        this.bomStockDeductionService = bomStockDeductionService;
    }

    /**
     * K1: Lấy danh sách ticket còn việc hiển thị trên KDS.
     * Thứ tự trả về tuân thủ nguyên bản JPQL orderRepository.findActiveOrdersByPriority()
     * (Dị ứng -> Quá/Sắp SLA -> Thời gian nhận).
     */
    public List<KdsTicketDto> getTickets() {
        List<OrderEntity> activeOrders = orderRepository.findActiveOrdersByPriority();
        if (activeOrders.isEmpty()) {
            return Collections.emptyList();
        }

        List<UUID> orderIds = activeOrders.stream()
                .map(OrderEntity::getId)
                .toList();

        List<OrderItemEntity> allItems = orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(orderIds);
        Map<UUID, List<OrderItemEntity>> itemsByOrderId = allItems.stream()
                .collect(Collectors.groupingBy(OrderItemEntity::getOrderId));

        return activeOrders.stream()
                .map(order -> mapToTicketDto(order, itemsByOrderId.getOrDefault(order.getId(), Collections.emptyList())))
                .toList();
    }

    /**
     * K2: Lấy chi tiết ticket theo ID đơn hàng (orders.id).
     */
    public Optional<KdsTicketDto> getTicketById(UUID ticketId) {
        return orderRepository.findById(ticketId)
                .map(order -> {
                    List<OrderItemEntity> items = orderItemRepository.findByOrderIdOrderByCreatedAtAsc(order.getId());
                    return mapToTicketDto(order, items);
                });
    }

    /**
     * K6: Lấy danh sách các món đang active (WAITING hoặc READY).
     */
    public List<KdsItemDto> getActiveItems() {
        return orderItemRepository.findActiveItems().stream()
                .map(this::mapToItemDto)
                .toList();
    }

    /**
     * K3: Hoàn tất ticket (chuyển toàn bộ món WAITING sang READY).
     * Idempotent: nếu ticket đã READY hết hoặc không có món WAITING thì trả lại ticket hiện tại, không lỗi.
     */
    @Transactional
    public Optional<KdsTicketDto> completeTicket(UUID ticketId, CompleteTicketRequest request) {
        return orderRepository.findById(ticketId)
                .map(order -> {
                    List<OrderItemEntity> items = orderItemRepository.findByOrderIdOrderByCreatedAtAsc(order.getId());
                    boolean hasWaiting = false;
                    List<ItemStatusTransition> transitions = new ArrayList<>();
                    Instant now = Instant.now();
                    UUID tableId = order.getTableId();
                    String orderCode = order.getOrderCode();

                    List<OrderItemEntity> transitionedItems = new ArrayList<>();
                    for (OrderItemEntity item : items) {
                        if ("WAITING".equalsIgnoreCase(item.getStatus())) {
                            item.setStatus("READY");
                            item.setUpdatedAt(now);
                            hasWaiting = true;
                            transitionedItems.add(item);
                            transitions.add(new ItemStatusTransition(
                                    item.getId(), "READY", tableId, order.getId(), orderCode, null, now));
                        }
                    }

                    if (hasWaiting) {
                        orderItemRepository.saveAll(items);
                        if (bomStockDeductionService != null) {
                            bomStockDeductionService.deductForOrderItems(transitionedItems);
                        }
                        publishTransitionsAfterCommit(transitions);
                    }

                    return mapToTicketDto(order, items);
                });
    }

    /**
     * K4: Cập nhật trạng thái từng món trong ticket.
     * Chỉ cho phép: WAITING -> READY, WAITING -> REJECTED, READY -> REJECTED.
     * Bếp không được set SERVED (trả 409).
     * Yêu cầu reason 5-200 ký tự khi REJECTED (trả 400 nếu vi phạm).
     * Idempotent: nếu món đã ở trạng thái đích thì trả lại món hiện tại, không update lại.
     */
    @Transactional
    public Optional<KdsItemDto> updateItemStatus(UUID itemId, UpdateItemStatusRequest request) {
        OrderItemEntity item = orderItemRepository.findById(itemId).orElse(null);
        if (item == null) {
            return Optional.empty();
        }

        String targetStatus = request.status() != null ? request.status().trim().toUpperCase() : "";
        String currentStatus = item.getStatus() != null ? item.getStatus().trim().toUpperCase() : "";

        // 1. Kiểm tra trạng thái đích hợp lệ
        if (!"READY".equals(targetStatus) && !"REJECTED".equals(targetStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Chỉ cho phép cập nhật sang trạng thái READY hoặc REJECTED");
        }

        // 2. Idempotent check: nếu món đã ở trạng thái đích thì trả lại nguyên trạng
        if (targetStatus.equals(currentStatus)) {
            return Optional.of(mapToItemDto(item));
        }

        // 3. Kiểm tra chuyển trạng thái hợp lệ
        boolean validTransition = ("WAITING".equals(currentStatus) && ("READY".equals(targetStatus) || "REJECTED".equals(targetStatus)))
                || ("READY".equals(currentStatus) && "REJECTED".equals(targetStatus));

        if (!validTransition) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể chuyển trạng thái từ " + currentStatus + " sang " + targetStatus);
        }

        // 4. Validate reason khi REJECTED (5 - 200 ký tự)
        if ("REJECTED".equals(targetStatus)) {
            String reason = request.reason();
            if (reason == null || reason.trim().length() < 5 || reason.trim().length() > 200) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lý do từ chối là bắt buộc và phải từ 5 đến 200 ký tự khi chuyển sang REJECTED");
            }
            // TODO: UC19 - Hiện schema order_items chưa có cột lưu lý do từ chối (reason). Cần thêm cột + migration ở backlog sau.
        }

        Instant now = Instant.now();
        item.setStatus(targetStatus);
        item.setUpdatedAt(now);
        OrderItemEntity saved = orderItemRepository.save(item);

        if ("READY".equals(targetStatus) && bomStockDeductionService != null) {
            bomStockDeductionService.deductForOrderItems(List.of(saved));
        }

        OrderEntity order = resolveOrderForItem(saved);
        Long updatedOrderTotal = null;
        if ("REJECTED".equals(targetStatus) && order != null) {
            List<OrderItemEntity> orderItems = orderItemRepository.findByOrderIdOrderByCreatedAtAsc(order.getId());
            long recalculatedTotal = orderItems.stream()
                    .filter(i -> !saved.getId().equals(i.getId()) && !"REJECTED".equalsIgnoreCase(i.getStatus()))
                    .mapToLong(i -> (i.getUnitPrice() != null ? i.getUnitPrice() : 0L)
                            * (i.getQuantity() != null ? i.getQuantity() : 0))
                    .sum();
            order.setTotalAmount(recalculatedTotal);
            order.setUpdatedAt(now);
            orderRepository.save(order);
            updatedOrderTotal = recalculatedTotal;
        }

        UUID tableId = order != null ? order.getTableId() : null;
        UUID orderId = order != null ? order.getId() : saved.getOrderId();
        String orderCode = order != null ? order.getOrderCode() : null;

        publishTransitionsAfterCommit(List.of(
                new ItemStatusTransition(saved.getId(), targetStatus, tableId, orderId, orderCode, updatedOrderTotal, now)
        ));

        return Optional.of(mapToItemDto(saved));
    }

    /**
     * K5: Hoàn tất mẻ nấu (chuyển danh sách món WAITING sang READY trong 1 transaction).
     * - Dedupe itemIds âm thầm.
     * - Thiếu bất kỳ itemId nào -> Optional.empty() (404).
     * - Có món ở trạng thái REJECTED hoặc SERVED -> 409 CONFLICT (all-or-nothing, không đổi gì).
     * - Món đã READY -> bỏ qua (idempotent).
     * - Trả về danh sách ticket DISTINCT chứa các món trong itemIds sau khi cập nhật.
     */
    @Transactional
    public Optional<List<KdsTicketDto>> completeBatch(CompleteBatchRequest request) {
        if (request == null || request.itemIds() == null || request.itemIds().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách món không được để trống");
        }

        List<UUID> distinctItemIds = request.itemIds().stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        if (distinctItemIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách món không được để trống");
        }

        List<OrderItemEntity> foundItems = orderItemRepository.findAllById(distinctItemIds);
        if (foundItems.size() != distinctItemIds.size()) {
            return Optional.empty();
        }

        for (OrderItemEntity item : foundItems) {
            String currentStatus = item.getStatus() != null ? item.getStatus().trim().toUpperCase() : "";
            if ("REJECTED".equals(currentStatus) || "SERVED".equals(currentStatus)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Không thể hoàn tất mẻ vì có món đã ở trạng thái " + currentStatus
                );
            }
            if (!"WAITING".equals(currentStatus) && !"READY".equals(currentStatus)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Không thể hoàn tất mẻ vì có món ở trạng thái không hợp lệ: " + currentStatus
                );
            }
        }

        boolean hasWaiting = false;
        List<OrderItemEntity> transitionedItems = new ArrayList<>();
        Instant now = Instant.now();
        for (OrderItemEntity item : foundItems) {
            if ("WAITING".equalsIgnoreCase(item.getStatus())) {
                item.setStatus("READY");
                item.setUpdatedAt(now);
                hasWaiting = true;
                transitionedItems.add(item);
            }
        }

        if (hasWaiting) {
            orderItemRepository.saveAll(foundItems);
            if (bomStockDeductionService != null) {
                bomStockDeductionService.deductForOrderItems(transitionedItems);
            }
        }

        List<UUID> distinctOrderIds = foundItems.stream()
                .map(OrderItemEntity::getOrderId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        Map<UUID, OrderEntity> ordersById = orderRepository.findAllById(distinctOrderIds).stream()
                .collect(java.util.stream.Collectors.toMap(OrderEntity::getId, java.util.function.Function.identity()));
        Map<UUID, List<OrderItemEntity>> itemsByOrderId = orderItemRepository
                .findByOrderIdInOrderByCreatedAtAsc(distinctOrderIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(OrderItemEntity::getOrderId));

        if (!transitionedItems.isEmpty()) {
            List<ItemStatusTransition> transitions = transitionedItems.stream()
                    .map(item -> {
                        OrderEntity order = ordersById.get(item.getOrderId());
                        if (order == null) {
                            order = item.getOrder();
                        }
                        UUID tableId = order != null ? order.getTableId() : null;
                        UUID orderId = order != null ? order.getId() : item.getOrderId();
                        String orderCode = order != null ? order.getOrderCode() : null;
                        return new ItemStatusTransition(item.getId(), "READY", tableId, orderId, orderCode, null, now);
                    })
                    .toList();
            publishTransitionsAfterCommit(transitions);
        }

        List<KdsTicketDto> updatedTickets = distinctOrderIds.stream()
                .map(ordersById::get)
                .filter(Objects::nonNull)
                .map(order -> mapToTicketDto(
                        order,
                        itemsByOrderId.getOrDefault(order.getId(), List.of())
                ))
                .toList();

        return Optional.of(updatedTickets);
    }

    private OrderEntity resolveOrderForItem(OrderItemEntity item) {
        if (item.getOrder() != null) {
            return item.getOrder();
        }
        if (item.getOrderId() != null) {
            return orderRepository.findById(item.getOrderId()).orElse(null);
        }
        return null;
    }

    private void publishTransitionsAfterCommit(List<ItemStatusTransition> transitions) {
        if (transitions == null || transitions.isEmpty()) {
            return;
        }
        Runnable sendAction = () -> {
            for (ItemStatusTransition t : transitions) {
                KdsOrderEvent kdsEvent = new KdsOrderEvent(
                        "UPDATE_STATUS",
                        new KdsOrderEventData(t.itemId(), t.status())
                );
                try {
                    messagingTemplate.convertAndSend(KDS_ORDERS_TOPIC, kdsEvent);
                } catch (Exception ex) {
                    log.warn("Failed to publish STOMP UPDATE_STATUS event for item {}: {}",
                            t.itemId(), ex.getMessage());
                }

                if (t.tableId() != null) {
                    TableOrderRealtimeEvent customerEvent = TableOrderRealtimeEvent.itemStatusUpdated(
                            t.tableId(),
                            t.orderId(),
                            t.orderCode(),
                            t.itemId(),
                            t.status(),
                            t.updatedOrderTotal(),
                            t.timestamp()
                    );
                    try {
                        messagingTemplate.convertAndSend(
                                TableOrderRealtimeEvent.topicForTable(t.tableId()),
                                customerEvent
                        );
                    } catch (Exception ex) {
                        log.warn("Failed to publish customer STOMP ORDER_ITEM_STATUS_UPDATED for table {} item {}: {}",
                                t.tableId(), t.itemId(), ex.getMessage());
                    }
                }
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

    private KdsTicketDto mapToTicketDto(OrderEntity order, List<OrderItemEntity> itemEntities) {
        List<KdsItemDto> items = itemEntities.stream()
                .map(this::mapToItemDto)
                .toList();

        String status = deriveTicketStatus(itemEntities);
        Instant slaDeadline = calculateTicketSlaDeadline(order, itemEntities);
        String tableNo = order.getTable() != null ? order.getTable().getTableNumber() : "Mang về / Chưa xếp bàn";

        return new KdsTicketDto(
                order.getId(),
                tableNo,
                order.getTableId(),
                status,
                slaDeadline,
                order.getCreatedAt(),
                items,
                order.getCustomerNotes()
        );
    }

    private KdsItemDto mapToItemDto(OrderItemEntity entity) {
        String dishName = entity.getDishNameSnapshot();
        if (dishName == null || dishName.isBlank()) {
            var dish = entity.getDish();
            dishName = dish != null ? dish.getName() : "Món ăn";
        }
        return new KdsItemDto(
                entity.getId(),
                entity.getDishId(),
                dishName,
                entity.getQuantity(),
                entity.getNotes(),
                entity.getAllergyNote(),
                entity.getStatus(),
                entity.getSlaDeadline(),
                entity.getIsExpedited(),
                entity.getNudgeCount() != null ? entity.getNudgeCount() : 0,
                entity.getLastNudgedAt()
        );
    }

    /**
     * Quy tắc suy diễn trạng thái ticket từ danh sách món con:
     * - Có ít nhất 1 món WAITING -> WAITING
     * - Không có WAITING, có ít nhất 1 món READY -> READY
     * - Không có WAITING/READY, có ít nhất 1 món REJECTED -> REJECTED
     * - Tất cả món SERVED (hoặc rỗng) -> SERVED
     */
    private String deriveTicketStatus(List<OrderItemEntity> items) {
        if (items.stream().anyMatch(i -> "WAITING".equalsIgnoreCase(i.getStatus()))) {
            return "WAITING";
        }
        if (items.stream().anyMatch(i -> "READY".equalsIgnoreCase(i.getStatus()))) {
            return "READY";
        }
        if (items.stream().anyMatch(i -> "REJECTED".equalsIgnoreCase(i.getStatus()))) {
            return "REJECTED";
        }
        return "SERVED";
    }

    /**
     * Tính SLA Deadline của ticket:
     * MIN(slaDeadline) của các món WAITING hoặc READY.
     * Nếu không có hoặc null, fallback = order.getCreatedAt() + 15 phút.
     */
    private Instant calculateTicketSlaDeadline(OrderEntity order, List<OrderItemEntity> items) {
        Instant minActiveSla = items.stream()
                .filter(i -> "WAITING".equalsIgnoreCase(i.getStatus()) || "READY".equalsIgnoreCase(i.getStatus()))
                .map(OrderItemEntity::getSlaDeadline)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(null);

        if (minActiveSla != null) {
            return minActiveSla;
        }

        Instant baseTime = order.getCreatedAt() != null ? order.getCreatedAt() : Instant.now();
        return baseTime.plus(Duration.ofMinutes(15));
    }

    /**
     * A6: Lấy danh sách cảnh báo hủy/sửa đơn trong ngày hôm nay (Asia/Ho_Chi_Minh) chờ bếp xác nhận từ bảng order_item_voids.
     */
    public List<OrderChangeAlertDto> getPendingOrderChanges() {
        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        Instant startOfDay = LocalDate.now(zone).atStartOfDay(zone).toInstant();
        return orderItemVoidRepository.findTodayAlertsWithOrderDetails(startOfDay).stream()
                .filter(v -> v.getAcknowledgedAt() == null)
                .map(this::toOrderChangeAlertDto)
                .collect(Collectors.toList());
    }

    /**
     * A6: Bếp xác nhận cảnh báo -> ghi acknowledged_at + acknowledged_by vào DB (idempotent).
     */
    @Transactional
    public Optional<OrderChangeAlertDto> acknowledgeOrderChange(UUID alertId) {
        return orderItemVoidRepository.findByIdWithDetails(alertId)
                .map(v -> {
                    if (v.getAcknowledgedAt() == null) {
                        v.setAcknowledgedAt(Instant.now());
                        v.setAcknowledgedBy(resolveCurrentUserId());
                        orderItemVoidRepository.save(v);
                    }
                    return toOrderChangeAlertDto(v);
                });
    }

    /**
     * A6: Bếp hoãn cảnh báo -> giữ nguyên trong danh sách chờ.
     */
    public Optional<OrderChangeAlertDto> deferOrderChange(UUID alertId) {
        return orderItemVoidRepository.findByIdWithDetails(alertId)
                .map(this::toOrderChangeAlertDto);
    }

    private UUID resolveCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserEntity currentUser) {
            return currentUser.getId();
        }
        return null;
    }

    private OrderChangeAlertDto toOrderChangeAlertDto(OrderItemVoidEntity v) {
        OrderItemEntity item = v.getOrderItem();
        OrderEntity order = item != null ? item.getOrder() : null;
        String tableNo = "Bàn";
        if (order != null) {
            if (order.getTable() != null && order.getTable().getTableNumber() != null) {
                tableNo = order.getTable().getTableNumber();
            } else if (order.getOrderCode() != null) {
                tableNo = order.getOrderCode();
            }
        }
        return OrderChangeAlertDto.builder()
                .id(v.getId())
                .ticketId(order != null ? order.getId() : null)
                .itemId(v.getOrderItemId())
                .dishName(item != null ? item.getDishNameSnapshot() : "Món ăn")
                .tableNo(tableNo)
                .quantity(v.getQuantityVoided())
                .variant("CANCEL_ITEM")
                .reason(v.getReason())
                .acknowledged(v.getAcknowledgedAt() != null)
                .acknowledgedAt(v.getAcknowledgedAt())
                .createdAt(v.getApprovedAt())
                .build();
    }
}
