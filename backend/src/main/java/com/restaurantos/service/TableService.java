package com.restaurantos.service;

import com.restaurantos.dto.OrderDtos;
import com.restaurantos.entity.DiningZoneEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.OrderTableEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.repository.DiningZoneRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.OrderTableRepository;
import com.restaurantos.repository.TableRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
@Slf4j
public class TableService {

    public static final String POS_TABLES_TOPIC = "/topic/pos/tables";

    private static final List<String> ACTIVE_ORDER_STATUSES = List.of("PLACED", "CONFIRMED", "SERVED");
    private static final Set<String> ALLOWED_TABLE_STATUSES =
            Set.of("VACANT", "RESERVED", "SERVING", "BILLING", "CLEANING");

    private final TableRepository tableRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final ObjectProvider<OrderTableRepository> orderTableRepositoryProvider;
    private final ObjectProvider<DiningZoneRepository> diningZoneRepositoryProvider;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    /**
     * Lấy danh sách tất cả bàn trong nhà hàng kèm thông tin phân khu (zoneName), đơn đang mở (currentOrderId)
     * và trạng thái nhóm bàn đang gộp (mergedIntoTableId, mergedMemberTables).
     * Tối ưu gom active orders, zones và order_tables để tránh N+1 query.
     */
    @Transactional(readOnly = true)
    public List<OrderDtos.TableResponse> getAllTables() {
        List<TableEntity> tables = tableRepository.findAll();
        List<OrderEntity> activeOrders = orderRepository.findByStatusIn(ACTIVE_ORDER_STATUSES);

        DiningZoneRepository zoneRepo = diningZoneRepositoryProvider != null
                ? diningZoneRepositoryProvider.getIfAvailable()
                : null;
        Map<UUID, String> zoneNameById = zoneRepo != null
                ? zoneRepo.findAll().stream()
                        .collect(Collectors.toMap(DiningZoneEntity::getId, DiningZoneEntity::getName, (a, b) -> a))
                : Collections.emptyMap();

        // Map tableId -> active OrderEntity (lấy order đầu tiên nếu có)
        Map<UUID, OrderEntity> tableOrderMap = activeOrders.stream()
                .filter(o -> o.getTableId() != null)
                .collect(Collectors.toMap(
                        OrderEntity::getTableId,
                        o -> o,
                        (existing, replacement) -> existing
                ));

        Map<UUID, TableEntity> tableById = tables.stream()
                .filter(t -> t.getId() != null)
                .collect(Collectors.toMap(TableEntity::getId, t -> t, (a, b) -> a));

        // Tải toàn bộ liên kết gộp bàn đang active từ order_tables (nếu có)
        OrderTableRepository orderTableRepo = orderTableRepositoryProvider != null
                ? orderTableRepositoryProvider.getIfAvailable()
                : null;
        List<OrderTableEntity> activeOrderTables = orderTableRepo != null
                ? orderTableRepo.findByIsActiveTrue()
                : Collections.emptyList();

        // Nhóm các OrderTableEntity theo orderId
        Map<UUID, List<OrderTableEntity>> groupByOrderId = activeOrderTables.stream()
                .filter(ot -> ot.getOrderId() != null && ot.getTableId() != null)
                .collect(Collectors.groupingBy(OrderTableEntity::getOrderId));

        Map<UUID, UUID> mergedIntoTableIdByMember = new HashMap<>();
        Map<UUID, String> mergedIntoTableNumberByMember = new HashMap<>();
        Map<UUID, List<OrderDtos.MergedMemberTableInfo>> memberTablesByMaster = new HashMap<>();

        for (Map.Entry<UUID, List<OrderTableEntity>> entry : groupByOrderId.entrySet()) {
            List<OrderTableEntity> links = entry.getValue();
            if (links.size() < 2) {
                continue;
            }
            OrderTableEntity primaryLink = links.stream()
                    .filter(ot -> Boolean.TRUE.equals(ot.getIsPrimary()))
                    .findFirst()
                    .orElse(links.get(0));
            TableEntity masterTable = tableById.get(primaryLink.getTableId());
            if (masterTable == null) {
                continue;
            }

            List<OrderDtos.MergedMemberTableInfo> members = new ArrayList<>();
            for (OrderTableEntity link : links) {
                if (link.getTableId().equals(masterTable.getId())) {
                    continue;
                }
                TableEntity memberTable = tableById.get(link.getTableId());
                if (memberTable == null) {
                    continue;
                }
                mergedIntoTableIdByMember.put(memberTable.getId(), masterTable.getId());
                mergedIntoTableNumberByMember.put(memberTable.getId(), masterTable.getTableNumber());

                OrderEntity memberOwnOrder = tableOrderMap.get(memberTable.getId());
                String origStatus = memberOwnOrder != null ? "SERVING" : "VACANT";
                members.add(new OrderDtos.MergedMemberTableInfo(
                        memberTable.getId(),
                        memberTable.getTableNumber(),
                        memberTable.getCapacity(),
                        origStatus
                ));
            }
            if (!members.isEmpty()) {
                memberTablesByMaster.put(masterTable.getId(), members);
            }
        }

        return tables.stream()
                .map(t -> {
                    OrderEntity order = tableOrderMap.get(t.getId());
                    UUID currentOrderId = order != null ? order.getId() : null;
                    Instant occupiedAt = order != null && order.getOpenedAt() != null
                            ? order.getOpenedAt()
                            : t.getOccupiedAt();
                    String zoneName = t.getZoneId() != null ? zoneNameById.get(t.getZoneId()) : null;
                    return toTableResponse(
                            t,
                            currentOrderId,
                            zoneName,
                            occupiedAt,
                            mergedIntoTableIdByMember.get(t.getId()),
                            mergedIntoTableNumberByMember.get(t.getId()),
                            memberTablesByMaster.get(t.getId())
                    );
                })
                .toList();
    }

