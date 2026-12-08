package com.restaurantos.service;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TableServiceTest {

    @Mock
    private TableRepository tableRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderItemRepository orderItemRepository;

    @Mock
    private OrderTableRepository orderTableRepository;

    @Mock
    private PosTableOperationRepository posTableOperationRepository;

    @Mock
    private DiningZoneRepository diningZoneRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private ObjectProvider<OrderTableRepository> orderTableRepositoryProvider;

    @Mock
    private ObjectProvider<PosTableOperationRepository> posTableOperationRepositoryProvider;

    @Mock
    private ObjectProvider<DiningZoneRepository> diningZoneRepositoryProvider;

    @Mock
    private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    @Mock
    private ObjectProvider<ObjectMapper> objectMapperProvider;

    private ObjectMapper objectMapper;
    private TableService tableService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        lenient().when(orderTableRepositoryProvider.getIfAvailable()).thenReturn(orderTableRepository);
        lenient().when(posTableOperationRepositoryProvider.getIfAvailable()).thenReturn(posTableOperationRepository);
        lenient().when(diningZoneRepositoryProvider.getIfAvailable()).thenReturn(diningZoneRepository);
        lenient().when(messagingTemplateProvider.getIfAvailable()).thenReturn(messagingTemplate);
        lenient().when(objectMapperProvider.getIfAvailable()).thenReturn(objectMapper);
        lenient().when(posTableOperationRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        lenient().when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(orderItemRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(orderTableRepository.save(any(OrderTableEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        tableService = new TableService(
                tableRepository,
                orderRepository,
                orderItemRepository,
                orderTableRepositoryProvider,
                posTableOperationRepositoryProvider,
                diningZoneRepositoryProvider,
                messagingTemplateProvider,
                objectMapperProvider
        );
    }

    @Test
    void getAllTables_mapsZonesAndActiveOrders() {
        UUID zoneId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Instant openedAt = Instant.now().minusSeconds(600);

        DiningZoneEntity zone = DiningZoneEntity.builder()
                .id(zoneId)
                .name("Tầng 2 - Phòng VIP")
                .displayOrder(2)
                .build();

        TableEntity table = TableEntity.builder()
                .id(tableId)
                .tableNumber("Bàn 07")
                .capacity(4)
                .status("SERVING")
                .zoneId(zoneId)
                .build();

        OrderEntity activeOrder = OrderEntity.builder()
                .id(orderId)
                .tableId(tableId)
                .status("PLACED")
                .openedAt(openedAt)
                .build();

        when(tableRepository.findAll()).thenReturn(List.of(table));
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(activeOrder));
        when(diningZoneRepository.findAll()).thenReturn(List.of(zone));
        when(orderTableRepository.findByIsActiveTrue()).thenReturn(List.of());

        List<OrderDtos.TableResponse> results = tableService.getAllTables();

        assertThat(results).hasSize(1);
        OrderDtos.TableResponse res = results.get(0);
        assertThat(res.id()).isEqualTo(tableId);
        assertThat(res.tableNumber()).isEqualTo("Bàn 07");
        assertThat(res.status()).isEqualTo("SERVING");
        assertThat(res.currentOrderId()).isEqualTo(orderId);
        assertThat(res.zoneName()).isEqualTo("Tầng 2 - Phòng VIP");
        assertThat(res.occupiedAt()).isEqualTo(openedAt);
    }

    @Test
    @SuppressWarnings("unchecked")
    void updateTableStatus_validStatus_updatesDbAndPublishesStompEvent() {
        UUID zoneId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();

        TableEntity table = TableEntity.builder()
                .id(tableId)
                .tableNumber("Bàn 02")
                .capacity(4)
                .status("CLEANING")
                .zoneId(zoneId)
                .build();

        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
        when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of());
        when(diningZoneRepository.findById(zoneId)).thenReturn(Optional.empty());
        when(tableRepository.updateStatusIfMatches(eq(tableId), eq("CLEANING"), eq("VACANT"), any(), any(Instant.class)))
                .thenReturn(1);

        OrderDtos.TableResponse updated = tableService.updateTableStatus(tableId, "vacant");

        assertThat(updated.status()).isEqualTo("VACANT");

        ArgumentCaptor<Map<String, Object>> eventCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/pos/tables"), eventCaptor.capture());
        assertThat(eventCaptor.getValue()).containsEntry("eventType", "TABLE_STATUS_UPDATED");
        assertThat(eventCaptor.getValue()).containsEntry("type", "TABLE_STATUS_CHANGED");
        assertThat(eventCaptor.getValue()).containsEntry("status", "VACANT");
        assertThat(eventCaptor.getValue()).containsEntry("tableStatus", "VACANT");
    }

    @Test
    void updateTableStatus_invalidStatus_throwsBadRequest() {
        UUID tableId = UUID.randomUUID();
        assertThatThrownBy(() -> tableService.updateTableStatus(tableId, "INVALID_STATE"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void updateTableStatus_nullOrBlankStatus_throwsBadRequest() {
        UUID tableId = UUID.randomUUID();
        assertThatThrownBy(() -> tableService.updateTableStatus(tableId, null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> tableService.updateTableStatus(tableId, "   "))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void updateTableStatus_nonExistentTable_throwsNotFound() {
        UUID tableId = UUID.randomUUID();
        when(tableRepository.findById(tableId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> tableService.updateTableStatus(tableId, "VACANT"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @SuppressWarnings("unchecked")
    void mergeTables_vacantMemberIntoOccupiedMaster_persistsLinksLocksTablesAndSavesIdempotency() {
        UUID zoneId = UUID.randomUUID();
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID masterOrderId = UUID.randomUUID();

        TableEntity masterTable = TableEntity.builder()
                .id(masterId)
                .tableNumber("Bàn 04")
                .capacity(6)
                .status("SERVING")
                .zoneId(zoneId)
                .build();

        TableEntity memberTable = TableEntity.builder()
                .id(memberId)
                .tableNumber("Bàn 06")
                .capacity(4)
                .status("VACANT")
                .zoneId(zoneId)
                .build();

        OrderEntity masterOrder = OrderEntity.builder()
                .id(masterOrderId)
                .tableId(masterId)
                .orderCode("ORD-MASTER01")
                .status("PLACED")
                .totalAmount(250000L)
                .openedAt(Instant.now())
                .build();

        OrderItemEntity masterItem = OrderItemEntity.builder()
                .id(UUID.randomUUID())
                .orderId(masterOrderId)
                .dishId(UUID.randomUUID())
                .portionId(UUID.randomUUID())
                .dishNameSnapshot("Phở Bò")
                .portionNameSnapshot("Đặc biệt")
                .quantity(2)
                .unitPrice(125000L)
                .status("SERVED")
                .isExpedited(false)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(masterTable, memberTable));
        when(orderTableRepository.findByTableIdAndIsActiveTrue(masterId)).thenReturn(Optional.empty());
        when(orderTableRepository.findByTableIdAndIsActiveTrue(memberId)).thenReturn(Optional.empty());
        when(orderRepository.findByTableIdAndStatusIn(eq(masterId), any())).thenReturn(List.of(masterOrder));
        when(orderRepository.findByTableIdAndStatusIn(eq(memberId), any())).thenReturn(List.of());
        when(orderRepository.findByIdForUpdate(masterOrderId)).thenReturn(Optional.of(masterOrder));
        when(orderItemRepository.findByOrderIdIn(eq(List.of(masterOrderId)))).thenReturn(List.of(masterItem));
        when(orderTableRepository.findByOrderIdAndTableId(eq(masterOrderId), any())).thenReturn(Optional.empty());

        OrderTableEntity primaryLink = OrderTableEntity.builder()
                .id(UUID.randomUUID())
                .orderId(masterOrderId)
                .tableId(masterId)
                .isPrimary(true)
                .isActive(true)
                .mergedAt(Instant.now())
                .build();
        OrderTableEntity memberLink = OrderTableEntity.builder()
                .id(UUID.randomUUID())
                .orderId(masterOrderId)
                .tableId(memberId)
                .isPrimary(false)
                .isActive(true)
                .mergedAt(Instant.now())
                .build();

        when(tableRepository.findAll()).thenReturn(List.of(masterTable, memberTable));
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(masterOrder));
        when(diningZoneRepository.findAll()).thenReturn(List.of());
        when(orderTableRepository.findByIsActiveTrue()).thenReturn(List.of(primaryLink, memberLink));

        OrderDtos.MergeTablesRequest req = new OrderDtos.MergeTablesRequest(
                List.of(memberId),
                masterId,
                "idem-merge-01"
        );

        List<OrderDtos.TableResponse> tables = tableService.mergeTables(req);

        assertThat(memberTable.getStatus()).isEqualTo("SERVING");
        assertThat(masterOrder.getTotalAmount()).isEqualTo(250000L);
        assertThat(tables).hasSize(2);

        // Xác minh đường ghi thực sự gọi lock, save order_tables (primary + member), flush và ghi nhận idempotency
        verify(tableRepository).findAllByIdInOrderByIdAscForUpdate(any());
        ArgumentCaptor<OrderTableEntity> linkCaptor = ArgumentCaptor.forClass(OrderTableEntity.class);
        verify(orderTableRepository, atLeastOnce()).save(linkCaptor.capture());
        assertThat(linkCaptor.getAllValues())
                .anyMatch(l -> l.getTableId().equals(masterId) && Boolean.TRUE.equals(l.getIsPrimary()) && Boolean.TRUE.equals(l.getIsActive()))
                .anyMatch(l -> l.getTableId().equals(memberId) && Boolean.FALSE.equals(l.getIsPrimary()) && Boolean.TRUE.equals(l.getIsActive()));
        verify(orderTableRepository, atLeastOnce()).flush();
        verify(posTableOperationRepository).saveAndFlush(any(PosTableOperationEntity.class));

        OrderDtos.TableResponse masterRes = tables.stream().filter(t -> t.id().equals(masterId)).findFirst().orElseThrow();
        OrderDtos.TableResponse memberRes = tables.stream().filter(t -> t.id().equals(memberId)).findFirst().orElseThrow();
        assertThat(masterRes.mergedMemberTables()).hasSize(1);
        assertThat(masterRes.mergedMemberTables().get(0).tableId()).isEqualTo(memberId);
        assertThat(masterRes.mergedMemberTables().get(0).originalStatus()).isEqualTo("VACANT");
        assertThat(memberRes.mergedIntoTableId()).isEqualTo(masterId);
        assertThat(memberRes.mergedIntoTableNumber()).isEqualTo("Bàn 04");

        ArgumentCaptor<Map<String, Object>> eventCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/pos/tables"), eventCaptor.capture());
        assertThat(eventCaptor.getValue()).containsEntry("type", "TABLES_MERGED");
    }

    @Test
    void mergeTables_twoOccupiedTablesWithItems_movesItemsToMasterRecalculatesTotalAndClosesMemberOrder() {
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID masterOrderId = UUID.randomUUID();
        UUID memberOrderId = UUID.randomUUID();

        TableEntity masterTable = TableEntity.builder()
                .id(masterId).tableNumber("Bàn 04").capacity(6).status("SERVING").build();
        TableEntity memberTable = TableEntity.builder()
                .id(memberId).tableNumber("Bàn 06").capacity(4).status("SERVING").build();

        OrderEntity masterOrder = OrderEntity.builder()
                .id(masterOrderId).tableId(masterId).orderCode("ORD-M4").status("SERVED").totalAmount(250000L).openedAt(Instant.now().minusSeconds(600)).build();
        OrderEntity memberOrder = OrderEntity.builder()
                .id(memberOrderId).tableId(memberId).orderCode("ORD-M6").status("PLACED").totalAmount(190000L).openedAt(Instant.now().minusSeconds(300)).build();

        OrderItemEntity masterItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(masterOrderId).quantity(1).unitPrice(250000L).status("SERVED").createdAt(Instant.now()).updatedAt(Instant.now()).build();
        OrderItemEntity memberItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(memberOrderId).quantity(2).unitPrice(95000L).status("WAITING").createdAt(Instant.now()).updatedAt(Instant.now()).build();

        OrderTableEntity oldMemberLink = OrderTableEntity.builder()
                .id(UUID.randomUUID()).orderId(memberOrderId).tableId(memberId).isPrimary(true).isActive(true).mergedAt(Instant.now()).build();

        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(masterTable, memberTable));
        when(orderTableRepository.findByTableIdAndIsActiveTrue(masterId)).thenReturn(Optional.empty());
        when(orderTableRepository.findByTableIdAndIsActiveTrue(memberId)).thenReturn(Optional.of(oldMemberLink));
        when(orderTableRepository.findByOrderIdAndIsActiveTrue(memberOrderId)).thenReturn(List.of(oldMemberLink));
        when(orderRepository.findByTableIdAndStatusIn(eq(masterId), any())).thenReturn(List.of(masterOrder));
        when(orderRepository.findByTableIdAndStatusIn(eq(memberId), any())).thenReturn(List.of(memberOrder));
        when(orderRepository.findByIdForUpdate(masterOrderId)).thenReturn(Optional.of(masterOrder));
        when(orderItemRepository.findByOrderIdIn(anyList())).thenReturn(List.of(masterItem, memberItem));
        when(orderTableRepository.findByOrderIdAndTableId(eq(masterOrderId), any())).thenReturn(Optional.empty());

        when(tableRepository.findAll()).thenReturn(List.of(masterTable, memberTable));
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(masterOrder));
        when(diningZoneRepository.findAll()).thenReturn(List.of());
        when(orderTableRepository.findByIsActiveTrue()).thenReturn(List.of(
                OrderTableEntity.builder().id(UUID.randomUUID()).orderId(masterOrderId).tableId(masterId).isPrimary(true).isActive(true).build(),
                OrderTableEntity.builder().id(UUID.randomUUID()).orderId(masterOrderId).tableId(memberId).isPrimary(false).isActive(true).build()
        ));

        tableService.mergeTables(new OrderDtos.MergeTablesRequest(List.of(memberId), masterId, "idem-real-merge-01"));

        // Món của bàn phụ đã được chuyển sang đơn chính kèm vết sourceTableId & sourceOrderId
        assertThat(memberItem.getOrderId()).isEqualTo(masterOrderId);
        assertThat(memberItem.getSourceTableId()).isEqualTo(memberId);
        assertThat(memberItem.getSourceOrderId()).isEqualTo(memberOrderId);
        verify(orderItemRepository).saveAll(anyList());

        // Tổng tiền đơn chính được tính lại bằng số nguyên VND: 250000 + 190000 = 440000
        assertThat(masterOrder.getTotalAmount()).isEqualTo(440000L);
        assertThat(masterOrder.getStatus()).isEqualTo("PLACED"); // vì có món WAITING mới gộp sang

        // Đơn phụ cũ đã đóng sạch (CANCELLED, 0 VND) và liên kết cũ đã tắt trước khi đóng
        assertThat(oldMemberLink.getIsActive()).isFalse();
        assertThat(memberOrder.getStatus()).isEqualTo("CANCELLED");
        assertThat(memberOrder.getTotalAmount()).isEqualTo(0L);
        assertThat(memberOrder.getClosedAt()).isNotNull();
    }

    @Test
    void mergeTables_allTablesEmptyWithoutItems_throwsBadRequestAndNeverCreatesGhostOrder() {
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        TableEntity masterTable = TableEntity.builder().id(masterId).tableNumber("Bàn 01").status("VACANT").build();
        TableEntity memberTable = TableEntity.builder().id(memberId).tableNumber("Bàn 02").status("VACANT").build();

        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(masterTable, memberTable));
        when(orderTableRepository.findByTableIdAndIsActiveTrue(any())).thenReturn(Optional.empty());
        when(orderRepository.findByTableIdAndStatusIn(any(), any())).thenReturn(List.of());

        assertThatThrownBy(() -> tableService.mergeTables(
                new OrderDtos.MergeTablesRequest(List.of(memberId), masterId, "idem-empty-01")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        verify(orderRepository, never()).save(any());
        verify(orderTableRepository, never()).save(any());
    }

    @Test
    void mergeTables_validationAndConflictErrors_throwsExpectedHttpStatuses() {
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        // 400: thiếu idempotencyKey
        assertThatThrownBy(() -> tableService.mergeTables(
                new OrderDtos.MergeTablesRequest(List.of(memberId), masterId, "  ")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        // 400: sourceTableIds chỉ chứa chính targetTableId
        assertThatThrownBy(() -> tableService.mergeTables(
                new OrderDtos.MergeTablesRequest(List.of(masterId), masterId, "idem-self")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        // 404: không tìm thấy bàn chính
        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of());
        assertThatThrownBy(() -> tableService.mergeTables(
                new OrderDtos.MergeTablesRequest(List.of(memberId), masterId, "idem-404")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));

        // 409: bàn đang ở trạng thái BILLING
        TableEntity billingTable = TableEntity.builder().id(masterId).tableNumber("Bàn 04").status("BILLING").build();
        TableEntity vacantMember = TableEntity.builder().id(memberId).tableNumber("Bàn 05").status("VACANT").build();
        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(billingTable, vacantMember));
        assertThatThrownBy(() -> tableService.mergeTables(
                new OrderDtos.MergeTablesRequest(List.of(memberId), masterId, "idem-409")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void mergeTables_idempotencyReplay_returnsSavedResponseAndRejectsDifferentPayload() throws Exception {
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID otherMemberId = UUID.randomUUID();

        OrderDtos.TableResponse cachedTable = new OrderDtos.TableResponse(
                masterId, "Bàn 04", 6, "SERVING", UUID.randomUUID());
        String cachedJson = objectMapper.writeValueAsString(List.of(cachedTable));

        PosTableOperationEntity savedOp = PosTableOperationEntity.builder()
                .id(UUID.randomUUID())
                .idempotencyKey("idem-replay-merge")
                .operationType("MERGE")
                .requestFingerprint("MERGE:" + masterId + ":" + memberId)
                .masterTableId(masterId)
                .responsePayload(cachedJson)
                .build();

        when(posTableOperationRepository.findByIdempotencyKey("idem-replay-merge")).thenReturn(Optional.of(savedOp));

        // Replay cùng payload -> 200 trả kết quả đã lưu, không đụng DB ghi
        List<OrderDtos.TableResponse> replayed = tableService.mergeTables(
                new OrderDtos.MergeTablesRequest(List.of(memberId), masterId, "idem-replay-merge"));
        assertThat(replayed).hasSize(1);
        assertThat(replayed.get(0).id()).isEqualTo(masterId);
        verify(tableRepository, never()).findAllByIdInOrderByIdAscForUpdate(any());
        verify(orderTableRepository, never()).save(any());

        // Tái dùng cùng key cho bàn khác -> 409 CONFLICT
        assertThatThrownBy(() -> tableService.mergeTables(
                new OrderDtos.MergeTablesRequest(List.of(otherMemberId), masterId, "idem-replay-merge")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @SuppressWarnings("unchecked")
    void splitMergedTables_detachesMemberWithItems_restoresMemberOrderAndRecalculatesBothTotals() {
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID masterOrderId = UUID.randomUUID();

        TableEntity masterTable = TableEntity.builder()
                .id(masterId).tableNumber("Bàn 04").capacity(6).status("SERVING").build();
        TableEntity memberTable = TableEntity.builder()
                .id(memberId).tableNumber("Bàn 06").capacity(4).status("SERVING").build();

        OrderEntity masterOrder = OrderEntity.builder()
                .id(masterOrderId).tableId(masterId).orderCode("ORD-M4").status("PLACED").totalAmount(440000L).openedAt(Instant.now().minusSeconds(600)).build();

        OrderItemEntity masterItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(masterOrderId).quantity(1).unitPrice(250000L).status("SERVED").createdAt(Instant.now().minusSeconds(500)).updatedAt(Instant.now()).build();
        OrderItemEntity memberItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(masterOrderId).sourceTableId(memberId).quantity(2).unitPrice(95000L).status("WAITING").createdAt(Instant.now().minusSeconds(200)).updatedAt(Instant.now()).build();

        OrderTableEntity primaryLink = OrderTableEntity.builder()
                .id(UUID.randomUUID()).orderId(masterOrderId).tableId(masterId).isPrimary(true).isActive(true).mergedAt(Instant.now()).build();
        OrderTableEntity memberLink = OrderTableEntity.builder()
                .id(UUID.randomUUID()).orderId(masterOrderId).tableId(memberId).isPrimary(false).isActive(true).mergedAt(Instant.now()).build();

        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(masterTable, memberTable));
        when(orderTableRepository.findByTableIdAndIsActiveTrue(masterId)).thenReturn(Optional.of(primaryLink));
        when(orderTableRepository.findByOrderIdAndIsActiveTrue(masterOrderId))
                .thenReturn(List.of(primaryLink, memberLink))
                .thenReturn(List.of(primaryLink));
        when(orderRepository.findByIdForUpdate(masterOrderId)).thenReturn(Optional.of(masterOrder));
        when(orderItemRepository.findByOrderId(masterOrderId)).thenReturn(List.of(masterItem, memberItem));
        when(orderTableRepository.findByOrderIdAndTableId(any(), eq(memberId))).thenReturn(Optional.empty());

        when(tableRepository.findAll()).thenReturn(List.of(masterTable, memberTable));
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(masterOrder));
        when(diningZoneRepository.findAll()).thenReturn(List.of());
        when(orderTableRepository.findByIsActiveTrue()).thenReturn(List.of(primaryLink));

        tableService.splitMergedTables(new OrderDtos.SplitMergedTablesRequest(
                masterId, List.of(memberId), "idem-split-with-items"));

        // Liên kết thành viên đã tắt và flush trước khi tạo đơn mới
        assertThat(memberLink.getIsActive()).isFalse();
        verify(orderTableRepository, atLeastOnce()).flush();

        // Món của bàn phụ được trả về đơn mới của bàn phụ, xóa sourceTableId
        assertThat(memberItem.getOrderId()).isNotEqualTo(masterOrderId);
        assertThat(memberItem.getSourceTableId()).isNull();
        assertThat(memberTable.getStatus()).isEqualTo("SERVING");

        // Đơn khôi phục của bàn phụ có tổng tiền 190000 VND; đơn chính giảm về 250000 VND và chuyển SERVED
        ArgumentCaptor<OrderEntity> savedOrderCaptor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderRepository, atLeastOnce()).save(savedOrderCaptor.capture());
        assertThat(savedOrderCaptor.getAllValues())
                .anyMatch(o -> o.getTableId().equals(memberId) && Long.valueOf(190000L).equals(o.getTotalAmount()) && "PLACED".equals(o.getStatus()));
        assertThat(masterOrder.getTotalAmount()).isEqualTo(250000L);
        assertThat(masterOrder.getStatus()).isEqualTo("SERVED");

        verify(posTableOperationRepository).saveAndFlush(any(PosTableOperationEntity.class));
        ArgumentCaptor<Map<String, Object>> eventCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/pos/tables"), eventCaptor.capture());
        assertThat(eventCaptor.getValue()).containsEntry("type", "TABLES_SPLIT");
    }

    @Test
    @SuppressWarnings("unchecked")
    void splitMergedTables_detachesMemberWithoutItems_restoresVacant() {
        UUID zoneId = UUID.randomUUID();
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID masterOrderId = UUID.randomUUID();

        TableEntity masterTable = TableEntity.builder()
                .id(masterId).tableNumber("Bàn 04").capacity(6).status("SERVING").zoneId(zoneId).build();
        TableEntity memberTable = TableEntity.builder()
                .id(memberId).tableNumber("Bàn 08").capacity(8).status("SERVING").zoneId(zoneId).build();

        OrderEntity masterOrder = OrderEntity.builder()
                .id(masterOrderId).tableId(masterId).status("PLACED").totalAmount(100000L).build();
        OrderItemEntity masterItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(masterOrderId).quantity(1).unitPrice(100000L).status("SERVED").build();

        OrderTableEntity primaryLink = OrderTableEntity.builder()
                .id(UUID.randomUUID()).orderId(masterOrderId).tableId(masterId).isPrimary(true).isActive(true).mergedAt(Instant.now()).build();
        OrderTableEntity memberLink = OrderTableEntity.builder()
                .id(UUID.randomUUID()).orderId(masterOrderId).tableId(memberId).isPrimary(false).isActive(true).mergedAt(Instant.now()).build();

        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(masterTable, memberTable));
        when(orderTableRepository.findByTableIdAndIsActiveTrue(masterId)).thenReturn(Optional.of(primaryLink));
        when(orderTableRepository.findByOrderIdAndIsActiveTrue(masterOrderId))
                .thenReturn(List.of(primaryLink, memberLink))
                .thenReturn(List.of(primaryLink));
        when(orderRepository.findByIdForUpdate(masterOrderId)).thenReturn(Optional.of(masterOrder));
        when(orderItemRepository.findByOrderId(masterOrderId)).thenReturn(List.of(masterItem));
        when(orderRepository.findByTableIdAndStatusIn(eq(memberId), any())).thenReturn(List.of());

        when(tableRepository.findAll()).thenReturn(List.of(masterTable, memberTable));
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(masterOrder));
        when(diningZoneRepository.findAll()).thenReturn(List.of());
        when(orderTableRepository.findByIsActiveTrue()).thenReturn(List.of(primaryLink));

        tableService.splitMergedTables(new OrderDtos.SplitMergedTablesRequest(
                masterId, List.of(memberId), "idem-split-01"));

        assertThat(memberLink.getIsActive()).isFalse();
        assertThat(memberTable.getStatus()).isEqualTo("VACANT");
        assertThat(masterTable.getStatus()).isEqualTo("SERVING");
        assertThat(masterOrder.getTotalAmount()).isEqualTo(100000L);
    }

    @Test
    void splitMergedTables_unknownMemberIdOrMasterId_throwsBadRequest() {
        UUID masterId = UUID.randomUUID();
        UUID realMemberId = UUID.randomUUID();
        UUID unknownMemberId = UUID.randomUUID();
        UUID masterOrderId = UUID.randomUUID();

        TableEntity masterTable = TableEntity.builder().id(masterId).tableNumber("Bàn 04").status("SERVING").build();
        TableEntity realMember = TableEntity.builder().id(realMemberId).tableNumber("Bàn 06").status("SERVING").build();

        OrderTableEntity primaryLink = OrderTableEntity.builder()
                .id(UUID.randomUUID()).orderId(masterOrderId).tableId(masterId).isPrimary(true).isActive(true).build();
        OrderTableEntity memberLink = OrderTableEntity.builder()
                .id(UUID.randomUUID()).orderId(masterOrderId).tableId(realMemberId).isPrimary(false).isActive(true).build();

        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(masterTable, realMember));
        when(orderTableRepository.findByTableIdAndIsActiveTrue(masterId)).thenReturn(Optional.of(primaryLink));
        when(orderTableRepository.findByOrderIdAndIsActiveTrue(masterOrderId)).thenReturn(List.of(primaryLink, memberLink));

        // SF-1: truyền memberId không thuộc nhóm -> 400 BAD_REQUEST (không trả 200 no-op)
        assertThatThrownBy(() -> tableService.splitMergedTables(
                new OrderDtos.SplitMergedTablesRequest(masterId, List.of(unknownMemberId), "idem-unknown-member")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        // Truyền chính masterId vào danh sách tách -> 400 BAD_REQUEST
        assertThatThrownBy(() -> tableService.splitMergedTables(
                new OrderDtos.SplitMergedTablesRequest(masterId, List.of(masterId), "idem-split-master")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void splitMergedTables_idempotencyReplayAfterGroupDeactivated_returns200InsteadOf404() throws Exception {
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        OrderDtos.TableResponse postSplitMaster = new OrderDtos.TableResponse(
                masterId, "Bàn 04", 6, "SERVING", UUID.randomUUID());
        OrderDtos.TableResponse postSplitMember = new OrderDtos.TableResponse(
                memberId, "Bàn 08", 8, "VACANT", null);
        String cachedJson = objectMapper.writeValueAsString(List.of(postSplitMaster, postSplitMember));

        PosTableOperationEntity savedSplitOp = PosTableOperationEntity.builder()
                .id(UUID.randomUUID())
                .idempotencyKey("idem-split-replay-01")
                .operationType("SPLIT")
                .requestFingerprint("SPLIT:" + masterId + ":" + memberId)
                .masterTableId(masterId)
                .responsePayload(cachedJson)
                .build();

        when(posTableOperationRepository.findByIdempotencyKey("idem-split-replay-01"))
                .thenReturn(Optional.of(savedSplitOp));

        // Dù nhóm đã tách xong (link active không còn), replay với cùng key vẫn trả 200 sạch
        List<OrderDtos.TableResponse> replayed = tableService.splitMergedTables(
                new OrderDtos.SplitMergedTablesRequest(masterId, List.of(memberId), "idem-split-replay-01"));

        assertThat(replayed).hasSize(2);
        verify(orderTableRepository, never()).findByTableIdAndIsActiveTrue(any());
    }

    @Test
    void getTableById_andGetAllTables_neverExposeQrCodeToken() {
        UUID tableId = UUID.randomUUID();
        TableEntity table = TableEntity.builder()
                .id(tableId)
                .tableNumber("Bàn 01")
                .qrCodeToken("TBL-SECRET-TOKEN")
                .capacity(4)
                .status("VACANT")
                .zoneId(UUID.randomUUID())
                .build();

        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
        when(tableRepository.findAll()).thenReturn(List.of(table));
        when(orderRepository.findByTableIdAndStatusIn(eq(tableId), any())).thenReturn(List.of());
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of());
        when(orderTableRepository.findByIsActiveTrue()).thenReturn(List.of());

        OrderDtos.TableResponse byId = tableService.getTableById(tableId).orElseThrow();
        assertThat(byId.qrCodeToken()).isNull();

        List<OrderDtos.TableResponse> all = tableService.getAllTables();
        assertThat(all).hasSize(1);
        assertThat(all.get(0).qrCodeToken()).isNull();
    }

    @Test
    void mergeTables_whenMasterHasNoActiveOrder_flushesNewMasterOrderBeforeUpsertingLink() {
        UUID masterId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID sourceOrderId = UUID.randomUUID();

        TableEntity masterTable = TableEntity.builder()
                .id(masterId).tableNumber("Bàn 01").capacity(4).status("VACANT").zoneId(UUID.randomUUID()).build();
        TableEntity sourceTable = TableEntity.builder()
                .id(sourceId).tableNumber("Bàn 02").capacity(4).status("SERVING").zoneId(UUID.randomUUID()).build();

        OrderEntity sourceOrder = OrderEntity.builder()
                .id(sourceOrderId).tableId(sourceId).status("PLACED").totalAmount(120000L).openedAt(Instant.now()).build();
        OrderItemEntity sourceItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(sourceOrderId).quantity(2).unitPrice(60000L).status("WAITING").build();

        when(posTableOperationRepository.findByIdempotencyKey("idem-merge-flush")).thenReturn(Optional.empty());
        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(masterTable, sourceTable));
        when(orderTableRepository.findByTableIdAndIsActiveTrue(any())).thenReturn(Optional.empty());
        when(orderRepository.findByTableIdAndStatusIn(eq(masterId), any())).thenReturn(List.of());
        when(orderRepository.findByTableIdAndStatusIn(eq(sourceId), any())).thenReturn(List.of(sourceOrder));
        when(orderItemRepository.findByOrderIdIn(any())).thenReturn(List.of(sourceItem));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderTableRepository.findByOrderIdAndIsActiveTrue(sourceOrderId)).thenReturn(List.of());
        when(orderTableRepository.findByOrderIdAndTableId(any(), any())).thenReturn(Optional.empty());
        when(tableRepository.findAll()).thenReturn(List.of(masterTable, sourceTable));
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of());
        when(orderTableRepository.findByIsActiveTrue()).thenReturn(List.of());

        tableService.mergeTables(new OrderDtos.MergeTablesRequest(List.of(sourceId), masterId, "idem-merge-flush"));

        org.mockito.InOrder inOrder = org.mockito.Mockito.inOrder(orderRepository, orderTableRepository);
        inOrder.verify(orderRepository).flush();
        inOrder.verify(orderTableRepository).findByOrderIdAndTableId(any(UUID.class), eq(masterId));
    }

    @Test
    void splitMergedTables_whenMemberHasItems_flushesRestoredOrderBeforeUpsertingLink() {
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID groupOrderId = UUID.randomUUID();

        TableEntity masterTable = TableEntity.builder()
                .id(masterId).tableNumber("Bàn 03").capacity(6).status("SERVING").zoneId(UUID.randomUUID()).build();
        TableEntity memberTable = TableEntity.builder()
                .id(memberId).tableNumber("Bàn 04").capacity(4).status("SERVING").zoneId(UUID.randomUUID()).build();

        OrderTableEntity primaryLink = OrderTableEntity.builder()
                .id(UUID.randomUUID()).orderId(groupOrderId).tableId(masterId).isPrimary(true).isActive(true).build();
        OrderTableEntity memberLink = OrderTableEntity.builder()
                .id(UUID.randomUUID()).orderId(groupOrderId).tableId(memberId).isPrimary(false).isActive(true).build();

        OrderEntity masterOrder = OrderEntity.builder()
                .id(groupOrderId).tableId(masterId).status("PLACED").totalAmount(200000L).openedAt(Instant.now()).build();
        OrderItemEntity masterItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(groupOrderId).sourceTableId(masterId).quantity(1).unitPrice(100000L).status("WAITING").build();
        OrderItemEntity memberItem = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(groupOrderId).sourceTableId(memberId).quantity(1).unitPrice(100000L).status("WAITING").build();

        when(posTableOperationRepository.findByIdempotencyKey("idem-split-flush")).thenReturn(Optional.empty());
        when(orderTableRepository.findByTableIdAndIsActiveTrue(masterId)).thenReturn(Optional.of(primaryLink));
        when(orderTableRepository.findByOrderIdAndIsActiveTrue(groupOrderId))
                .thenReturn(List.of(primaryLink, memberLink))
                .thenReturn(List.of(primaryLink));
        when(tableRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(masterTable, memberTable));
        when(orderRepository.findByIdForUpdate(groupOrderId)).thenReturn(Optional.of(masterOrder));
        when(orderItemRepository.findByOrderId(groupOrderId)).thenReturn(List.of(masterItem, memberItem));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderTableRepository.findByOrderIdAndTableId(any(), eq(memberId))).thenReturn(Optional.empty());
        when(tableRepository.findAll()).thenReturn(List.of(masterTable, memberTable));
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of());
        when(orderTableRepository.findByIsActiveTrue()).thenReturn(List.of());

        tableService.splitMergedTables(new OrderDtos.SplitMergedTablesRequest(masterId, List.of(memberId), "idem-split-flush"));

        org.mockito.InOrder inOrder = org.mockito.Mockito.inOrder(orderRepository, orderTableRepository);
        inOrder.verify(orderRepository).flush();
        inOrder.verify(orderTableRepository).findByOrderIdAndTableId(any(UUID.class), eq(memberId));
    }
}
