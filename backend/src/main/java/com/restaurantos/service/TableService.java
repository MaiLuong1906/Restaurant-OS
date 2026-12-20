package com.restaurantos.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.entity.DiningZoneEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.OrderTableEntity;
import com.restaurantos.entity.PosTableOperationEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.repository.DiningZoneRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.OrderTableRepository;
import com.restaurantos.repository.PosTableOperationRepository;
import com.restaurantos.repository.TableRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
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
@Slf4j
public class TableService {

    public static final String POS_TABLES_TOPIC = "/topic/pos/tables";

    private static final List<String> ACTIVE_ORDER_STATUSES = List.of("PLACED", "CONFIRMED", "SERVED");
    private static final Set<String> ALLOWED_TABLE_STATUSES =
            Set.of("VACANT", "RESERVED", "SERVING", "BILLING", "CLEANING");

    private static final Comparator<OrderEntity> DETERMINISTIC_ORDER_COMPARATOR = Comparator
            .comparing(OrderEntity::getOpenedAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(OrderEntity::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(OrderEntity::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    private static final ObjectMapper FALLBACK_OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    private final TableRepository tableRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final ObjectProvider<OrderTableRepository> orderTableRepositoryProvider;
    private final ObjectProvider<PosTableOperationRepository> posTableOperationRepositoryProvider;
    private final ObjectProvider<DiningZoneRepository> diningZoneRepositoryProvider;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    private final ObjectProvider<ObjectMapper> objectMapperProvider;
    private final ObjectProvider<TableSessionService> tableSessionServiceProvider;
    private final ObjectProvider<TableCartService> tableCartServiceProvider;

    public TableService(
            TableRepository tableRepository,
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            ObjectProvider<DiningZoneRepository> diningZoneRepositoryProvider,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider) {
        this(tableRepository, orderRepository, orderItemRepository, null, null, diningZoneRepositoryProvider, messagingTemplateProvider, null, null);
    }

    public TableService(
            TableRepository tableRepository,
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            ObjectProvider<DiningZoneRepository> diningZoneRepositoryProvider,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            ObjectProvider<TableSessionService> tableSessionServiceProvider) {
        this(tableRepository, orderRepository, orderItemRepository, null, null, diningZoneRepositoryProvider, messagingTemplateProvider, null, tableSessionServiceProvider);
    }

    public TableService(
            TableRepository tableRepository,
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            ObjectProvider<OrderTableRepository> orderTableRepositoryProvider,
            ObjectProvider<PosTableOperationRepository> posTableOperationRepositoryProvider,
            ObjectProvider<DiningZoneRepository> diningZoneRepositoryProvider,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this(tableRepository, orderRepository, orderItemRepository, orderTableRepositoryProvider,
                posTableOperationRepositoryProvider, diningZoneRepositoryProvider,
                messagingTemplateProvider, objectMapperProvider, null);
    }

    public TableService(
            TableRepository tableRepository,
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            ObjectProvider<OrderTableRepository> orderTableRepositoryProvider,
            ObjectProvider<PosTableOperationRepository> posTableOperationRepositoryProvider,
            ObjectProvider<DiningZoneRepository> diningZoneRepositoryProvider,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            ObjectProvider<TableSessionService> tableSessionServiceProvider) {
        this(tableRepository, orderRepository, orderItemRepository, orderTableRepositoryProvider,
                posTableOperationRepositoryProvider, diningZoneRepositoryProvider,
                messagingTemplateProvider, objectMapperProvider, tableSessionServiceProvider, null);
    }

    @Autowired
    public TableService(
            TableRepository tableRepository,
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            ObjectProvider<OrderTableRepository> orderTableRepositoryProvider,
            ObjectProvider<PosTableOperationRepository> posTableOperationRepositoryProvider,
            ObjectProvider<DiningZoneRepository> diningZoneRepositoryProvider,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            ObjectProvider<TableSessionService> tableSessionServiceProvider,
            ObjectProvider<TableCartService> tableCartServiceProvider) {
        this.tableRepository = tableRepository;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.orderTableRepositoryProvider = orderTableRepositoryProvider;
        this.posTableOperationRepositoryProvider = posTableOperationRepositoryProvider;
        this.diningZoneRepositoryProvider = diningZoneRepositoryProvider;
        this.messagingTemplateProvider = messagingTemplateProvider;
        this.objectMapperProvider = objectMapperProvider;
        this.tableSessionServiceProvider = tableSessionServiceProvider;
        this.tableCartServiceProvider = tableCartServiceProvider;
    }

    /**
     * Lấy danh sách tất cả bàn trong nhà hàng kèm thông tin phân khu (zoneName), đơn đang mở (currentOrderId)
     * và trạng thái nhóm bàn đang gộp (mergedIntoTableId, mergedMemberTables).
     * Tối ưu gom active orders, zones, order_tables và order_items để tránh N+1 query.
     */
    @Transactional(readOnly = true)
    public List<OrderDtos.TableResponse> getAllTables() {
        List<TableEntity> tables = tableRepository.findAll();
        List<OrderEntity> activeOrders = sortOrdersDeterministically(
                orderRepository.findByStatusIn(ACTIVE_ORDER_STATUSES));

        DiningZoneRepository zoneRepo = diningZoneRepositoryProvider != null
                ? diningZoneRepositoryProvider.getIfAvailable()
                : null;
        Map<UUID, String> zoneNameById = zoneRepo != null
                ? zoneRepo.findAll().stream()
                        .collect(Collectors.toMap(DiningZoneEntity::getId, DiningZoneEntity::getName, (a, b) -> a))
                : Collections.emptyMap();

        // Map tableId -> active OrderEntity theo thứ tự openedAt ASC xác định (SF-2)
        Map<UUID, OrderEntity> tableOrderMap = activeOrders.stream()
                .filter(o -> o.getTableId() != null)
                .collect(Collectors.toMap(
                        OrderEntity::getTableId,
                        o -> o,
                        (existing, replacement) -> existing
                ));

        Map<UUID, OrderEntity> activeOrderById = activeOrders.stream()
                .filter(o -> o.getId() != null)
                .collect(Collectors.toMap(OrderEntity::getId, o -> o, (a, b) -> a));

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

        // Thu thập tất cả orderId thuộc nhóm gộp (>= 2 bàn) để nạp order_items 1 lần (tránh N+1)
        List<UUID> mergedGroupOrderIds = groupByOrderId.entrySet().stream()
                .filter(e -> e.getValue().size() >= 2)
                .map(Map.Entry::getKey)
                .toList();

        Map<UUID, Set<UUID>> sourceTablesWithRealItemsByOrderId = new HashMap<>();
        if (!mergedGroupOrderIds.isEmpty()) {
            List<OrderItemEntity> groupItems = orderItemRepository.findByOrderIdIn(mergedGroupOrderIds);
            for (OrderItemEntity item : groupItems) {
                if (item.getOrderId() != null && item.getSourceTableId() != null && isBillableItem(item)) {
                    sourceTablesWithRealItemsByOrderId
                            .computeIfAbsent(item.getOrderId(), k -> new HashSet<>())
                            .add(item.getSourceTableId());
                }
            }
        }

        Map<UUID, UUID> mergedIntoTableIdByMember = new HashMap<>();
        Map<UUID, String> mergedIntoTableNumberByMember = new HashMap<>();
        Map<UUID, List<OrderDtos.MergedMemberTableInfo>> memberTablesByMaster = new HashMap<>();
        Map<UUID, UUID> groupOrderIdByMaster = new HashMap<>();

        for (Map.Entry<UUID, List<OrderTableEntity>> entry : groupByOrderId.entrySet()) {
            UUID groupOrderId = entry.getKey();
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
            groupOrderIdByMaster.put(masterTable.getId(), groupOrderId);
            Set<UUID> sourceTablesWithItems = sourceTablesWithRealItemsByOrderId
                    .getOrDefault(groupOrderId, Collections.emptySet());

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

                // SF-8c: chỉ suy ra SERVING khi bàn thành viên có món thực sự (qua sourceTableId hoặc đơn riêng có tiền > 0)
                OrderEntity memberOwnOrder = tableOrderMap.get(memberTable.getId());
                boolean hasRealItems = sourceTablesWithItems.contains(memberTable.getId())
                        || (memberOwnOrder != null && memberOwnOrder.getTotalAmount() != null && memberOwnOrder.getTotalAmount() > 0L);
                String origStatus = hasRealItems ? "SERVING" : "VACANT";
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
                    UUID masterGroupOrderId = groupOrderIdByMaster.get(t.getId());
                    if (order == null && masterGroupOrderId != null) {
                        order = activeOrderById.get(masterGroupOrderId);
                    }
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
     * Lấy thông tin chi tiết một bàn theo UUID (có nhận diện trạng thái gộp bàn trong order_tables
     * để bàn phụ vẫn thấy currentOrderId của đơn chung và thông tin bàn chính).
     */
    @Transactional(readOnly = true)
    public Optional<OrderDtos.TableResponse> getTableById(UUID id) {
        return tableRepository.findById(id).map(t -> {
            OrderEntity activeOrder = sortOrdersDeterministically(
                    orderRepository.findByTableIdAndStatusIn(t.getId(), ACTIVE_ORDER_STATUSES))
                    .stream()
                    .findFirst()
                    .orElse(null);

            UUID mergedIntoTableId = null;
            String mergedIntoTableNumber = null;
            List<OrderDtos.MergedMemberTableInfo> mergedMemberTables = null;

            OrderTableRepository orderTableRepo = orderTableRepositoryProvider != null
                    ? orderTableRepositoryProvider.getIfAvailable()
                    : null;
            if (orderTableRepo != null) {
                Optional<OrderTableEntity> activeLinkOpt = orderTableRepo.findByTableIdAndIsActiveTrue(t.getId());
                if (activeLinkOpt.isPresent()) {
                    OrderTableEntity activeLink = activeLinkOpt.get();
                    UUID linkedOrderId = activeLink.getOrderId();
                    List<OrderTableEntity> groupLinks = linkedOrderId != null
                            ? orderTableRepo.findByOrderIdAndIsActiveTrue(linkedOrderId)
                            : Collections.emptyList();

                    if (activeOrder == null && linkedOrderId != null) {
                        OrderEntity linkedOrder = orderRepository.findById(linkedOrderId).orElse(null);
                        if (linkedOrder != null && ACTIVE_ORDER_STATUSES.contains(linkedOrder.getStatus())) {
                            activeOrder = linkedOrder;
                        }
                    }

                    if (groupLinks.size() > 1) {
                        if (!Boolean.TRUE.equals(activeLink.getIsPrimary())) {
                            OrderTableEntity primaryLink = groupLinks.stream()
                                    .filter(ot -> Boolean.TRUE.equals(ot.getIsPrimary()))
                                    .findFirst()
                                    .orElse(null);
                            if (primaryLink != null && primaryLink.getTableId() != null) {
                                TableEntity masterTable = tableRepository.findById(primaryLink.getTableId()).orElse(null);
                                if (masterTable != null) {
                                    mergedIntoTableId = masterTable.getId();
                                    mergedIntoTableNumber = masterTable.getTableNumber();
                                }
                            }
                        } else {
                            List<OrderDtos.MergedMemberTableInfo> members = new ArrayList<>();
                            for (OrderTableEntity memberLink : groupLinks) {
                                if (Boolean.TRUE.equals(memberLink.getIsPrimary()) || memberLink.getTableId() == null) {
                                    continue;
                                }
                                TableEntity memberTable = tableRepository.findById(memberLink.getTableId()).orElse(null);
                                if (memberTable != null) {
                                    members.add(new OrderDtos.MergedMemberTableInfo(
                                            memberTable.getId(),
                                            memberTable.getTableNumber(),
                                            memberTable.getCapacity(),
                                            memberTable.getStatus()
                                    ));
                                }
                            }
                            if (!members.isEmpty()) {
                                mergedMemberTables = members;
                            }
                        }
                    }
                }
            }

            UUID currentOrderId = activeOrder != null ? activeOrder.getId() : null;
            Instant occupiedAt = activeOrder != null && activeOrder.getOpenedAt() != null
                    ? activeOrder.getOpenedAt()
                    : t.getOccupiedAt();
            String zoneName = resolveZoneName(t.getZoneId());
            return toTableResponse(
                    t,
                    currentOrderId,
                    zoneName,
                    occupiedAt,
                    mergedIntoTableId,
                    mergedIntoTableNumber,
                    mergedMemberTables
            );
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
        List<OrderEntity> activeOrders = sortOrdersDeterministically(
                orderRepository.findByTableIdAndStatusIn(tableId, ACTIVE_ORDER_STATUSES));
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
                List<OrderItemEntity> items = orderItemRepository.findByOrderIdIn(orderIds);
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

        if ("VACANT".equals(targetStatus) && tableSessionServiceProvider != null) {
            TableSessionService sessionService = tableSessionServiceProvider.getIfAvailable();
            if (sessionService != null) {
                try {
                    sessionService.closeSession(tableId);
                } catch (Exception ex) {
                    log.warn("Không thể đóng phiên bàn {}: {}", tableId, ex.getMessage());
                }
            }
        }

        publishTableStatusEventAfterCommit(table, currentOrderId, now);

        Instant resolvedOccupiedAt = firstActiveOrder != null && firstActiveOrder.getOpenedAt() != null
                ? firstActiveOrder.getOpenedAt()
                : nextOccupiedAt;
        return toTableResponse(table, currentOrderId, zoneName, resolvedOccupiedAt);
    }

    /**
     * UC_CASH_03 (Tình huống A - Gộp Bàn thật trên Backend):
     * Gộp 1 hoặc nhiều bàn thành viên (sourceTableIds) vào bàn chính (targetTableId):
     * - Khóa bi quan (SELECT ... FOR UPDATE) tất cả bàn liên quan theo thứ tự UUID tăng dần để chống race condition & deadlock.
     * - Kiểm tra Idempotency theo từng thao tác qua bảng pos_table_operations (không tái dùng orders.idempotency_key).
     * - Yêu cầu ít nhất 1 bàn trong nhóm phải có món đang phục vụ (không tạo đơn ma 0đ từ các bàn trống).
     * - Di chuyển toàn bộ order_items của các bàn phụ vào masterOrder (lưu vết source_table_id & source_order_id),
     *   tính lại masterOrder.totalAmount chuẩn số nguyên VND và đóng đơn phụ đã rỗng.
     * - Ghi liên kết nhóm bàn vào order_tables và giữ trạng thái SERVING cho tất cả bàn trong nhóm.
     */
    @Transactional
    public List<OrderDtos.TableResponse> mergeTables(OrderDtos.MergeTablesRequest request) {
        if (request == null || request.targetTableId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bàn chính (targetTableId) không được để trống.");
        }
        if (request.sourceTableIds() == null || request.sourceTableIds().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách bàn cần gộp (sourceTableIds) không được để trống.");
        }
        if (request.idempotencyKey() == null || request.idempotencyKey().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khóa chống trùng lặp (idempotencyKey) không được để trống.");
        }

        UUID targetTableId = request.targetTableId();
        Set<UUID> sourceIds = request.sourceTableIds().stream()
                .filter(Objects::nonNull)
                .filter(id -> !id.equals(targetTableId))
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (sourceIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Phải chọn ít nhất 1 bàn khác bàn chính để gộp.");
        }

        String normalizedIdemKey = request.idempotencyKey().trim();
        String fingerprint = buildOperationFingerprint("MERGE", targetTableId, sourceIds);

        PosTableOperationRepository opRepo = getPosTableOperationRepository();
        Optional<List<OrderDtos.TableResponse>> preLockReplay = findIdempotentReplay(opRepo, normalizedIdemKey, "MERGE", fingerprint);
        if (preLockReplay.isPresent()) {
            return preLockReplay.get();
        }

        // Khóa bi quan tất cả các bàn liên quan theo thứ tự UUID tăng dần (MF-4)
        List<UUID> lockIds = new ArrayList<>();
        lockIds.add(targetTableId);
        lockIds.addAll(sourceIds);
        lockIds.sort(Comparator.naturalOrder());

        Map<UUID, TableEntity> lockedTablesById = tableRepository.findAllByIdInOrderByIdAscForUpdate(lockIds)
                .stream()
                .collect(Collectors.toMap(TableEntity::getId, t -> t, (a, b) -> a));

        TableEntity targetTable = lockedTablesById.get(targetTableId);
        if (targetTable == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bàn chính: " + targetTableId);
        }

        List<TableEntity> sourceTables = new ArrayList<>();
        for (UUID srcId : sourceIds) {
            TableEntity srcTable = lockedTablesById.get(srcId);
            if (srcTable == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bàn cần gộp: " + srcId);
            }
            sourceTables.add(srcTable);
        }

        // Kiểm tra lại Idempotency sau khi đã giữ khóa bàn để loại bỏ hoàn toàn race 2 request cùng key (MF-3 & MF-4)
        Optional<List<OrderDtos.TableResponse>> postLockReplay = findIdempotentReplay(opRepo, normalizedIdemKey, "MERGE", fingerprint);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get();
        }

        validateTableEligibleForMerge(targetTable);
        for (TableEntity srcTable : sourceTables) {
            validateTableEligibleForMerge(srcTable);
        }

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
            Optional<OrderEntity> linkedOrder = orderRepository.findById(targetOrderId);
            boolean isOrderStillActive = linkedOrder.isPresent()
                    && ACTIVE_ORDER_STATUSES.contains(linkedOrder.get().getStatus());
            if (!isOrderStillActive && targetGroupLinks.size() <= 1) {
                OrderTableEntity staleLink = existingTargetLink.get();
                staleLink.setIsActive(false);
                orderTableRepo.save(staleLink);
                orderTableRepo.flush();
                existingTargetLink = Optional.empty();
            }
        }

        // Kiểm tra các bàn phụ không thuộc nhóm bàn gộp khác
        Map<UUID, OrderTableEntity> existingSrcLinks = new HashMap<>();
        for (TableEntity srcTable : sourceTables) {
            Optional<OrderTableEntity> existingSrcLink = orderTableRepo.findByTableIdAndIsActiveTrue(srcTable.getId());
            if (existingSrcLink.isPresent()) {
                UUID linkedOrderId = existingSrcLink.get().getOrderId();
                UUID targetOrderId = existingTargetLink.map(OrderTableEntity::getOrderId).orElse(null);
                if (targetOrderId == null || !linkedOrderId.equals(targetOrderId)) {
                    List<OrderTableEntity> otherGroupLinks = orderTableRepo.findByOrderIdAndIsActiveTrue(linkedOrderId);
                    if (otherGroupLinks.size() > 1) {
                        throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Bàn " + srcTable.getTableNumber() + " đang nằm trong một nhóm bàn gộp khác.");
                    }
                    existingSrcLinks.put(srcTable.getId(), existingSrcLink.get());
                }
            }
        }

        // Thu thập tất cả đơn đang mở theo thứ tự xác định (SF-2) và kiểm tra điều kiện có ít nhất 1 món (MF-6)
        List<OrderEntity> targetActiveOrders = sortOrdersDeterministically(
                orderRepository.findByTableIdAndStatusIn(targetTableId, ACTIVE_ORDER_STATUSES));

        Map<UUID, List<OrderEntity>> sourceActiveOrdersByTableId = new LinkedHashMap<>();
        List<UUID> allActiveOrderIds = new ArrayList<>();
        for (OrderEntity ord : targetActiveOrders) {
            allActiveOrderIds.add(ord.getId());
        }
        for (TableEntity srcTable : sourceTables) {
            List<OrderEntity> srcOrders = sortOrdersDeterministically(
                    orderRepository.findByTableIdAndStatusIn(srcTable.getId(), ACTIVE_ORDER_STATUSES));
            sourceActiveOrdersByTableId.put(srcTable.getId(), srcOrders);
            for (OrderEntity ord : srcOrders) {
                allActiveOrderIds.add(ord.getId());
            }
        }

        Map<UUID, List<OrderItemEntity>> itemsByOrderId = allActiveOrderIds.isEmpty()
                ? Collections.emptyMap()
                : orderItemRepository.findByOrderIdIn(allActiveOrderIds).stream()
                        .collect(Collectors.groupingBy(OrderItemEntity::getOrderId));

        boolean hasAnyBillableItem = itemsByOrderId.values().stream()
                .flatMap(Collection::stream)
                .anyMatch(this::isBillableItem);

        if (!hasAnyBillableItem) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Cần ít nhất 1 bàn có món đang phục vụ để thực hiện gộp bàn. Không thể gộp các bàn trống.");
        }

        Instant now = Instant.now();

        // Giải quyết đơn chính (masterOrder): ưu tiên đơn active lâu nhất của bàn chính; nếu bàn chính đang trống (nhưng bàn phụ có món) thì mở đơn chính mới
        OrderEntity masterOrder;
        if (!targetActiveOrders.isEmpty()) {
            UUID masterOrderId = targetActiveOrders.get(0).getId();
            masterOrder = orderRepository.findByIdForUpdate(masterOrderId).orElse(targetActiveOrders.get(0));
        } else {
            OrderEntity created = OrderEntity.builder()
                    .id(UUID.randomUUID())
                    .tableId(targetTableId)
                    .status("PLACED")
                    .totalAmount(0L)
                    .orderCode(generateOrderCode())
                    .idempotencyKey(null)
                    .openedAt(now)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
            masterOrder = orderRepository.save(created);
            orderRepository.flush();
        }

        // Tắt liên kết cũ của bàn chính nếu trỏ sang đơn khác với masterOrder trước khi upsert (SF-8a)
        if (existingTargetLink.isPresent() && !existingTargetLink.get().getOrderId().equals(masterOrder.getId())) {
            OrderTableEntity oldPrimary = existingTargetLink.get();
            oldPrimary.setIsActive(false);
            orderTableRepo.save(oldPrimary);
            orderTableRepo.flush();
        }

        // Gom tất cả món hiện có trên masterOrder (bao gồm các đơn phụ hiếm gặp trên cùng bàn chính)
        List<OrderItemEntity> masterOrderItems = new ArrayList<>(
                itemsByOrderId.getOrDefault(masterOrder.getId(), Collections.emptyList()));
        List<OrderItemEntity> itemsToSave = new ArrayList<>();

        for (int i = 1; i < targetActiveOrders.size(); i++) {
            OrderEntity extraTargetOrder = targetActiveOrders.get(i);
            List<OrderItemEntity> extraItems = itemsByOrderId.getOrDefault(extraTargetOrder.getId(), Collections.emptyList());
            for (OrderItemEntity item : extraItems) {
                item.setOrderId(masterOrder.getId());
                item.setUpdatedAt(now);
                itemsToSave.add(item);
                masterOrderItems.add(item);
            }
            deactivateOrderLinksAndFlush(orderTableRepo, extraTargetOrder.getId());
            closeMergedSourceOrder(extraTargetOrder, masterOrder.getOrderCode(), now);
        }

        // MF-1: Di chuyển toàn bộ món từ đơn active của từng bàn phụ vào masterOrder + lưu vết bàn gốc
        for (TableEntity srcTable : sourceTables) {
            OrderTableEntity existingSrcLink = existingSrcLinks.get(srcTable.getId());
            if (existingSrcLink != null && Boolean.TRUE.equals(existingSrcLink.getIsActive())) {
                existingSrcLink.setIsActive(false);
                orderTableRepo.save(existingSrcLink);
                orderTableRepo.flush();
            }

            List<OrderEntity> srcOrders = sourceActiveOrdersByTableId.getOrDefault(srcTable.getId(), Collections.emptyList());
            for (OrderEntity srcOrder : srcOrders) {
                if (srcOrder.getId().equals(masterOrder.getId())) {
                    continue;
                }
                deactivateOrderLinksAndFlush(orderTableRepo, srcOrder.getId());

                List<OrderItemEntity> srcItems = itemsByOrderId.getOrDefault(srcOrder.getId(), Collections.emptyList());
                for (OrderItemEntity item : srcItems) {
                    item.setOrderId(masterOrder.getId());
                    if (item.getSourceTableId() == null) {
                        item.setSourceTableId(srcTable.getId());
                    }
                    if (item.getSourceOrderId() == null) {
                        item.setSourceOrderId(srcOrder.getId());
                    }
                    item.setUpdatedAt(now);
                    itemsToSave.add(item);
                    masterOrderItems.add(item);
                }

                closeMergedSourceOrder(srcOrder, masterOrder.getOrderCode(), now);
            }
        }

        if (!itemsToSave.isEmpty()) {
            orderItemRepository.saveAll(itemsToSave);
        }

        // Tính lại tổng tiền thật của đơn chính (số nguyên VND) và cập nhật trạng thái đơn chính (MF-1)
        long recalculatedTotal = computeOrderTotalVnd(masterOrderItems);
        masterOrder.setTotalAmount(recalculatedTotal);
        masterOrder.setStatus(deriveOrderStatus(masterOrderItems, masterOrder.getStatus()));
        masterOrder.setUpdatedAt(now);
        orderRepository.save(masterOrder);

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
        orderTableRepo.flush();

        List<OrderDtos.TableResponse> response = getAllTables();
        recordIdempotentOperation(opRepo, normalizedIdemKey, "MERGE", fingerprint, targetTableId, masterOrder.getId(), response, now);
        syncSharedCartsAfterMergeCommit(targetTableId, sourceIds, masterOrder.getId());
        publishMergeSplitEventAfterCommit("TABLES_MERGED", targetTable, sourceTables, now);
        return response;
    }

    private void syncSharedCartsAfterMergeCommit(UUID masterTableId, Collection<UUID> memberTableIds, UUID masterOrderId) {
        if (tableCartServiceProvider == null) {
            return;
        }
        TableCartService cartService = tableCartServiceProvider.getIfAvailable();
        if (cartService == null) {
            return;
        }
        Set<UUID> memberCopy = new LinkedHashSet<>(memberTableIds);
        Runnable task = () -> {
            try {
                cartService.mergeCartsOnTableMerge(masterTableId, memberCopy, masterOrderId);
            } catch (Exception ex) {
                log.warn("Không thể đồng bộ giỏ hàng nhóm sau khi gộp bàn vào {}: {}", masterTableId, ex.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    /**
     * UC_CASH_03 (Tình huống A - Tách Bàn khỏi nhóm đã gộp):
     * - Kiểm tra Idempotency trước khi tra cứu nhóm đang active để replay luôn trả 200 OK (không trả 404 làm rollback FE).
     * - Khóa bi quan các bàn liên quan theo thứ tự UUID tăng dần + khóa đơn chính.
     * - Validate chặt chẽ mọi memberTableId yêu cầu đều phải thuộc nhóm bàn gộp hiện tại (SF-1).
     * - Khôi phục toàn bộ order_items có source_table_id == memberTableId về đơn hàng độc lập của bàn thành viên,
     *   tính lại totalAmount cho cả bàn chính lẫn bàn thành viên chuẩn số nguyên VND (MF-1).
     * - Bàn thành viên không có món nào sẽ được trả về trạng thái VACANT.
     */
    @Transactional
    public List<OrderDtos.TableResponse> splitMergedTables(OrderDtos.SplitMergedTablesRequest request) {
        if (request == null || request.masterTableId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bàn chính (masterTableId) không được để trống.");
        }
        if (request.memberTableIds() == null || request.memberTableIds().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách bàn cần tách (memberTableIds) không được để trống.");
        }
        if (request.idempotencyKey() == null || request.idempotencyKey().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khóa chống trùng lặp (idempotencyKey) không được để trống.");
        }

        Set<UUID> requestedMemberIds = request.memberTableIds().stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (requestedMemberIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách bàn cần tách (memberTableIds) không hợp lệ.");
        }

        String normalizedIdemKey = request.idempotencyKey().trim();
        String fingerprint = buildOperationFingerprint("SPLIT", request.masterTableId(), requestedMemberIds);

        PosTableOperationRepository opRepo = getPosTableOperationRepository();
        Optional<List<OrderDtos.TableResponse>> preLockReplay = findIdempotentReplay(opRepo, normalizedIdemKey, "SPLIT", fingerprint);
        if (preLockReplay.isPresent()) {
            return preLockReplay.get();
        }

        // Khóa trước các bàn xuất hiện trong request theo thứ tự UUID tăng dần (MF-4)
        Set<UUID> initialLockSet = new HashSet<>();
        initialLockSet.add(request.masterTableId());
        initialLockSet.addAll(requestedMemberIds);
        List<UUID> initialLockIds = initialLockSet.stream().sorted().toList();

        Map<UUID, TableEntity> lockedTablesById = new HashMap<>(
                tableRepository.findAllByIdInOrderByIdAscForUpdate(initialLockIds)
                        .stream()
                        .collect(Collectors.toMap(TableEntity::getId, t -> t, (a, b) -> a))
        );

        // Kiểm tra lại Idempotency sau khi giữ khóa bàn
        Optional<List<OrderDtos.TableResponse>> postLockReplay = findIdempotentReplay(opRepo, normalizedIdemKey, "SPLIT", fingerprint);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get();
        }

        OrderTableRepository orderTableRepo = requireOrderTableRepository();

        // Cho phép truyền ID của bàn chính hoặc ID của bất kỳ bàn thành viên nào trong nhóm
        OrderTableEntity referenceLink = orderTableRepo.findByTableIdAndIsActiveTrue(request.masterTableId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Bàn này hiện không nằm trong nhóm bàn gộp nào."));

        UUID groupOrderId = referenceLink.getOrderId();
        List<OrderTableEntity> groupLinks = orderTableRepo.findByOrderIdAndIsActiveTrue(groupOrderId);
        if (groupLinks.size() < 2) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "Bàn này hiện không nằm trong nhóm bàn gộp nào.");
        }

        // Khóa thêm các bàn còn lại trong nhóm nếu chưa có trong initialLockSet
        List<UUID> extraGroupTableIds = groupLinks.stream()
                .map(OrderTableEntity::getTableId)
                .filter(id -> !lockedTablesById.containsKey(id))
                .sorted()
                .toList();
        if (!extraGroupTableIds.isEmpty()) {
            tableRepository.findAllByIdInOrderByIdAscForUpdate(extraGroupTableIds)
                    .forEach(t -> lockedTablesById.put(t.getId(), t));
        }

        OrderTableEntity primaryLink = groupLinks.stream()
                .filter(ot -> Boolean.TRUE.equals(ot.getIsPrimary()))
                .findFirst()
                .orElse(referenceLink);

        TableEntity masterTable = Optional.ofNullable(lockedTablesById.get(primaryLink.getTableId()))
                .or(() -> tableRepository.findById(primaryLink.getTableId()))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy bàn chính của nhóm gộp."));

        // SF-1: Kiểm tra mọi ID bàn cần tách đều thuộc nhóm hiện tại và không phải bàn chính
        Map<UUID, OrderTableEntity> memberLinkByTableId = new LinkedHashMap<>();
        for (OrderTableEntity link : groupLinks) {
            if (!link.getTableId().equals(masterTable.getId())) {
                memberLinkByTableId.put(link.getTableId(), link);
            }
        }

        for (UUID reqMemberId : requestedMemberIds) {
            if (reqMemberId.equals(masterTable.getId())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Không thể tách bàn chính " + masterTable.getTableNumber() + " khỏi nhóm; vui lòng chọn bàn thành viên.");
            }
            if (!memberLinkByTableId.containsKey(reqMemberId)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Bàn " + reqMemberId + " không thuộc nhóm bàn gộp của " + masterTable.getTableNumber() + ".");
            }
        }

        OrderEntity masterOrder = orderRepository.findByIdForUpdate(groupOrderId)
                .or(() -> orderRepository.findById(groupOrderId))
                .orElse(null);

        List<OrderItemEntity> masterAllItems = orderItemRepository.findByOrderId(groupOrderId);
        Map<UUID, List<OrderItemEntity>> itemsBySourceTable = masterAllItems.stream()
                .filter(item -> item.getSourceTableId() != null)
                .collect(Collectors.groupingBy(OrderItemEntity::getSourceTableId));

        Instant now = Instant.now();
        List<TableEntity> detachedTables = new ArrayList<>();
        Set<UUID> movedOutItemIds = new HashSet<>();

        for (UUID memberId : requestedMemberIds) {
            OrderTableEntity link = memberLinkByTableId.get(memberId);
            // SF-8a: Tắt liên kết nhóm và flush tường minh trước khi tạo đơn/liên kết mới (tránh va chạm uq_active_table_assignment)
            link.setIsActive(false);
            orderTableRepo.save(link);
            orderTableRepo.flush();

            TableEntity memberTable = Optional.ofNullable(lockedTablesById.get(memberId))
                    .or(() -> tableRepository.findById(memberId))
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Không tìm thấy bàn thành viên: " + memberId));

            List<OrderItemEntity> memberMergedItems = itemsBySourceTable.getOrDefault(memberId, Collections.emptyList());

            if (!memberMergedItems.isEmpty()) {
                // Khôi phục đơn hàng độc lập cho bàn thành viên với đúng các món gốc & tổng tiền VND
                long restoredTotal = computeOrderTotalVnd(memberMergedItems);
                String restoredStatus = deriveOrderStatus(memberMergedItems, "PLACED");
                Instant restoredOpenedAt = memberMergedItems.stream()
                        .map(OrderItemEntity::getCreatedAt)
                        .filter(Objects::nonNull)
                        .min(Comparator.naturalOrder())
                        .orElse(now);

                OrderEntity restoredOrder = OrderEntity.builder()
                        .id(UUID.randomUUID())
                        .tableId(memberId)
                        .status(restoredStatus)
                        .totalAmount(restoredTotal)
                        .orderCode(generateOrderCode())
                        .idempotencyKey(null)
                        .openedAt(restoredOpenedAt)
                        .createdAt(now)
                        .updatedAt(now)
                        .build();
                restoredOrder = orderRepository.save(restoredOrder);
                orderRepository.flush();

                for (OrderItemEntity item : memberMergedItems) {
                    item.setOrderId(restoredOrder.getId());
                    item.setSourceTableId(null);
                    item.setSourceOrderId(null);
                    item.setUpdatedAt(now);
                    movedOutItemIds.add(item.getId());
                }
                orderItemRepository.saveAll(memberMergedItems);

                upsertOrderTableLink(orderTableRepo, restoredOrder.getId(), memberId, true, now);
                memberTable.setStatus("SERVING");
                memberTable.setOccupiedAt(restoredOpenedAt);
            } else {
                // Kiểm tra tương thích ngược nếu bàn thành viên còn đơn riêng active từ dữ liệu cũ (SF-2 & SF-3)
                List<OrderEntity> memberActiveOrders = sortOrdersDeterministically(
                        orderRepository.findByTableIdAndStatusIn(memberId, ACTIVE_ORDER_STATUSES));
                List<OrderItemEntity> memberOwnItems = memberActiveOrders.isEmpty()
                        ? Collections.emptyList()
                        : orderItemRepository.findByOrderIdIn(
                                memberActiveOrders.stream().map(OrderEntity::getId).toList());
                boolean hasOwnBillableItems = memberOwnItems.stream().anyMatch(this::isBillableItem);

                if (hasOwnBillableItems) {
                    OrderEntity ownOrder = memberActiveOrders.get(0);
                    memberTable.setStatus("SERVING");
                    upsertOrderTableLink(orderTableRepo, ownOrder.getId(), memberId, true, now);
                } else {
                    for (OrderEntity emptyOrd : memberActiveOrders) {
                        deactivateOrderLinksAndFlush(orderTableRepo, emptyOrd.getId());
                        emptyOrd.setStatus("CANCELLED");
                        emptyOrd.setTotalAmount(0L);
                        emptyOrd.setClosedAt(now);
                        emptyOrd.setUpdatedAt(now);
                        orderRepository.save(emptyOrd);
                    }
                    memberTable.setStatus("VACANT");
                    memberTable.setOccupiedAt(null);
                }
            }

            memberTable.setUpdatedAt(now);
            tableRepository.save(memberTable);
            detachedTables.add(memberTable);
        }

        // Cập nhật lại tổng tiền đơn chính sau khi tách món của các bàn thành viên
        List<OrderItemEntity> remainingMasterItems = masterAllItems.stream()
                .filter(item -> !movedOutItemIds.contains(item.getId()))
                .toList();
        boolean masterHasRemainingBillableItems = remainingMasterItems.stream().anyMatch(this::isBillableItem);
        List<OrderTableEntity> remainingLinks = orderTableRepo.findByOrderIdAndIsActiveTrue(groupOrderId);

        if (masterOrder != null) {
            if (!masterHasRemainingBillableItems && remainingLinks.size() <= 1) {
                for (OrderTableEntity rem : remainingLinks) {
                    rem.setIsActive(false);
                    orderTableRepo.save(rem);
                }
                orderTableRepo.flush();

                masterOrder.setStatus("CANCELLED");
                masterOrder.setTotalAmount(0L);
                masterOrder.setClosedAt(now);
                masterOrder.setUpdatedAt(now);
                orderRepository.save(masterOrder);

                masterTable.setStatus("VACANT");
                masterTable.setOccupiedAt(null);
                masterTable.setUpdatedAt(now);
                tableRepository.save(masterTable);
            } else {
                masterOrder.setTotalAmount(computeOrderTotalVnd(remainingMasterItems));
                masterOrder.setStatus(deriveOrderStatus(remainingMasterItems, masterOrder.getStatus()));
                masterOrder.setUpdatedAt(now);
                orderRepository.save(masterOrder);
            }
        }
        orderTableRepo.flush();

        List<OrderDtos.TableResponse> response = getAllTables();
        recordIdempotentOperation(opRepo, normalizedIdemKey, "SPLIT", fingerprint, masterTable.getId(), groupOrderId, response, now);
        publishMergeSplitEventAfterCommit("TABLES_SPLIT", masterTable, detachedTables, now);
        return response;
    }

    private List<OrderEntity> sortOrdersDeterministically(List<OrderEntity> orders) {
        if (orders == null || orders.size() <= 1) {
            return orders != null ? orders : Collections.emptyList();
        }
        List<OrderEntity> copy = new ArrayList<>(orders);
        copy.sort(DETERMINISTIC_ORDER_COMPARATOR);
        return copy;
    }

    private boolean isBillableItem(OrderItemEntity item) {
        return item != null && !"REJECTED".equalsIgnoreCase(item.getStatus());
    }

    private long computeOrderTotalVnd(List<OrderItemEntity> items) {
        long total = 0L;
        for (OrderItemEntity item : items) {
            if (!isBillableItem(item)) {
                continue;
            }
            long price = item.getUnitPrice() != null ? item.getUnitPrice() : 0L;
            int qty = item.getQuantity() != null ? item.getQuantity() : 0;
            total += price * qty;
        }
        return total;
    }

    private String deriveOrderStatus(List<OrderItemEntity> items, String fallbackStatus) {
        boolean hasWaitingOrReady = items.stream()
                .anyMatch(i -> "WAITING".equalsIgnoreCase(i.getStatus()) || "READY".equalsIgnoreCase(i.getStatus()));
        if (hasWaitingOrReady) {
            return "PLACED";
        }
        boolean hasServed = items.stream()
                .anyMatch(i -> "SERVED".equalsIgnoreCase(i.getStatus()));
        if (hasServed) {
            return "SERVED";
        }
        return fallbackStatus != null ? fallbackStatus : "PLACED";
    }

    private String generateOrderCode() {
        return "ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private void deactivateOrderLinksAndFlush(OrderTableRepository orderTableRepo, UUID orderId) {
        List<OrderTableEntity> links = orderTableRepo.findByOrderIdAndIsActiveTrue(orderId);
        if (!links.isEmpty()) {
            for (OrderTableEntity link : links) {
                link.setIsActive(false);
                orderTableRepo.save(link);
            }
            orderTableRepo.flush();
        }
    }

    private void closeMergedSourceOrder(OrderEntity srcOrder, String masterOrderCode, Instant now) {
        srcOrder.setStatus("CANCELLED");
        srcOrder.setTotalAmount(0L);
        srcOrder.setClosedAt(now);
        srcOrder.setUpdatedAt(now);
        String mergeNote = "Đã gộp vào đơn " + (masterOrderCode != null ? masterOrderCode : "");
        String existingNotes = srcOrder.getCustomerNotes();
        srcOrder.setCustomerNotes(existingNotes != null && !existingNotes.isBlank()
                ? existingNotes + " | " + mergeNote
                : mergeNote);
        orderRepository.save(srcOrder);
    }

    private String buildOperationFingerprint(String opType, UUID primaryId, Collection<UUID> memberIds) {
        String sortedMembers = memberIds.stream()
                .sorted()
                .map(UUID::toString)
                .collect(Collectors.joining(","));
        return opType + ":" + primaryId + ":" + sortedMembers;
    }

    private PosTableOperationRepository getPosTableOperationRepository() {
        return posTableOperationRepositoryProvider != null
                ? posTableOperationRepositoryProvider.getIfAvailable()
                : null;
    }

    private ObjectMapper getObjectMapper() {
        ObjectMapper mapper = objectMapperProvider != null
                ? objectMapperProvider.getIfAvailable()
                : null;
        return mapper != null ? mapper : FALLBACK_OBJECT_MAPPER;
    }

    private Optional<List<OrderDtos.TableResponse>> findIdempotentReplay(
            PosTableOperationRepository opRepo,
            String idempotencyKey,
            String expectedOpType,
            String expectedFingerprint
    ) {
        if (opRepo == null || idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }
        Optional<PosTableOperationEntity> existingOpt = opRepo.findByIdempotencyKey(idempotencyKey);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }
        PosTableOperationEntity existing = existingOpt.get();
        if (!expectedOpType.equalsIgnoreCase(existing.getOperationType())
                || !expectedFingerprint.equals(existing.getRequestFingerprint())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Khóa chống trùng lặp (idempotencyKey) đã được sử dụng cho một thao tác gộp/tách bàn khác.");
        }
        try {
            List<OrderDtos.TableResponse> saved = getObjectMapper().readValue(
                    existing.getResponsePayload(),
                    new TypeReference<List<OrderDtos.TableResponse>>() {}
            );
            return Optional.of(saved);
        } catch (Exception ex) {
            log.warn("Không thể giải mã responsePayload idempotency {}, fallback tải getAllTables(): {}", idempotencyKey, ex.getMessage());
            return Optional.of(getAllTables());
        }
    }

    private void recordIdempotentOperation(
            PosTableOperationRepository opRepo,
            String idempotencyKey,
            String opType,
            String fingerprint,
            UUID masterTableId,
            UUID masterOrderId,
            List<OrderDtos.TableResponse> response,
            Instant now
    ) {
        if (opRepo == null || idempotencyKey == null || idempotencyKey.isBlank()) {
            return;
        }
        String payloadJson;
        try {
            payloadJson = getObjectMapper().writeValueAsString(response);
        } catch (Exception ex) {
            log.warn("Không thể serialize responsePayload cho idempotency {}: {}", idempotencyKey, ex.getMessage());
            payloadJson = "[]";
        }
        PosTableOperationEntity op = PosTableOperationEntity.builder()
                .id(UUID.randomUUID())
                .idempotencyKey(idempotencyKey)
                .operationType(opType)
                .requestFingerprint(fingerprint)
                .masterTableId(masterTableId)
                .masterOrderId(masterOrderId)
                .responsePayload(payloadJson)
                .createdAt(now)
                .updatedAt(now)
                .build();
        opRepo.saveAndFlush(op);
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
                mergedMemberTables,
                null,
                parseLayoutCoordinates(t.getLayoutCoordinates())
        );
    }

    private OrderDtos.TableLayoutCoordinates parseLayoutCoordinates(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return OrderDtos.TableLayoutCoordinates.defaultCoordinates();
        }
        try {
            ObjectMapper mapper = objectMapperProvider != null && objectMapperProvider.getIfAvailable() != null
                    ? objectMapperProvider.getIfAvailable()
                    : FALLBACK_OBJECT_MAPPER;
            OrderDtos.TableLayoutCoordinates parsed = mapper.readValue(rawJson, OrderDtos.TableLayoutCoordinates.class);
            if (parsed == null) {
                return OrderDtos.TableLayoutCoordinates.defaultCoordinates();
            }
            return new OrderDtos.TableLayoutCoordinates(
                    parsed.x() != null ? parsed.x() : 0,
                    parsed.y() != null ? parsed.y() : 0,
                    parsed.width() != null && parsed.width() > 0 ? parsed.width() : 80,
                    parsed.height() != null && parsed.height() > 0 ? parsed.height() : 80,
                    parsed.shape() != null && !parsed.shape().isBlank() ? parsed.shape().toUpperCase(Locale.ROOT) : "RECTANGLE",
                    parsed.rotation() != null ? parsed.rotation() : 0
            );
        } catch (Exception ex) {
            log.warn("Không thể parse layout_coordinates JSON '{}': {}", rawJson, ex.getMessage());
            return OrderDtos.TableLayoutCoordinates.defaultCoordinates();
        }
    }
}