    /**
     * Lấy thông tin chi tiết một bàn theo UUID.
     */
    @Transactional(readOnly = true)
    public Optional<OrderDtos.TableResponse> getTableById(UUID id) {
        return tableRepository.findById(id).map(t -> {
            OrderEntity activeOrder = orderRepository.findByTableIdAndStatusIn(t.getId(), ACTIVE_ORDER_STATUSES)
                    .stream()
                    .findFirst()
                    .orElse(null);
            UUID currentOrderId = activeOrder != null ? activeOrder.getId() : null;
            Instant occupiedAt = activeOrder != null && activeOrder.getOpenedAt() != null
                    ? activeOrder.getOpenedAt()
                    : t.getOccupiedAt();
            String zoneName = resolveZoneName(t.getZoneId());
            return toTableResponse(t, currentOrderId, zoneName, occupiedAt);
        });
    }

    /**
     * Cập nhật trạng thái bàn với kiểm tra nghiệp vụ và chống race condition.
     * - Chặn chuyển về VACANT/CLEANING khi bàn vẫn còn đơn đang hoạt động hoặc còn món WAITING/READY chưa phục vụ.
     * - Chặn chuyển sang BILLING khi bàn đang VACANT hoặc CLEANING.
     * - Phát sự kiện STOMP /topic/pos/tables sau khi transaction commit thành công.
     */
    @Transactional
    public OrderDtos.TableResponse updateTableStatus(UUID tableId, String rawTargetStatus) {
        if (rawTargetStatus == null || rawTargetStatus.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trạng thái bàn không được để trống.");
        }
        String targetStatus = rawTargetStatus.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_TABLE_STATUSES.contains(targetStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Trạng thái bàn không hợp lệ: " + rawTargetStatus);
        }

        TableEntity table = tableRepository.findById(tableId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy bàn: " + tableId));

        String currentStatus = table.getStatus() != null ? table.getStatus().toUpperCase(Locale.ROOT) : "VACANT";
        List<OrderEntity> activeOrders = orderRepository.findByTableIdAndStatusIn(tableId, ACTIVE_ORDER_STATUSES);
        OrderEntity firstActiveOrder = activeOrders.stream().findFirst().orElse(null);
        UUID currentOrderId = firstActiveOrder != null ? firstActiveOrder.getId() : null;
        String zoneName = resolveZoneName(table.getZoneId());

        if (currentStatus.equals(targetStatus)) {
            Instant occupiedAt = firstActiveOrder != null && firstActiveOrder.getOpenedAt() != null
                    ? firstActiveOrder.getOpenedAt()
                    : table.getOccupiedAt();
            return toTableResponse(table, currentOrderId, zoneName, occupiedAt);
        }

        // Chặn xung đột với luồng Đặt bàn (ReservationService)
        if ("RESERVED".equals(targetStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Không thể đặt cứng trạng thái RESERVED qua API này; vui lòng sử dụng luồng Đặt bàn (Reservation).");
        }
        if ("RESERVED".equals(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Bàn đang ở trạng thái đặt trước (RESERVED); vui lòng check-in hoặc hủy đặt bàn qua luồng Đặt bàn.");
        }

        // Khi còn đơn đang hoạt động: chỉ cho phép chuyển đổi giữa SERVING <-> BILLING
        if (!activeOrders.isEmpty()) {
            boolean allowedWhileActive =
                    ("SERVING".equals(currentStatus) && "BILLING".equals(targetStatus))
                            || ("BILLING".equals(currentStatus) && "SERVING".equals(targetStatus));
            if (!allowedWhileActive) {
                List<UUID> orderIds = activeOrders.stream().map(OrderEntity::getId).toList();
                List<OrderItemEntity> items = orderItemRepository != null
                        ? orderItemRepository.findByOrderIdIn(orderIds)
                        : Collections.emptyList();
                boolean hasUnservedItems = items.stream()
                        .anyMatch(i -> "WAITING".equalsIgnoreCase(i.getStatus())
                                || "READY".equalsIgnoreCase(i.getStatus()));
                if (hasUnservedItems) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Không thể chuyển bàn sang " + targetStatus + " khi vẫn còn món đang chờ bếp hoặc chưa phục vụ.");
                }
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Không thể chuyển bàn sang " + targetStatus + " khi vẫn còn đơn hàng đang hoạt động chưa thanh toán.");
            }
        }

        if ("BILLING".equals(targetStatus) && !"SERVING".equals(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Chỉ có thể chuyển sang Chờ thanh toán (BILLING) khi bàn đang phục vụ (SERVING).");
        }

        if ("SERVING".equals(targetStatus) && "CLEANING".equals(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Bàn đang dọn dẹp (CLEANING), vui lòng chuyển sang Bàn trống (VACANT) trước khi mở phục vụ.");
        }

        Instant now = Instant.now();
        Instant nextOccupiedAt = switch (targetStatus) {
            case "SERVING" -> table.getOccupiedAt() != null ? table.getOccupiedAt() : now;
            case "VACANT", "CLEANING" -> null;
            default -> table.getOccupiedAt();
        };

        int updated = tableRepository.updateStatusIfMatches(tableId, currentStatus, targetStatus, nextOccupiedAt, now);
        if (updated == 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Trạng thái bàn đã bị thay đổi bởi thao tác khác. Vui lòng tải lại.");
        }

        table.setStatus(targetStatus);
        table.setOccupiedAt(nextOccupiedAt);
        table.setUpdatedAt(now);

        publishTableStatusEventAfterCommit(table, currentOrderId, now);

        Instant resolvedOccupiedAt = firstActiveOrder != null && firstActiveOrder.getOpenedAt() != null
                ? firstActiveOrder.getOpenedAt()
                : nextOccupiedAt;
        return toTableResponse(table, currentOrderId, zoneName, resolvedOccupiedAt);
    }

    /**
     * UC_CASH_03 (Tình huống A - Gộp Bàn):
     * Gộp 1 hoặc nhiều bàn thành viên (sourceTableIds) vào bàn chính (targetTableId).
     * - Bàn chính và toàn bộ các bàn thành viên giữ trạng thái SERVING ("Đang phục vụ").
     * - Ghi liên kết nhóm bàn vào bảng order_tables (bàn chính is_primary=true, các bàn phụ is_primary=false, is_active=true).
     * - Đơn hàng active của từng bàn phụ vẫn được giữ nguyên với tableId của bàn phụ để khi tách ra có thể khôi phục 100% nguyên trạng.
     */
    @Transactional
    public List<OrderDtos.TableResponse> mergeTables(OrderDtos.MergeTablesRequest request) {
        if (request == null || request.targetTableId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bàn chính (targetTableId) không được để trống.");
        }
        if (request.sourceTableIds() == null || request.sourceTableIds().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách bàn cần gộp (sourceTableIds) không được để trống.");
        }

        UUID targetTableId = request.targetTableId();
        Set<UUID> sourceIds = request.sourceTableIds().stream()
                .filter(Objects::nonNull)
                .filter(id -> !id.equals(targetTableId))
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (sourceIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Phải chọn ít nhất 1 bàn khác bàn chính để gộp.");
        }

        TableEntity targetTable = tableRepository.findById(targetTableId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy bàn chính: " + targetTableId));

        validateTableEligibleForMerge(targetTable);

        OrderTableRepository orderTableRepo = requireOrderTableRepository();

        // Kiểm tra bàn chính không phải là bàn thành viên đang bị gộp vào bàn khác
        Optional<OrderTableEntity> existingTargetLink = orderTableRepo.findByTableIdAndIsActiveTrue(targetTableId);
        if (existingTargetLink.isPresent()) {
            UUID targetOrderId = existingTargetLink.get().getOrderId();
            List<OrderTableEntity> targetGroupLinks = orderTableRepo.findByOrderIdAndIsActiveTrue(targetOrderId);
            if (!Boolean.TRUE.equals(existingTargetLink.get().getIsPrimary())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Bàn " + targetTable.getTableNumber() + " đang được gộp vào bàn khác, không thể chọn làm bàn chính.");
            }
            // Nếu bàn chính chỉ có 1 bản ghi đơn lẻ nhưng trỏ vào Order đã COMPLETED/CANCELLED -> tắt bản ghi cũ để tránh lệch với active order mới
            Optional<OrderEntity> linkedOrder = orderRepository.findById(targetOrderId);
            boolean isOrderStillActive = linkedOrder.isPresent()
                    && ACTIVE_ORDER_STATUSES.contains(linkedOrder.get().getStatus());
            if (!isOrderStillActive && targetGroupLinks.size() <= 1) {
                OrderTableEntity staleLink = existingTargetLink.get();
                staleLink.setIsActive(false);
                orderTableRepo.save(staleLink);
                existingTargetLink = Optional.empty();
            }
        }

        List<TableEntity> sourceTables = new ArrayList<>();
        for (UUID srcId : sourceIds) {
            TableEntity srcTable = tableRepository.findById(srcId)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Không tìm thấy bàn cần gộp: " + srcId));
            validateTableEligibleForMerge(srcTable);

            Optional<OrderTableEntity> existingSrcLink = orderTableRepo.findByTableIdAndIsActiveTrue(srcId);
            if (existingSrcLink.isPresent()) {
                // Nếu đã là bàn chính của một nhóm khác hoặc đang thuộc nhóm khác -> báo lỗi
                UUID linkedOrderId = existingSrcLink.get().getOrderId();
                UUID targetOrderId = existingTargetLink.map(OrderTableEntity::getOrderId).orElse(null);
                if (targetOrderId == null || !linkedOrderId.equals(targetOrderId)) {
                    List<OrderTableEntity> otherGroupLinks = orderTableRepo.findByOrderIdAndIsActiveTrue(linkedOrderId);
                    if (otherGroupLinks.size() > 1) {
                        throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Bàn " + srcTable.getTableNumber() + " đang nằm trong một nhóm bàn gộp khác.");
                    }
                    // Nếu chỉ có 1 bản ghi đơn lẻ từ backfill V3 của chính bàn phụ, tắt is_active của bản ghi đơn lẻ đó trước khi gộp vào nhóm mới
                    OrderTableEntity singleLink = existingSrcLink.get();
                    singleLink.setIsActive(false);
                    orderTableRepo.save(singleLink);
                }
            }
            sourceTables.add(srcTable);
        }

        Instant now = Instant.now();

        // Đảm bảo bàn chính có Order đang hoạt động để làm masterOrderId cho bảng order_tables
        String normalizedIdempotencyKey = request.idempotencyKey() != null && !request.idempotencyKey().isBlank()
                ? request.idempotencyKey().trim()
                : null;

        final Optional<OrderTableEntity> currentTargetLink = existingTargetLink;
        OrderEntity masterOrder = orderRepository.findByTableIdAndStatusIn(targetTableId, ACTIVE_ORDER_STATUSES)
                .stream()
                .findFirst()
                .orElseGet(() -> {
                    if (normalizedIdempotencyKey != null) {
                        Optional<OrderEntity> replayOrder = orderRepository.findByIdempotencyKey(normalizedIdempotencyKey);
                        if (replayOrder.isPresent()) {
                            return replayOrder.get();
                        }
                    }
                    OrderEntity created = OrderEntity.builder()
                            .id(UUID.randomUUID())
                            .tableId(targetTableId)
                            .status("PLACED")
                            .totalAmount(0L)
                            .orderCode("ORD-" + System.currentTimeMillis())
                            .idempotencyKey(normalizedIdempotencyKey)
                            .openedAt(now)
                            .createdAt(now)
                            .updatedAt(now)
                            .build();
                    return orderRepository.save(created);
                });

        // Nếu bàn chính trước đó đang giữ 1 bản ghi order_tables đơn lẻ trỏ sang orderId khác với masterOrder.getId() -> tắt bản ghi cũ trước khi upsert
        if (currentTargetLink.isPresent() && !currentTargetLink.get().getOrderId().equals(masterOrder.getId())) {
            OrderTableEntity oldPrimary = currentTargetLink.get();
            oldPrimary.setIsActive(false);
            orderTableRepo.save(oldPrimary);
        }

        // Cập nhật trạng thái bàn chính sang SERVING nếu đang VACANT
        if (!"SERVING".equalsIgnoreCase(targetTable.getStatus())) {
            targetTable.setStatus("SERVING");
            if (targetTable.getOccupiedAt() == null) {
                targetTable.setOccupiedAt(now);
            }
            targetTable.setUpdatedAt(now);
            tableRepository.save(targetTable);
        }

        // Lưu hoặc kích hoạt liên kết primary cho bàn chính trong order_tables
        upsertOrderTableLink(orderTableRepo, masterOrder.getId(), targetTableId, true, now);

        // Lưu liên kết member cho từng bàn phụ và chuyển trạng thái bàn phụ sang SERVING
        for (TableEntity srcTable : sourceTables) {
            if (!"SERVING".equalsIgnoreCase(srcTable.getStatus())) {
                srcTable.setStatus("SERVING");
                if (srcTable.getOccupiedAt() == null) {
                    srcTable.setOccupiedAt(now);
                }
                srcTable.setUpdatedAt(now);
                tableRepository.save(srcTable);
            }
            upsertOrderTableLink(orderTableRepo, masterOrder.getId(), srcTable.getId(), false, now);
        }

        publishMergeSplitEventAfterCommit("TABLES_MERGED", targetTable, sourceTables, now);
        return getAllTables();
    }

    /**
     * UC_CASH_03 (Tình huống A - Tách Bàn khỏi nhóm đã gộp):
     * Tách 1 hoặc nhiều bàn thành viên (memberTableIds) ra khỏi nhóm của bàn chính (masterTableId).
     * - Nếu bàn thành viên có đơn hàng active của riêng nó -> giữ trạng thái SERVING.
     * - Nếu bàn thành viên không có món/đơn riêng (chỉ ghép thêm ghế ngồi) -> trả trạng thái về VACANT (Bàn trống).
     */
    @Transactional
    public List<OrderDtos.TableResponse> splitMergedTables(OrderDtos.SplitMergedTablesRequest request) {
        if (request == null || request.masterTableId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bàn chính (masterTableId) không được để trống.");
        }
        if (request.memberTableIds() == null || request.memberTableIds().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách bàn cần tách (memberTableIds) không được để trống.");
        }

        OrderTableRepository orderTableRepo = requireOrderTableRepository();

        // Cho phép truyền ID của bàn chính hoặc ID của bất kỳ bàn thành viên nào trong nhóm
        OrderTableEntity referenceLink = orderTableRepo.findByTableIdAndIsActiveTrue(request.masterTableId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Bàn này hiện không nằm trong nhóm bàn gộp nào."));

        UUID groupOrderId = referenceLink.getOrderId();
        List<OrderTableEntity> groupLinks = orderTableRepo.findByOrderIdAndIsActiveTrue(groupOrderId);

        OrderTableEntity primaryLink = groupLinks.stream()
                .filter(ot -> Boolean.TRUE.equals(ot.getIsPrimary()))
                .findFirst()
                .orElse(referenceLink);

        TableEntity masterTable = tableRepository.findById(primaryLink.getTableId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy bàn chính của nhóm gộp."));

        Set<UUID> detachSet = request.memberTableIds().stream()
                .filter(Objects::nonNull)
                .filter(id -> !id.equals(masterTable.getId()))
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (detachSet.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không có bàn thành viên hợp lệ nào được chọn để tách.");
        }

        Instant now = Instant.now();
        List<TableEntity> detachedTables = new ArrayList<>();

        for (OrderTableEntity link : groupLinks) {
            if (!detachSet.contains(link.getTableId())) {
                continue;
            }
            link.setIsActive(false);
            orderTableRepo.save(link);

            tableRepository.findById(link.getTableId()).ifPresent(memberTable -> {
                List<OrderEntity> memberActiveOrders =
                        orderRepository.findByTableIdAndStatusIn(memberTable.getId(), ACTIVE_ORDER_STATUSES);
                boolean hasOwnItems = false;
                if (!memberActiveOrders.isEmpty() && orderItemRepository != null) {
                    List<UUID> ordIds = memberActiveOrders.stream().map(OrderEntity::getId).toList();
                    hasOwnItems = !orderItemRepository.findByOrderIdIn(ordIds).isEmpty();
                }

                if (hasOwnItems) {
                    memberTable.setStatus("SERVING");
                    // Khôi phục lại bản ghi order_tables đơn lẻ cho order riêng của bàn phụ nếu có
                    OrderEntity ownOrder = memberActiveOrders.get(0);
                    upsertOrderTableLink(orderTableRepo, ownOrder.getId(), memberTable.getId(), true, now);
                } else {
                    // Hủy các order rỗng (totalAmount == 0, không có món) nếu có trên bàn phụ
                    for (OrderEntity emptyOrd : memberActiveOrders) {
                        emptyOrd.setStatus("CANCELLED");
                        emptyOrd.setClosedAt(now);
                        emptyOrd.setUpdatedAt(now);
                        orderRepository.save(emptyOrd);
                    }
                    memberTable.setStatus("VACANT");
                    memberTable.setOccupiedAt(null);
                }
                memberTable.setUpdatedAt(now);
                tableRepository.save(memberTable);
                detachedTables.add(memberTable);
            });
        }

        // Kiểm tra sau khi tách xong, nếu bàn chính không còn bàn thành viên nào và bản thân bàn chính cũng không có món nào -> trả bàn chính về VACANT
        List<OrderTableEntity> remainingLinks = orderTableRepo.findByOrderIdAndIsActiveTrue(groupOrderId);
        if (remainingLinks.size() <= 1) {
            List<OrderEntity> masterOrders =
                    orderRepository.findByTableIdAndStatusIn(masterTable.getId(), ACTIVE_ORDER_STATUSES);
            boolean masterHasItems = false;
            if (!masterOrders.isEmpty() && orderItemRepository != null) {
                List<UUID> mOrdIds = masterOrders.stream().map(OrderEntity::getId).toList();
                masterHasItems = !orderItemRepository.findByOrderIdIn(mOrdIds).isEmpty();
            }
            if (!masterHasItems) {
                for (OrderTableEntity rem : remainingLinks) {
                    rem.setIsActive(false);
                    orderTableRepo.save(rem);
                }
                for (OrderEntity emptyMasterOrd : masterOrders) {
                    emptyMasterOrd.setStatus("CANCELLED");
                    emptyMasterOrd.setClosedAt(now);
                    emptyMasterOrd.setUpdatedAt(now);
                    orderRepository.save(emptyMasterOrd);
                }
                masterTable.setStatus("VACANT");
                masterTable.setOccupiedAt(null);
                masterTable.setUpdatedAt(now);
                tableRepository.save(masterTable);
            }
        }

        publishMergeSplitEventAfterCommit("TABLES_SPLIT", masterTable, detachedTables, now);
        return getAllTables();
    }

    private void validateTableEligibleForMerge(TableEntity table) {
        String st = table.getStatus() != null ? table.getStatus().toUpperCase(Locale.ROOT) : "VACANT";
        if ("BILLING".equals(st) || "CLEANING".equals(st) || "RESERVED".equals(st)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Bàn " + table.getTableNumber() + " đang ở trạng thái " + st + ", không thể thực hiện gộp bàn.");
        }
    }

    private OrderTableRepository requireOrderTableRepository() {
        OrderTableRepository repo = orderTableRepositoryProvider != null
                ? orderTableRepositoryProvider.getIfAvailable()
                : null;
        if (repo == null) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "OrderTableRepository chưa được khởi tạo.");
        }
        return repo;
    }

    private void upsertOrderTableLink(
            OrderTableRepository repo,
            UUID orderId,
            UUID tableId,
            boolean isPrimary,
            Instant now
    ) {
        Optional<OrderTableEntity> existingPair = repo.findByOrderIdAndTableId(orderId, tableId);
        if (existingPair.isPresent()) {
            OrderTableEntity entity = existingPair.get();
            entity.setIsPrimary(isPrimary);
            entity.setIsActive(true);
            entity.setMergedAt(now);
            repo.save(entity);
        } else {
            OrderTableEntity created = OrderTableEntity.builder()
                    .id(UUID.randomUUID())
                    .orderId(orderId)
                    .tableId(tableId)
                    .isPrimary(isPrimary)
                    .isActive(true)
                    .mergedAt(now)
                    .build();
            repo.save(created);
        }
    }

    private void publishMergeSplitEventAfterCommit(
            String eventType,
            TableEntity masterTable,
            List<TableEntity> affectedTables,
            Instant timestamp
    ) {
        SimpMessagingTemplate template = messagingTemplateProvider != null
                ? messagingTemplateProvider.getIfAvailable()
                : null;
        if (template == null) {
            return;
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", eventType);
        payload.put("type", eventType);
        payload.put("tableId", masterTable.getId());
        payload.put("tableNumber", masterTable.getTableNumber());
        payload.put("tableStatus", masterTable.getStatus());
        payload.put("affectedTableIds", affectedTables.stream().map(TableEntity::getId).toList());
        payload.put("timestamp", timestamp);

        Runnable sendAction = () -> {
            try {
                template.convertAndSend(POS_TABLES_TOPIC, payload);
            } catch (Exception ex) {
                log.warn("Không thể gửi STOMP event {} cho bàn {}: {}", eventType, masterTable.getId(), ex.getMessage());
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

    private String resolveZoneName(UUID zoneId) {
        if (zoneId == null || diningZoneRepositoryProvider == null) {
            return null;
        }
        DiningZoneRepository zoneRepo = diningZoneRepositoryProvider.getIfAvailable();
        if (zoneRepo == null) {
            return null;
        }
        return zoneRepo.findById(zoneId).map(DiningZoneEntity::getName).orElse(null);
    }

    private void publishTableStatusEventAfterCommit(TableEntity table, UUID currentOrderId, Instant timestamp) {
        SimpMessagingTemplate template = messagingTemplateProvider != null
                ? messagingTemplateProvider.getIfAvailable()
                : null;
        if (template == null) {
            return;
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", "TABLE_STATUS_UPDATED");
        payload.put("type", "TABLE_STATUS_CHANGED");
        payload.put("tableId", table.getId());
        payload.put("tableNumber", table.getTableNumber());
        payload.put("status", table.getStatus());
        payload.put("tableStatus", table.getStatus());
        payload.put("currentOrderId", currentOrderId);
        payload.put("timestamp", timestamp);

        Runnable sendAction = () -> {
            try {
                template.convertAndSend(POS_TABLES_TOPIC, payload);
            } catch (Exception ex) {
                log.warn("Không thể gửi STOMP event TABLE_STATUS_UPDATED cho bàn {}: {}", table.getId(), ex.getMessage());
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

    private OrderDtos.TableResponse toTableResponse(
            TableEntity t,
            UUID currentOrderId,
            String zoneName,
            Instant occupiedAt
    ) {
        return toTableResponse(t, currentOrderId, zoneName, occupiedAt, null, null, null);
    }

    private OrderDtos.TableResponse toTableResponse(
            TableEntity t,
            UUID currentOrderId,
            String zoneName,
            Instant occupiedAt,
            UUID mergedIntoTableId,
            String mergedIntoTableNumber,
            List<OrderDtos.MergedMemberTableInfo> mergedMemberTables
    ) {
        return new OrderDtos.TableResponse(
                t.getId(),
                t.getTableNumber(),
                t.getCapacity(),
                t.getStatus(),
                currentOrderId,
                t.getZoneId(),
                zoneName,
                occupiedAt,
                mergedIntoTableId,
                mergedIntoTableNumber,
                mergedMemberTables
        );
    }
}
