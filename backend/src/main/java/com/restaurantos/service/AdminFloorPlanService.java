package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.dto.AdminFloorPlanDtos;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.entity.DiningZoneEntity;
import com.restaurantos.entity.RestaurantTableEntity;
import com.restaurantos.enums.ReservationStatus;
import com.restaurantos.enums.TableStatus;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.DiningZoneRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.RestaurantTableRepository;
import com.restaurantos.repository.TableReservationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Service quản lý & thiết kế sơ đồ bàn 2.5D và phân khu (UC_MGR_02).
 */
@Slf4j
@Service
public class AdminFloorPlanService {

    private static final Set<String> ALLOWED_SHAPES = Set.of("RECTANGLE", "CIRCLE", "ROUND_VIP", "SQUARE");
    private static final List<ReservationStatus> ACTIVE_RESERVATION_STATUSES = List.of(
            ReservationStatus.PENDING,
            ReservationStatus.CONFIRMED,
            ReservationStatus.SEATED
    );
    private static final String TOKEN_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final ObjectMapper FALLBACK_MAPPER = new ObjectMapper();

    private final DiningZoneRepository diningZoneRepository;
    private final RestaurantTableRepository restaurantTableRepository;
    private final OrderRepository orderRepository;
    private final TableReservationRepository tableReservationRepository;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    private final ObjectProvider<ObjectMapper> objectMapperProvider;
    private final ObjectProvider<TableService> tableServiceProvider;

    public AdminFloorPlanService(
            DiningZoneRepository diningZoneRepository,
            RestaurantTableRepository restaurantTableRepository,
            OrderRepository orderRepository,
            TableReservationRepository tableReservationRepository,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider
    ) {
        this(
                diningZoneRepository,
                restaurantTableRepository,
                orderRepository,
                tableReservationRepository,
                messagingTemplateProvider,
                objectMapperProvider,
                null
        );
    }

    @Autowired
    public AdminFloorPlanService(
            DiningZoneRepository diningZoneRepository,
            RestaurantTableRepository restaurantTableRepository,
            OrderRepository orderRepository,
            TableReservationRepository tableReservationRepository,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            ObjectProvider<TableService> tableServiceProvider
    ) {
        this.diningZoneRepository = diningZoneRepository;
        this.restaurantTableRepository = restaurantTableRepository;
        this.orderRepository = orderRepository;
        this.tableReservationRepository = tableReservationRepository;
        this.messagingTemplateProvider = messagingTemplateProvider;
        this.objectMapperProvider = objectMapperProvider;
        this.tableServiceProvider = tableServiceProvider;
    }

    // ─── Zones CRUD ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<AdminFloorPlanDtos.AdminZoneResponse> listZones() {
        List<DiningZoneEntity> zones = diningZoneRepository.findAllByOrderByDisplayOrderAsc();
        Map<UUID, Long> countByZoneId = new HashMap<>();
        for (RestaurantTableEntity table : restaurantTableRepository.findAll()) {
            if (table.getZone() != null && table.getZone().getId() != null) {
                countByZoneId.merge(table.getZone().getId(), 1L, Long::sum);
            }
        }
        return zones.stream()
                .map(z -> new AdminFloorPlanDtos.AdminZoneResponse(
                        z.getId(),
                        z.getName(),
                        z.getDisplayOrder(),
                        countByZoneId.getOrDefault(z.getId(), 0L)
                ))
                .toList();
    }

    @Transactional
    public AdminFloorPlanDtos.AdminZoneResponse createZone(AdminFloorPlanDtos.CreateZoneRequest request) {
        String normalizedName = request.name().trim();
        if (diningZoneRepository.existsByNameIgnoreCase(normalizedName)) {
            throw BusinessException.conflict("ZONE_NAME_DUPLICATE", "Tên khu vực đã tồn tại: " + normalizedName);
        }

        int displayOrder = request.displayOrder() != null
                ? request.displayOrder()
                : diningZoneRepository.findAllByOrderByDisplayOrderAsc().size() + 1;

        DiningZoneEntity entity = DiningZoneEntity.builder()
                .name(normalizedName)
                .displayOrder(displayOrder)
                .build();
        DiningZoneEntity saved;
        try {
            saved = diningZoneRepository.save(entity);
            diningZoneRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw BusinessException.conflict("ZONE_NAME_DUPLICATE", "Tên khu vực đã tồn tại: " + normalizedName);
        }

        publishFloorPlanEventAfterCommit("FLOOR_PLAN_UPDATED", List.of());
        return new AdminFloorPlanDtos.AdminZoneResponse(saved.getId(), saved.getName(), saved.getDisplayOrder(), 0L);
    }

    @Transactional
    public AdminFloorPlanDtos.AdminZoneResponse updateZone(UUID zoneId, AdminFloorPlanDtos.UpdateZoneRequest request) {
        DiningZoneEntity zone = diningZoneRepository.findById(zoneId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khu vực: " + zoneId));

        String normalizedName = request.name().trim();
        if (diningZoneRepository.existsByNameIgnoreCaseAndIdNot(normalizedName, zoneId)) {
            throw BusinessException.conflict("ZONE_NAME_DUPLICATE", "Tên khu vực đã tồn tại: " + normalizedName);
        }

        zone.setName(normalizedName);
        if (request.displayOrder() != null) {
            zone.setDisplayOrder(request.displayOrder());
        }
        DiningZoneEntity saved;
        try {
            saved = diningZoneRepository.save(zone);
            diningZoneRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw BusinessException.conflict("ZONE_NAME_DUPLICATE", "Tên khu vực đã tồn tại: " + normalizedName);
        }
        long tableCount = restaurantTableRepository.countByZone_Id(zoneId);

        publishFloorPlanEventAfterCommit("FLOOR_PLAN_UPDATED", List.of());
        return new AdminFloorPlanDtos.AdminZoneResponse(saved.getId(), saved.getName(), saved.getDisplayOrder(), tableCount);
    }

    @Transactional
    public void deleteZone(UUID zoneId) {
        DiningZoneEntity zone = diningZoneRepository.findById(zoneId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khu vực: " + zoneId));

        if (restaurantTableRepository.existsByZone_Id(zoneId)) {
            throw BusinessException.conflict(
                    "ZONE_NOT_EMPTY",
                    "Không thể xóa khu vực '" + zone.getName() + "' vì vẫn còn bàn ăn thuộc khu vực này."
            );
        }

        diningZoneRepository.delete(zone);
        publishFloorPlanEventAfterCommit("FLOOR_PLAN_UPDATED", List.of());
    }

    // ─── Tables CRUD & Layout ─────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<OrderDtos.TableResponse> listTables() {
        Map<UUID, String> qrByTableId = new HashMap<>();
        List<RestaurantTableEntity> allEntities = restaurantTableRepository.findAll();
        for (RestaurantTableEntity entity : allEntities) {
            if (entity.getId() != null) {
                qrByTableId.put(entity.getId(), entity.getQrCodeToken());
            }
        }

        TableService tableService = tableServiceProvider != null ? tableServiceProvider.getIfAvailable() : null;
        if (tableService != null) {
            return tableService.getAllTables().stream()
                    .map(t -> new OrderDtos.TableResponse(
                            t.id(),
                            t.tableNumber(),
                            t.capacity(),
                            t.status(),
                            t.currentOrderId(),
                            t.zoneId(),
                            t.zoneName(),
                            t.occupiedAt(),
                            t.mergedIntoTableId(),
                            t.mergedIntoTableNumber(),
                            t.mergedMemberTables(),
                            qrByTableId.get(t.id()),
                            t.layoutCoordinates()
                    ))
                    .toList();
        }

        return allEntities.stream()
                .map(t -> toTableResponse(t, parseCoordinates(t.getLayoutCoordinates())))
                .toList();
    }

    @Transactional
    public OrderDtos.TableResponse createTable(AdminFloorPlanDtos.CreateTableRequest request) {
        String normalizedNumber = request.tableNumber().trim();
        if (restaurantTableRepository.existsByTableNumberIgnoreCase(normalizedNumber)) {
            throw BusinessException.conflict("TABLE_NUMBER_DUPLICATE", "Mã bàn đã tồn tại: " + normalizedNumber);
        }

        DiningZoneEntity zone = diningZoneRepository.findById(request.zoneId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khu vực: " + request.zoneId()));

        OrderDtos.TableLayoutCoordinates coords = sanitizeCoordinates(request.layoutCoordinates());
        String qrToken = generateUniqueQrToken();

        RestaurantTableEntity entity = RestaurantTableEntity.builder()
                .zone(zone)
                .tableNumber(normalizedNumber)
                .qrCodeToken(qrToken)
                .capacity(request.capacity())
                .status(TableStatus.VACANT)
                .layoutCoordinates(serializeCoordinates(coords))
                .build();

        RestaurantTableEntity saved;
        try {
            saved = restaurantTableRepository.save(entity);
            restaurantTableRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw BusinessException.conflict("TABLE_NUMBER_DUPLICATE", "Mã bàn đã tồn tại: " + normalizedNumber);
        }
        publishFloorPlanEventAfterCommit("FLOOR_PLAN_UPDATED", List.of(saved.getId()));
        return toTableResponse(saved, coords);
    }

    @Transactional
    public OrderDtos.TableResponse updateTable(UUID tableId, AdminFloorPlanDtos.UpdateTableRequest request) {
        RestaurantTableEntity table = restaurantTableRepository.findById(tableId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bàn: " + tableId));

        String normalizedNumber = request.tableNumber().trim();
        if (restaurantTableRepository.existsByTableNumberIgnoreCaseAndIdNot(normalizedNumber, tableId)) {
            throw BusinessException.conflict("TABLE_NUMBER_DUPLICATE", "Mã bàn đã tồn tại: " + normalizedNumber);
        }

        DiningZoneEntity zone = diningZoneRepository.findById(request.zoneId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khu vực: " + request.zoneId()));

        table.setTableNumber(normalizedNumber);
        table.setZone(zone);
        table.setCapacity(request.capacity());

        OrderDtos.TableLayoutCoordinates coords = request.layoutCoordinates() != null
                ? sanitizeCoordinates(request.layoutCoordinates())
                : parseCoordinates(table.getLayoutCoordinates());
        table.setLayoutCoordinates(serializeCoordinates(coords));

        RestaurantTableEntity saved;
        try {
            saved = restaurantTableRepository.save(table);
            restaurantTableRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw BusinessException.conflict("TABLE_NUMBER_DUPLICATE", "Mã bàn đã tồn tại: " + normalizedNumber);
        }
        publishFloorPlanEventAfterCommit("FLOOR_PLAN_UPDATED", List.of(saved.getId()));
        return toTableResponse(saved, coords);
    }

    @Transactional
    public void deleteTable(UUID tableId) {
        RestaurantTableEntity table = restaurantTableRepository.findById(tableId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bàn: " + tableId));

        if (table.getStatus() != TableStatus.VACANT) {
            throw BusinessException.conflict(
                    "TABLE_IN_USE",
                    "Chỉ được xóa bàn đang ở trạng thái Trống (VACANT). Bàn '" + table.getTableNumber() + "' hiện đang là " + table.getStatus() + "."
            );
        }

        if (orderRepository.existsByTableId(tableId)) {
            throw BusinessException.conflict(
                    "TABLE_HAS_ORDERS",
                    "Không thể xóa bàn '" + table.getTableNumber() + "' vì bàn đã phát sinh lịch sử đơn hàng."
            );
        }

        if (tableReservationRepository.existsByTable_IdAndStatusIn(tableId, ACTIVE_RESERVATION_STATUSES)) {
            throw BusinessException.conflict(
                    "TABLE_HAS_ACTIVE_RESERVATIONS",
                    "Không thể xóa bàn '" + table.getTableNumber() + "' vì đang có lịch đặt bàn hoạt động."
            );
        }

        try {
            restaurantTableRepository.delete(table);
            restaurantTableRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw BusinessException.conflict(
                    "TABLE_REFERENCED",
                    "Không thể xóa bàn '" + table.getTableNumber() + "' vì đang được tham chiếu bởi dữ liệu vận hành."
            );
        }

        publishFloorPlanEventAfterCommit("FLOOR_PLAN_UPDATED", List.of(tableId));
    }

    @Transactional
    public OrderDtos.TableResponse regenerateQrToken(UUID tableId) {
        RestaurantTableEntity table = restaurantTableRepository.findById(tableId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bàn: " + tableId));

        table.setQrCodeToken(generateUniqueQrToken());
        RestaurantTableEntity saved = restaurantTableRepository.save(table);
        publishFloorPlanEventAfterCommit("FLOOR_PLAN_UPDATED", List.of(saved.getId()));
        return toTableResponse(saved, parseCoordinates(saved.getLayoutCoordinates()));
    }

    @Transactional
    public List<OrderDtos.TableResponse> batchUpdateLayout(AdminFloorPlanDtos.BatchUpdateTableLayoutRequest request) {
        Set<UUID> seenTableIds = new HashSet<>();
        Set<UUID> requestedZoneIds = new HashSet<>();
        for (AdminFloorPlanDtos.TableLayoutItem item : request.tables()) {
            if (!seenTableIds.add(item.tableId())) {
                throw BusinessException.badRequest("DUPLICATE_TABLE_IN_LAYOUT", "Danh sách cập nhật bị trùng tableId: " + item.tableId());
            }
            if (item.zoneId() != null) {
                requestedZoneIds.add(item.zoneId());
            }
        }

        Map<UUID, RestaurantTableEntity> tablesById = new HashMap<>();
        for (RestaurantTableEntity table : restaurantTableRepository.findAllById(seenTableIds)) {
            tablesById.put(table.getId(), table);
        }
        if (tablesById.size() != seenTableIds.size()) {
            UUID missingId = seenTableIds.stream().filter(id -> !tablesById.containsKey(id)).findFirst().orElse(null);
            throw new ResourceNotFoundException("Không tìm thấy bàn trong danh sách cập nhật layout: " + missingId);
        }

        Map<UUID, DiningZoneEntity> zonesById = new HashMap<>();
        if (!requestedZoneIds.isEmpty()) {
            for (DiningZoneEntity zone : diningZoneRepository.findAllById(requestedZoneIds)) {
                zonesById.put(zone.getId(), zone);
            }
            if (zonesById.size() != requestedZoneIds.size()) {
                UUID missingZone = requestedZoneIds.stream().filter(id -> !zonesById.containsKey(id)).findFirst().orElse(null);
                throw new ResourceNotFoundException("Không tìm thấy khu vực: " + missingZone);
            }
        }

        List<RestaurantTableEntity> toSave = new ArrayList<>();
        Map<UUID, OrderDtos.TableLayoutCoordinates> sanitizedMap = new HashMap<>();
        List<UUID> affectedIds = new ArrayList<>();

        for (AdminFloorPlanDtos.TableLayoutItem item : request.tables()) {
            RestaurantTableEntity table = tablesById.get(item.tableId());
            OrderDtos.TableLayoutCoordinates coords = sanitizeCoordinates(item.layoutCoordinates());
            table.setLayoutCoordinates(serializeCoordinates(coords));
            if (item.zoneId() != null) {
                table.setZone(zonesById.get(item.zoneId()));
            }
            toSave.add(table);
            sanitizedMap.put(table.getId(), coords);
            affectedIds.add(table.getId());
        }

        List<RestaurantTableEntity> savedList = restaurantTableRepository.saveAll(toSave);
        publishFloorPlanEventAfterCommit("LAYOUT_UPDATED", affectedIds);

        return savedList.stream()
                .map(t -> toTableResponse(t, sanitizedMap.getOrDefault(t.getId(), parseCoordinates(t.getLayoutCoordinates()))))
                .toList();
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private OrderDtos.TableLayoutCoordinates sanitizeCoordinates(OrderDtos.TableLayoutCoordinates raw) {
        if (raw == null) {
            return OrderDtos.TableLayoutCoordinates.defaultCoordinates();
        }
        int x = raw.x() != null ? raw.x() : 0;
        int y = raw.y() != null ? raw.y() : 0;
        int width = raw.width() != null ? raw.width() : 80;
        int height = raw.height() != null ? raw.height() : 80;
        int rotation = raw.rotation() != null ? raw.rotation() : 0;
        String shape = raw.shape() != null && !raw.shape().isBlank()
                ? raw.shape().trim().toUpperCase(Locale.ROOT)
                : "RECTANGLE";

        if (x < 0 || x > 5000 || y < 0 || y > 5000) {
            throw BusinessException.badRequest("INVALID_COORDINATES", "Tọa độ x, y phải nằm trong khoảng [0, 5000]");
        }
        if (width < 40 || width > 400 || height < 40 || height > 400) {
            throw BusinessException.badRequest("INVALID_DIMENSIONS", "Kích thước width, height phải nằm trong khoảng [40, 400]");
        }
        if (!ALLOWED_SHAPES.contains(shape)) {
            throw BusinessException.badRequest("INVALID_TABLE_SHAPE", "Hình dáng bàn không hợp lệ: " + shape + ". Cho phép: " + ALLOWED_SHAPES);
        }
        int normalizedRotation = ((rotation % 360) + 360) % 360;
        return new OrderDtos.TableLayoutCoordinates(x, y, width, height, shape, normalizedRotation);
    }

    private String serializeCoordinates(OrderDtos.TableLayoutCoordinates coords) {
        try {
            return getObjectMapper().writeValueAsString(coords);
        } catch (Exception ex) {
            throw BusinessException.badRequest("LAYOUT_SERIALIZATION_ERROR", "Không thể tuần tự hóa tọa độ bàn");
        }
    }

    private OrderDtos.TableLayoutCoordinates parseCoordinates(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return OrderDtos.TableLayoutCoordinates.defaultCoordinates();
        }
        try {
            OrderDtos.TableLayoutCoordinates parsed = getObjectMapper().readValue(rawJson, OrderDtos.TableLayoutCoordinates.class);
            return parsed != null ? sanitizeCoordinates(parsed) : OrderDtos.TableLayoutCoordinates.defaultCoordinates();
        } catch (Exception ex) {
            log.warn("Không thể parse layout_coordinates JSON '{}': {}", rawJson, ex.getMessage());
            return OrderDtos.TableLayoutCoordinates.defaultCoordinates();
        }
    }

    private ObjectMapper getObjectMapper() {
        ObjectMapper bean = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        return bean != null ? bean : FALLBACK_MAPPER;
    }

    private String generateUniqueQrToken() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder sb = new StringBuilder("TBL-");
            for (int i = 0; i < 10; i++) {
                sb.append(TOKEN_ALPHABET.charAt(SECURE_RANDOM.nextInt(TOKEN_ALPHABET.length())));
            }
            String candidate = sb.toString();
            if (!restaurantTableRepository.existsByQrCodeToken(candidate)) {
                return candidate;
            }
        }
        return "TBL-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    }

    private OrderDtos.TableResponse toTableResponse(RestaurantTableEntity entity, OrderDtos.TableLayoutCoordinates coords) {
        UUID zoneId = entity.getZone() != null ? entity.getZone().getId() : null;
        String zoneName = entity.getZone() != null ? entity.getZone().getName() : null;
        return new OrderDtos.TableResponse(
                entity.getId(),
                entity.getTableNumber(),
                entity.getCapacity(),
                entity.getStatus() != null ? entity.getStatus().name() : TableStatus.VACANT.name(),
                entity.getCurrentOrderId(),
                zoneId,
                zoneName,
                entity.getOccupiedAt(),
                null,
                null,
                null,
                entity.getQrCodeToken(),
                coords
        );
    }

    private void publishFloorPlanEventAfterCommit(String eventType, List<UUID> affectedTableIds) {
        SimpMessagingTemplate template = messagingTemplateProvider != null
                ? messagingTemplateProvider.getIfAvailable()
                : null;
        if (template == null) {
            return;
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", eventType);
        payload.put("type", eventType);
        payload.put("affectedTableIds", affectedTableIds);
        payload.put("timestamp", Instant.now());

        Runnable sendAction = () -> {
            try {
                template.convertAndSend(TableService.POS_TABLES_TOPIC, payload);
            } catch (Exception ex) {
                log.warn("Không thể gửi STOMP event {} lên {}: {}", eventType, TableService.POS_TABLES_TOPIC, ex.getMessage());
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
}
