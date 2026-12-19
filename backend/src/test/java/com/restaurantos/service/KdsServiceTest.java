package com.restaurantos.service;

import com.restaurantos.dto.KdsItemDto;
import com.restaurantos.dto.KdsTicketDto;
import com.restaurantos.dto.OrderChangeAlertDto;
import com.restaurantos.dto.CompleteBatchRequest;
import com.restaurantos.dto.CompleteTicketRequest;
import com.restaurantos.dto.UpdateItemStatusRequest;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.OrderItemVoidEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderItemVoidRepository;
import com.restaurantos.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KdsServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderItemRepository orderItemRepository;

    @Mock
    private OrderItemVoidRepository orderItemVoidRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private BomStockDeductionService bomStockDeductionService;

    @InjectMocks
    private KdsService kdsService;

    private OrderEntity order;
    private TableEntity table;
    private DishEntity dish;
    private Instant now;

    @BeforeEach
    void setUp() {
        now = Instant.parse("2026-11-20T10:00:00Z");

        table = TableEntity.builder()
                .id(UUID.randomUUID())
                .tableNumber("Bàn 04")
                .capacity(4)
                .status("IDLE")
                .zoneId(UUID.randomUUID())
                .build();

        order = OrderEntity.builder()
                .id(UUID.randomUUID())
                .tableId(table.getId())
                .table(table)
                .status("PLACED")
                .totalAmount(100000L)
                .idempotencyKey("test-key")
                .openedAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();

        dish = DishEntity.builder()
                .id(UUID.randomUUID())
                .name("Phở Bò Đặc Biệt")
                .price(75000L)
                .category("MAIN")
                .isAvailable(true)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    @Test
    @DisplayName("Ticket status derivation: [WAITING, READY] -> WAITING")
    void testDeriveStatus_waitingAndReady_returnsWaiting() {
        OrderItemEntity item1 = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity item2 = createItem("READY", null, now.plus(Duration.ofMinutes(5)));

        when(orderRepository.findActiveOrdersByPriority()).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId()))).thenReturn(List.of(item1, item2));

        List<KdsTicketDto> tickets = kdsService.getTickets();

        assertThat(tickets).hasSize(1);
        assertThat(tickets.get(0).status()).isEqualTo("WAITING");
    }

    @Test
    @DisplayName("Ticket status derivation: [READY, SERVED] -> READY")
    void testDeriveStatus_readyAndServed_returnsReady() {
        OrderItemEntity item1 = createItem("READY", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity item2 = createItem("SERVED", null, now.plus(Duration.ofMinutes(5)));

        when(orderRepository.findActiveOrdersByPriority()).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId()))).thenReturn(List.of(item1, item2));

        List<KdsTicketDto> tickets = kdsService.getTickets();

        assertThat(tickets).hasSize(1);
        assertThat(tickets.get(0).status()).isEqualTo("READY");
    }

    @Test
    @DisplayName("Ticket status derivation: [REJECTED, SERVED] -> REJECTED")
    void testDeriveStatus_rejectedAndServed_returnsRejected() {
        OrderItemEntity item1 = createItem("REJECTED", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity item2 = createItem("SERVED", null, now.plus(Duration.ofMinutes(5)));

        when(orderRepository.findActiveOrdersByPriority()).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId()))).thenReturn(List.of(item1, item2));

        List<KdsTicketDto> tickets = kdsService.getTickets();

        assertThat(tickets).hasSize(1);
        assertThat(tickets.get(0).status()).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("Ticket status derivation: [SERVED, SERVED] -> SERVED")
    void testDeriveStatus_allServed_returnsServed() {
        OrderItemEntity item1 = createItem("SERVED", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity item2 = createItem("SERVED", null, now.plus(Duration.ofMinutes(5)));

        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderIdOrderByCreatedAtAsc(order.getId())).thenReturn(List.of(item1, item2));

        Optional<KdsTicketDto> ticket = kdsService.getTicketById(order.getId());

        assertThat(ticket).isPresent();
        assertThat(ticket.get().status()).isEqualTo("SERVED");
    }

    @Test
    @DisplayName("Ticket SLA Deadline: minimum deadline among WAITING/READY items, ignoring REJECTED earlier deadline")
    void testCalculateSlaDeadline_ignoresRejectedItems() {
        Instant slaWaiting = now.plus(Duration.ofMinutes(12));
        Instant slaRejectedEarlier = now.plus(Duration.ofMinutes(3));

        OrderItemEntity itemWaiting = createItem("WAITING", null, slaWaiting);
        OrderItemEntity itemRejected = createItem("REJECTED", null, slaRejectedEarlier);

        when(orderRepository.findActiveOrdersByPriority()).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId()))).thenReturn(List.of(itemWaiting, itemRejected));

        List<KdsTicketDto> tickets = kdsService.getTickets();

        assertThat(tickets.get(0).slaDeadline()).isEqualTo(slaWaiting);
    }

    @Test
    @DisplayName("Ticket SLA Deadline fallback: createdAt + 15 minutes when all WAITING/READY deadlines are null")
    void testCalculateSlaDeadline_fallbackTo15Minutes() {
        OrderItemEntity itemWaiting = createItem("WAITING", null, null);

        when(orderRepository.findActiveOrdersByPriority()).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId()))).thenReturn(List.of(itemWaiting));

        List<KdsTicketDto> tickets = kdsService.getTickets();

        assertThat(tickets.get(0).slaDeadline()).isEqualTo(now.plus(Duration.ofMinutes(15)));
    }

    @Test
    @DisplayName("getTickets mapping rules: preserves order, maps tableNo, dishName, allergyNote -> allergy (handles null)")
    void testGetTickets_mappingIntegrity() {
        OrderItemEntity itemWithAllergy = createItem("WAITING", "Dị ứng lạc", now.plus(Duration.ofMinutes(10)));
        OrderItemEntity itemNoAllergy = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));

        when(orderRepository.findActiveOrdersByPriority()).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId()))).thenReturn(List.of(itemWithAllergy, itemNoAllergy));

        List<KdsTicketDto> tickets = kdsService.getTickets();

        assertThat(tickets).hasSize(1);
        KdsTicketDto ticket = tickets.get(0);
        assertThat(ticket.tableNo()).isEqualTo("Bàn 04");
        assertThat(ticket.items()).hasSize(2);
        assertThat(ticket.items().get(0).dishName()).isEqualTo("Phở Bò Đặc Biệt");
        assertThat(ticket.items().get(0).allergy()).isEqualTo("Dị ứng lạc");
        assertThat(ticket.items().get(1).allergy()).isNull();
    }

    @Test
    @DisplayName("getTicketById on missing ID returns Optional.empty()")
    void testGetTicketById_missingId_returnsEmpty() {
        UUID missingId = UUID.randomUUID();
        when(orderRepository.findById(missingId)).thenReturn(Optional.empty());

        Optional<KdsTicketDto> ticket = kdsService.getTicketById(missingId);

        assertThat(ticket).isEmpty();
    }

    @Test
    @DisplayName("getActiveItems maps every returned item correctly")
    void testGetActiveItems_mapsAll() {
        OrderItemEntity item = createItem("READY", "Không hành", now.plus(Duration.ofMinutes(8)));
        when(orderItemRepository.findActiveItems()).thenReturn(List.of(item));

        List<KdsItemDto> activeItems = kdsService.getActiveItems();

        assertThat(activeItems).hasSize(1);
        assertThat(activeItems.get(0).status()).isEqualTo("READY");
        assertThat(activeItems.get(0).dishName()).isEqualTo("Phở Bò Đặc Biệt");
    }

    @Test
    @DisplayName("K3 completeTicket: converts all WAITING items to READY, preserves READY and REJECTED")
    void testCompleteTicket_convertsWaitingItemsToReady() {
        OrderItemEntity item1 = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity item2 = createItem("READY", null, now.plus(Duration.ofMinutes(5)));
        OrderItemEntity item3 = createItem("REJECTED", null, null);

        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderIdOrderByCreatedAtAsc(order.getId())).thenReturn(List.of(item1, item2, item3));

        Optional<KdsTicketDto> result = kdsService.completeTicket(order.getId(), null);

        assertThat(result).isPresent();
        assertThat(item1.getStatus()).isEqualTo("READY");
        assertThat(item2.getStatus()).isEqualTo("READY");
        assertThat(item3.getStatus()).isEqualTo("REJECTED");
        verify(orderItemRepository).saveAll(List.of(item1, item2, item3));
    }

    @Test
    @DisplayName("K3 completeTicket idempotent: when no WAITING items exist, no saveAll is triggered")
    void testCompleteTicket_idempotentWhenAlreadyReady() {
        OrderItemEntity item1 = createItem("READY", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity item2 = createItem("REJECTED", null, null);

        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderIdOrderByCreatedAtAsc(order.getId())).thenReturn(List.of(item1, item2));

        Optional<KdsTicketDto> result = kdsService.completeTicket(order.getId(), new CompleteTicketRequest("READY"));

        assertThat(result).isPresent();
        verify(orderItemRepository, never()).saveAll(any());
        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
    }

    @Test
    @DisplayName("K3 completeTicket: converts 3 WAITING items to READY and broadcasts 3 STOMP UPDATE_STATUS events")
    void testCompleteTicket_threeWaitingItems_broadcastsThreeEvents() {
        OrderItemEntity item1 = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity item2 = createItem("WAITING", null, now.plus(Duration.ofMinutes(8)));
        OrderItemEntity item3 = createItem("WAITING", null, now.plus(Duration.ofMinutes(5)));

        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderIdOrderByCreatedAtAsc(order.getId())).thenReturn(List.of(item1, item2, item3));

        Optional<KdsTicketDto> result = kdsService.completeTicket(order.getId(), null);

        assertThat(result).isPresent();
        ArgumentCaptor<KdsService.KdsOrderEvent> captor = ArgumentCaptor.forClass(KdsService.KdsOrderEvent.class);
        verify(messagingTemplate, times(3)).convertAndSend(eq("/topic/kds/orders"), captor.capture());
        assertThat(captor.getAllValues()).extracting(e -> e.data().id())
                .containsExactly(item1.getId(), item2.getId(), item3.getId());
        assertThat(captor.getAllValues()).allMatch(e -> "UPDATE_STATUS".equals(e.action()) && "READY".equals(e.data().status()));
    }

    @Test
    @DisplayName("K4 updateItemStatus: WAITING -> READY valid transition")
    void testUpdateItemStatus_waitingToReady_success() {
        OrderItemEntity item = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        when(orderItemRepository.findById(item.getId())).thenReturn(Optional.of(item));
        when(orderItemRepository.save(any(OrderItemEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        Optional<KdsItemDto> result = kdsService.updateItemStatus(item.getId(), new UpdateItemStatusRequest("READY", null));

        assertThat(result).isPresent();
        assertThat(result.get().status()).isEqualTo("READY");
        assertThat(item.getStatus()).isEqualTo("READY");

        ArgumentCaptor<KdsService.KdsOrderEvent> captor = ArgumentCaptor.forClass(KdsService.KdsOrderEvent.class);
        verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/kds/orders"), captor.capture());
        assertThat(captor.getValue().action()).isEqualTo("UPDATE_STATUS");
        assertThat(captor.getValue().data().id()).isEqualTo(item.getId());
        assertThat(captor.getValue().data().status()).isEqualTo("READY");
    }

    @Test
    @DisplayName("K4 updateItemStatus: WAITING -> REJECTED with valid reason (5-200 chars) succeeds")
    void testUpdateItemStatus_waitingToRejected_withValidReason_success() {
        OrderItemEntity item = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        when(orderItemRepository.findById(item.getId())).thenReturn(Optional.of(item));
        when(orderItemRepository.save(any(OrderItemEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        Optional<KdsItemDto> result = kdsService.updateItemStatus(item.getId(), new UpdateItemStatusRequest("REJECTED", "Hết nguyên liệu"));

        assertThat(result).isPresent();
        assertThat(result.get().status()).isEqualTo("REJECTED");
        assertThat(item.getStatus()).isEqualTo("REJECTED");

        ArgumentCaptor<KdsService.KdsOrderEvent> captor = ArgumentCaptor.forClass(KdsService.KdsOrderEvent.class);
        verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/kds/orders"), captor.capture());
        assertThat(captor.getValue().action()).isEqualTo("UPDATE_STATUS");
        assertThat(captor.getValue().data().id()).isEqualTo(item.getId());
        assertThat(captor.getValue().data().status()).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("K4 updateItemStatus: READY -> REJECTED with valid reason succeeds")
    void testUpdateItemStatus_readyToRejected_success() {
        OrderItemEntity item = createItem("READY", null, now.plus(Duration.ofMinutes(10)));
        when(orderItemRepository.findById(item.getId())).thenReturn(Optional.of(item));
        when(orderItemRepository.save(any(OrderItemEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        Optional<KdsItemDto> result = kdsService.updateItemStatus(item.getId(), new UpdateItemStatusRequest("REJECTED", "Khách đổi món khác"));

        assertThat(result).isPresent();
        assertThat(result.get().status()).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("K4 updateItemStatus: REJECTED without reason throws 400 Bad Request")
    void testUpdateItemStatus_rejectedWithoutReason_throws400() {
        OrderItemEntity item = createItem("WAITING", null, null);
        when(orderItemRepository.findById(item.getId())).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> kdsService.updateItemStatus(item.getId(), new UpdateItemStatusRequest("REJECTED", null)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("400 BAD_REQUEST");
    }

    @Test
    @DisplayName("K4 updateItemStatus: REJECTED with reason < 5 chars throws 400 Bad Request")
    void testUpdateItemStatus_rejectedReasonTooShort_throws400() {
        OrderItemEntity item = createItem("WAITING", null, null);
        when(orderItemRepository.findById(item.getId())).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> kdsService.updateItemStatus(item.getId(), new UpdateItemStatusRequest("REJECTED", "1234")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("400 BAD_REQUEST");
    }

    @Test
    @DisplayName("K4 updateItemStatus: invalid transition READY -> WAITING throws 409 Conflict")
    void testUpdateItemStatus_readyToWaiting_throws409() {
        OrderItemEntity item = createItem("READY", null, null);
        when(orderItemRepository.findById(item.getId())).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> kdsService.updateItemStatus(item.getId(), new UpdateItemStatusRequest("WAITING", null)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("409 CONFLICT");
    }

    @Test
    @DisplayName("K4 updateItemStatus: attempting SERVED transition throws 409 Conflict")
    void testUpdateItemStatus_servedTarget_throws409() {
        OrderItemEntity item = createItem("READY", null, null);
        when(orderItemRepository.findById(item.getId())).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> kdsService.updateItemStatus(item.getId(), new UpdateItemStatusRequest("SERVED", null)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("409 CONFLICT");
    }

    @Test
    @DisplayName("K4 updateItemStatus idempotent: calling with same status returns entity without saving")
    void testUpdateItemStatus_idempotent_returnsCurrent() {
        OrderItemEntity item = createItem("READY", null, null);
        when(orderItemRepository.findById(item.getId())).thenReturn(Optional.of(item));

        Optional<KdsItemDto> result = kdsService.updateItemStatus(item.getId(), new UpdateItemStatusRequest("READY", null));

        assertThat(result).isPresent();
        assertThat(result.get().status()).isEqualTo("READY");
        verify(orderItemRepository, never()).save(any());
        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
    }

    @Test
    @DisplayName("K4 updateItemStatus: 404/409 do not broadcast STOMP and broker error does not rollback")
    void testUpdateItemStatus_errorAndBrokerFailure_behavior() {
        UUID missingId = UUID.randomUUID();
        when(orderItemRepository.findById(missingId)).thenReturn(Optional.empty());
        assertThat(kdsService.updateItemStatus(missingId, new UpdateItemStatusRequest("READY", null))).isEmpty();
        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));

        OrderItemEntity item = createItem("WAITING", null, null);
        when(orderItemRepository.findById(item.getId())).thenReturn(Optional.of(item));
        when(orderItemRepository.save(any(OrderItemEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new RuntimeException("Broker down"))
                .when(messagingTemplate).convertAndSend(eq("/topic/kds/orders"), any(KdsService.KdsOrderEvent.class));

        Optional<KdsItemDto> res = kdsService.updateItemStatus(item.getId(), new UpdateItemStatusRequest("READY", null));
        assertThat(res).isPresent();
        assertThat(res.get().status()).isEqualTo("READY");
    }

    @Test
    @DisplayName("K5 completeBatch: batch of 2 WAITING items across 2 tickets converts both to READY and returns 2 tickets")
    void testCompleteBatch_twoWaitingItemsAcrossTwoTickets_updatesBothAndReturnsTwoTickets() {
        OrderEntity order2 = OrderEntity.builder()
                .id(UUID.randomUUID())
                .tableId(table.getId())
                .table(table)
                .status("PLACED")
                .totalAmount(75000L)
                .idempotencyKey("test-key-2")
                .openedAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();

        OrderItemEntity item1 = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity item2 = createItemForOrder(order2, "WAITING", null, now.plus(Duration.ofMinutes(12)));

        List<UUID> itemIds = List.of(item1.getId(), item2.getId());
        when(orderItemRepository.findAllById(itemIds)).thenReturn(List.of(item1, item2));
        when(orderRepository.findAllById(List.of(order.getId(), order2.getId()))).thenReturn(List.of(order, order2));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId(), order2.getId())))
                .thenReturn(List.of(item1, item2));

        Optional<List<KdsTicketDto>> result = kdsService.completeBatch(new CompleteBatchRequest(itemIds));

        assertThat(result).isPresent();
        assertThat(result.get()).hasSize(2);
        assertThat(item1.getStatus()).isEqualTo("READY");
        assertThat(item2.getStatus()).isEqualTo("READY");
        verify(orderItemRepository).saveAll(List.of(item1, item2));

        ArgumentCaptor<KdsService.KdsOrderEvent> eventCaptor = ArgumentCaptor.forClass(KdsService.KdsOrderEvent.class);
        verify(messagingTemplate, times(2)).convertAndSend(eq("/topic/kds/orders"), eventCaptor.capture());
        List<KdsService.KdsOrderEvent> sentEvents = eventCaptor.getAllValues();
        assertThat(sentEvents).hasSize(2);
        assertThat(sentEvents.get(0).action()).isEqualTo("UPDATE_STATUS");
        assertThat(sentEvents.get(0).data().id()).isEqualTo(item1.getId());
        assertThat(sentEvents.get(0).data().status()).isEqualTo("READY");
        assertThat(sentEvents.get(1).action()).isEqualTo("UPDATE_STATUS");
        assertThat(sentEvents.get(1).data().id()).isEqualTo(item2.getId());
        assertThat(sentEvents.get(1).data().status()).isEqualTo("READY");
    }

    @Test
    @DisplayName("K5 completeBatch idempotent: calling again with already READY items returns 200 without calling saveAll")
    void testCompleteBatch_idempotentWhenAlreadyReady_doesNotCallSaveAll() {
        OrderItemEntity item1 = createItem("READY", null, now.plus(Duration.ofMinutes(10)));
        List<UUID> itemIds = List.of(item1.getId());

        when(orderItemRepository.findAllById(itemIds)).thenReturn(List.of(item1));
        when(orderRepository.findAllById(List.of(order.getId()))).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId()))).thenReturn(List.of(item1));

        Optional<List<KdsTicketDto>> result = kdsService.completeBatch(new CompleteBatchRequest(itemIds));

        assertThat(result).isPresent();
        assertThat(result.get()).hasSize(1);
        assertThat(result.get().get(0).status()).isEqualTo("READY");
        verify(orderItemRepository, never()).saveAll(any());
        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
    }

    @Test
    @DisplayName("K5 completeBatch: list containing a REJECTED item throws 409 Conflict and does not modify WAITING items")
    void testCompleteBatch_containsRejectedItem_throws409AndDoesNotSave() {
        OrderItemEntity waitingItem = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity rejectedItem = createItem("REJECTED", null, null);
        List<UUID> itemIds = List.of(waitingItem.getId(), rejectedItem.getId());

        when(orderItemRepository.findAllById(itemIds)).thenReturn(List.of(waitingItem, rejectedItem));

        assertThatThrownBy(() -> kdsService.completeBatch(new CompleteBatchRequest(itemIds)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("409 CONFLICT")
                .hasMessageContaining("REJECTED");

        assertThat(waitingItem.getStatus()).isEqualTo("WAITING");
        verify(orderItemRepository, never()).saveAll(any());
        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
    }

    @Test
    @DisplayName("K5 completeBatch: list containing a SERVED item throws 409 Conflict and does not call saveAll")
    void testCompleteBatch_containsServedItem_throws409AndDoesNotSave() {
        OrderItemEntity waitingItem = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity servedItem = createItem("SERVED", null, null);
        List<UUID> itemIds = List.of(waitingItem.getId(), servedItem.getId());

        when(orderItemRepository.findAllById(itemIds)).thenReturn(List.of(waitingItem, servedItem));

        assertThatThrownBy(() -> kdsService.completeBatch(new CompleteBatchRequest(itemIds)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("409 CONFLICT")
                .hasMessageContaining("SERVED");

        assertThat(waitingItem.getStatus()).isEqualTo("WAITING");
        verify(orderItemRepository, never()).saveAll(any());
        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
    }

    @Test
    @DisplayName("K5 completeBatch: missing itemId returns Optional.empty() (404)")
    void testCompleteBatch_missingItemId_returnsEmpty() {
        OrderItemEntity existingItem = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        UUID missingId = UUID.randomUUID();
        List<UUID> itemIds = List.of(existingItem.getId(), missingId);

        when(orderItemRepository.findAllById(itemIds)).thenReturn(List.of(existingItem));

        Optional<List<KdsTicketDto>> result = kdsService.completeBatch(new CompleteBatchRequest(itemIds));

        assertThat(result).isEmpty();
        assertThat(existingItem.getStatus()).isEqualTo("WAITING");
        verify(orderItemRepository, never()).saveAll(any());
        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
    }

    @Test
    @DisplayName("K5 completeBatch: mixed WAITING + READY items converts only WAITING and broadcasts STOMP only for transitioned item")
    void testCompleteBatch_mixedWaitingAndReady_updatesOnlyWaitingAndReturnsTickets() {
        Instant originalUpdatedAt = now.minus(Duration.ofMinutes(5));
        OrderItemEntity waitingItem = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity readyItem = createItem("READY", null, now.plus(Duration.ofMinutes(8)));
        readyItem.setUpdatedAt(originalUpdatedAt);

        List<UUID> itemIds = List.of(waitingItem.getId(), readyItem.getId());
        when(orderItemRepository.findAllById(itemIds)).thenReturn(List.of(waitingItem, readyItem));
        when(orderRepository.findAllById(List.of(order.getId()))).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId())))
                .thenReturn(List.of(waitingItem, readyItem));

        Optional<List<KdsTicketDto>> result = kdsService.completeBatch(new CompleteBatchRequest(itemIds));

        assertThat(result).isPresent();
        assertThat(result.get()).hasSize(1);
        assertThat(waitingItem.getStatus()).isEqualTo("READY");
        assertThat(readyItem.getStatus()).isEqualTo("READY");
        assertThat(readyItem.getUpdatedAt()).isEqualTo(originalUpdatedAt);
        verify(orderItemRepository).saveAll(List.of(waitingItem, readyItem));

        ArgumentCaptor<KdsService.KdsOrderEvent> eventCaptor = ArgumentCaptor.forClass(KdsService.KdsOrderEvent.class);
        verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/kds/orders"), eventCaptor.capture());
        assertThat(eventCaptor.getValue().action()).isEqualTo("UPDATE_STATUS");
        assertThat(eventCaptor.getValue().data().id()).isEqualTo(waitingItem.getId());
        assertThat(eventCaptor.getValue().data().status()).isEqualTo("READY");
    }

    @Test
    @DisplayName("K5 completeBatch STOMP afterCommit: registers synchronization and publishes only on afterCommit, swallowing broker errors")
    void testCompleteBatch_afterCommitAndBrokerFailureDoesNotFailRequest() {
        OrderItemEntity waitingItem = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        List<UUID> itemIds = List.of(waitingItem.getId());

        when(orderItemRepository.findAllById(itemIds)).thenReturn(List.of(waitingItem));
        when(orderRepository.findAllById(List.of(order.getId()))).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId()))).thenReturn(List.of(waitingItem));
        doThrow(new RuntimeException("Broker unavailable"))
                .when(messagingTemplate).convertAndSend(eq("/topic/kds/orders"), any(KdsService.KdsOrderEvent.class));

        TransactionSynchronizationManager.initSynchronization();
        try {
            Optional<List<KdsTicketDto>> result = kdsService.completeBatch(new CompleteBatchRequest(itemIds));

            assertThat(result).isPresent();
            verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));

            List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
            assertThat(syncs).hasSize(1);
            syncs.get(0).afterCommit();

            verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/kds/orders"), any(KdsService.KdsOrderEvent.class));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private OrderItemEntity createItem(String status, String allergyNote, Instant slaDeadline) {
        return createItemForOrder(order, status, allergyNote, slaDeadline);
    }

    private OrderItemEntity createItemForOrder(OrderEntity targetOrder, String status, String allergyNote, Instant slaDeadline) {
        return OrderItemEntity.builder()
                .id(UUID.randomUUID())
                .orderId(targetOrder.getId())
                .order(targetOrder)
                .dishId(dish.getId())
                .portionId(UUID.randomUUID())
                .dishNameSnapshot("Phở Bò Đặc Biệt")
                .portionNameSnapshot("Tô Lớn")
                .dish(dish)
                .quantity(1)
                .unitPrice(75000L)
                .modifiers("[]")
                .status(status)
                .notes("Ghi chú")
                .allergyNote(allergyNote)
                .slaDeadline(slaDeadline)
                .isExpedited(false)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    @Test
    @DisplayName("A6: getPendingOrderChanges trả về danh sách cảnh báo hủy món từ order_item_voids")
    void getPendingOrderChanges_returnsVoidAlerts() {
        UUID voidId = UUID.randomUUID();
        OrderItemEntity item = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemVoidEntity voidEntity = OrderItemVoidEntity.builder()
                .id(voidId)
                .orderItemId(item.getId())
                .orderItem(item)
                .quantityVoided(1)
                .reason("Khách đổi món")
                .wasted(false)
                .requestedBy(UUID.randomUUID())
                .approvedBy(UUID.randomUUID())
                .approvedAt(Instant.now())
                .isPostCooking(false)
                .build();

        when(orderItemVoidRepository.findTodayAlertsWithOrderDetails(any(Instant.class))).thenReturn(List.of(voidEntity));

        List<OrderChangeAlertDto> result = kdsService.getPendingOrderChanges();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo(voidId);
        assertThat(result.get(0).getDishName()).isEqualTo("Phở Bò Đặc Biệt");
        assertThat(result.get(0).getTableNo()).isEqualTo("Bàn 04");
        assertThat(result.get(0).getReason()).isEqualTo("Khách đổi món");
        assertThat(result.get(0).getVariant()).isEqualTo("CANCEL_ITEM");
        assertThat(result.get(0).getAcknowledged()).isFalse();
    }

    @Test
    @DisplayName("A6: acknowledgeOrderChange đánh dấu đã xác nhận và loại khỏi danh sách chờ")
    void acknowledgeOrderChange_removesFromPendingList() {
        UUID voidId = UUID.randomUUID();
        OrderItemEntity item = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemVoidEntity voidEntity = OrderItemVoidEntity.builder()
                .id(voidId)
                .orderItemId(item.getId())
                .orderItem(item)
                .quantityVoided(2)
                .reason("Khách hủy món")
                .wasted(false)
                .requestedBy(UUID.randomUUID())
                .approvedBy(UUID.randomUUID())
                .approvedAt(Instant.now())
                .isPostCooking(false)
                .build();

        when(orderItemVoidRepository.findByIdWithDetails(voidId)).thenReturn(Optional.of(voidEntity));
        when(orderItemVoidRepository.findTodayAlertsWithOrderDetails(any(Instant.class))).thenReturn(List.of(voidEntity));

        Optional<OrderChangeAlertDto> ackResult = kdsService.acknowledgeOrderChange(voidId);
        assertThat(ackResult).isPresent();
        assertThat(ackResult.get().getAcknowledged()).isTrue();

        List<OrderChangeAlertDto> pendingAfterAck = kdsService.getPendingOrderChanges();
        assertThat(pendingAfterAck).isEmpty();
    }

    @Test
    @DisplayName("A6: deferOrderChange giữ nguyên cảnh báo trong danh sách chờ")
    void deferOrderChange_keepsInPendingList() {
        UUID voidId = UUID.randomUUID();
        OrderItemEntity item = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemVoidEntity voidEntity = OrderItemVoidEntity.builder()
                .id(voidId)
                .orderItemId(item.getId())
                .orderItem(item)
                .quantityVoided(1)
                .reason("Khách bớt phần")
                .wasted(false)
                .requestedBy(UUID.randomUUID())
                .approvedBy(UUID.randomUUID())
                .approvedAt(Instant.now())
                .isPostCooking(false)
                .build();

        when(orderItemVoidRepository.findByIdWithDetails(voidId)).thenReturn(Optional.of(voidEntity));
        when(orderItemVoidRepository.findTodayAlertsWithOrderDetails(any(Instant.class))).thenReturn(List.of(voidEntity));

        Optional<OrderChangeAlertDto> deferResult = kdsService.deferOrderChange(voidId);
        assertThat(deferResult).isPresent();
        assertThat(deferResult.get().getAcknowledged()).isFalse();

        List<OrderChangeAlertDto> pendingAfterDefer = kdsService.getPendingOrderChanges();
        assertThat(pendingAfterDefer).hasSize(1);
    }

    @Test
    @DisplayName("A6: getPendingOrderChanges query theo startOfDay múi giờ Asia/Ho_Chi_Minh và lọc alert đã acknowledge")
    void getPendingOrderChanges_filtersOutYesterdayVoids() {
        UUID todayVoidId = UUID.randomUUID();
        OrderItemEntity item = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));

        OrderItemVoidEntity todayVoid = OrderItemVoidEntity.builder()
                .id(todayVoidId)
                .orderItemId(item.getId())
                .orderItem(item)
                .quantityVoided(1)
                .reason("Hủy hôm nay")
                .wasted(false)
                .requestedBy(UUID.randomUUID())
                .approvedBy(UUID.randomUUID())
                .approvedAt(Instant.now())
                .isPostCooking(false)
                .build();

        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        Instant expectedStartOfDay = java.time.LocalDate.now(vnZone).atStartOfDay(vnZone).toInstant();

        when(orderItemVoidRepository.findTodayAlertsWithOrderDetails(eq(expectedStartOfDay)))
                .thenReturn(List.of(todayVoid));
        when(orderItemVoidRepository.findByIdWithDetails(todayVoidId)).thenReturn(Optional.of(todayVoid));

        List<OrderChangeAlertDto> pending = kdsService.getPendingOrderChanges();
        assertThat(pending).hasSize(1);
        assertThat(pending.get(0).getId()).isEqualTo(todayVoidId);

        kdsService.acknowledgeOrderChange(todayVoidId);
        assertThat(kdsService.getPendingOrderChanges()).isEmpty();
    }

    @Test
    @DisplayName("K1: findActiveOrdersByPriority chỉ chọn order còn món WAITING (ẩn order chỉ còn READY/REJECTED)")
    void findActiveOrdersByPriority_queryFiltersOnlyWaitingOrders() throws NoSuchMethodException {
        org.springframework.data.jpa.repository.Query queryAnnotation = OrderRepository.class
                .getMethod("findActiveOrdersByPriority")
                .getAnnotation(org.springframework.data.jpa.repository.Query.class);

        assertThat(queryAnnotation).isNotNull();
        String jpql = queryAnnotation.value();
        String whereSection = jpql.substring(jpql.indexOf("WHERE EXISTS"), jpql.indexOf("ORDER BY"));
        assertThat(whereSection).contains("oi.status = 'WAITING'");
        assertThat(whereSection).doesNotContain("'READY'");
        assertThat(whereSection).doesNotContain("'REJECTED'");
    }

    @Test
    @DisplayName("K6: findActiveItems chỉ lấy món của order đang mở, ẩn READY mồ côi của order đã đóng")
    void findActiveItems_queryFiltersOpenOrdersOnly() throws NoSuchMethodException {
        org.springframework.data.jpa.repository.Query queryAnnotation =
                com.restaurantos.repository.OrderItemRepository.class
                        .getMethod("findActiveItems")
                        .getAnnotation(org.springframework.data.jpa.repository.Query.class);

        assertThat(queryAnnotation).isNotNull();
        String jpql = queryAnnotation.value();
        assertThat(jpql).contains("oi.status IN ('WAITING', 'READY')");
        assertThat(jpql).contains("o.status IN ('PLACED', 'CONFIRMED', 'SERVED')");
        assertThat(jpql).doesNotContain("'COMPLETED'");
    }

    @Test
    @DisplayName("K1: getTickets ẩn order chỉ có món READY/REJECTED và vẫn trả order có ít nhất 1 món WAITING")
    void getTickets_hidesCompletedOrdersAndReturnsOrdersWithWaitingItems() {
        // Trường hợp 1: tất cả order chỉ còn READY/REJECTED -> findActiveOrdersByPriority trả rỗng -> getTickets trả rỗng
        when(orderRepository.findActiveOrdersByPriority()).thenReturn(List.of());
        assertThat(kdsService.getTickets()).isEmpty();

        // Trường hợp 2: order có ít nhất 1 món WAITING (kèm món READY/REJECTED) -> vẫn trả về
        OrderItemEntity waitingItem = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity readyItem = createItem("READY", null, now.plus(Duration.ofMinutes(5)));
        OrderItemEntity rejectedItem = createItem("REJECTED", null, now.plus(Duration.ofMinutes(3)));

        when(orderRepository.findActiveOrdersByPriority()).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId())))
                .thenReturn(List.of(waitingItem, readyItem, rejectedItem));

        List<KdsTicketDto> tickets = kdsService.getTickets();
        assertThat(tickets).hasSize(1);
        assertThat(tickets.get(0).id()).isEqualTo(order.getId());
        assertThat(tickets.get(0).status()).isEqualTo("WAITING");
    }

    @Test
    @DisplayName("Issue #59: acknowledgeOrderChange ghi acknowledgedAt + acknowledgedBy và idempotent khi gọi lại")
    void acknowledgeOrderChange_persistsAndIsIdempotent() {
        UUID userId = UUID.randomUUID();
        com.restaurantos.entity.UserEntity chef = com.restaurantos.entity.UserEntity.builder()
                .id(userId).username("chef1").build();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(chef, null, List.of()));

        try {
            UUID alertId = UUID.randomUUID();
            OrderItemEntity item = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
            Instant approvedAt = now.minus(Duration.ofMinutes(5));
            OrderItemVoidEntity voidEntity = OrderItemVoidEntity.builder()
                    .id(alertId)
                    .orderItemId(item.getId())
                    .orderItem(item)
                    .quantityVoided(1)
                    .reason("Khách đổi món")
                    .wasted(false)
                    .requestedBy(UUID.randomUUID())
                    .approvedBy(UUID.randomUUID())
                    .approvedAt(approvedAt)
                    .isPostCooking(false)
                    .build();

            when(orderItemVoidRepository.findByIdWithDetails(alertId)).thenReturn(Optional.of(voidEntity));

            // 1. Acknowledge lần đầu
            OrderChangeAlertDto first = kdsService.acknowledgeOrderChange(alertId).orElseThrow();
            assertThat(first.getAcknowledged()).isTrue();
            assertThat(first.getAcknowledgedAt()).isNotNull();
            assertThat(voidEntity.getAcknowledgedAt()).isEqualTo(first.getAcknowledgedAt());
            assertThat(voidEntity.getAcknowledgedBy()).isEqualTo(userId);
            assertThat(voidEntity.getApprovedAt()).isEqualTo(approvedAt);
            verify(orderItemVoidRepository, times(1)).save(voidEntity);

            // 2. Acknowledge lại -> idempotent, giữ nguyên acknowledgedAt cũ, không save lần 2
            Instant firstAckAt = first.getAcknowledgedAt();
            OrderChangeAlertDto second = kdsService.acknowledgeOrderChange(alertId).orElseThrow();
            assertThat(second.getAcknowledged()).isTrue();
            assertThat(second.getAcknowledgedAt()).isEqualTo(firstAckAt);
            verify(orderItemVoidRepository, times(1)).save(voidEntity);

            // 3. Acknowledge cảnh báo không tồn tại -> Optional.empty() (404)
            UUID missingId = UUID.randomUUID();
            when(orderItemVoidRepository.findByIdWithDetails(missingId)).thenReturn(Optional.empty());
            assertThat(kdsService.acknowledgeOrderChange(missingId)).isEmpty();
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    @DisplayName("Issue #59: getPendingOrderChanges lọc theo acknowledgedAt == null và defer giữ nguyên trong danh sách chờ")
    void getPendingOrderChanges_filtersByDbAcknowledgedAtAndDeferKeepsPending() {
        UUID ackedId = UUID.randomUUID();
        UUID pendingId = UUID.randomUUID();
        OrderItemEntity item = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));

        OrderItemVoidEntity ackedVoid = OrderItemVoidEntity.builder()
                .id(ackedId).orderItemId(item.getId()).orderItem(item)
                .quantityVoided(1).reason("Đã xác nhận").wasted(false)
                .requestedBy(UUID.randomUUID()).approvedBy(UUID.randomUUID())
                .approvedAt(now).isPostCooking(false)
                .acknowledgedAt(now).acknowledgedBy(UUID.randomUUID())
                .build();
        OrderItemVoidEntity pendingVoid = OrderItemVoidEntity.builder()
                .id(pendingId).orderItemId(item.getId()).orderItem(item)
                .quantityVoided(1).reason("Chưa xác nhận").wasted(false)
                .requestedBy(UUID.randomUUID()).approvedBy(UUID.randomUUID())
                .approvedAt(now).isPostCooking(false)
                .acknowledgedAt(null)
                .build();

        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        Instant startOfDay = java.time.LocalDate.now(vnZone).atStartOfDay(vnZone).toInstant();
        when(orderItemVoidRepository.findTodayAlertsWithOrderDetails(eq(startOfDay)))
                .thenReturn(List.of(ackedVoid, pendingVoid));
        when(orderItemVoidRepository.findByIdWithDetails(pendingId)).thenReturn(Optional.of(pendingVoid));

        // Chỉ còn 1 cảnh báo chưa xác nhận (cảnh báo cũ acknowledged_at = NULL vẫn hiện)
        List<OrderChangeAlertDto> pending = kdsService.getPendingOrderChanges();
        assertThat(pending).hasSize(1);
        assertThat(pending.get(0).getId()).isEqualTo(pendingId);
        assertThat(pending.get(0).getAcknowledged()).isFalse();
        assertThat(pending.get(0).getAcknowledgedAt()).isNull();

        // Defer -> vẫn chưa xác nhận, không ghi DB, vẫn còn trong danh sách chờ
        OrderChangeAlertDto deferred = kdsService.deferOrderChange(pendingId).orElseThrow();
        assertThat(deferred.getAcknowledged()).isFalse();
        assertThat(deferred.getAcknowledgedAt()).isNull();
        verify(orderItemVoidRepository, never()).save(pendingVoid);
        assertThat(kdsService.getPendingOrderChanges()).hasSize(1);
    }

    @Test
    @DisplayName("UC_OWN_03: completeTicket gọi BomStockDeductionService cho các món chuyển WAITING -> READY")
    void completeTicket_invokesBomDeductionForWaitingItems() {
        OrderItemEntity waitingItem = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity alreadyReady = createItem("READY", null, now.plus(Duration.ofMinutes(10)));
        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderIdOrderByCreatedAtAsc(order.getId()))
                .thenReturn(List.of(waitingItem, alreadyReady));

        kdsService.completeTicket(order.getId(), new CompleteTicketRequest(null));

        verify(bomStockDeductionService, times(1)).deductForOrderItems(List.of(waitingItem));
    }

    @Test
    @DisplayName("UC_OWN_03: updateItemStatus chuyển WAITING -> READY gọi BomStockDeductionService")
    void updateItemStatus_toReady_invokesBomDeduction() {
        OrderItemEntity waitingItem = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        when(orderItemRepository.findById(waitingItem.getId())).thenReturn(Optional.of(waitingItem));
        when(orderItemRepository.save(any(OrderItemEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        kdsService.updateItemStatus(waitingItem.getId(), new UpdateItemStatusRequest("READY", null));

        verify(bomStockDeductionService, times(1)).deductForOrderItems(List.of(waitingItem));
    }

    @Test
    @DisplayName("UC_OWN_03: updateItemStatus idempotent (đã READY) và REJECTED không gọi BomStockDeductionService")
    void updateItemStatus_idempotentReadyOrRejected_doesNotInvokeBomDeduction() {
        OrderItemEntity readyItem = createItem("READY", null, now.plus(Duration.ofMinutes(10)));
        when(orderItemRepository.findById(readyItem.getId())).thenReturn(Optional.of(readyItem));
        kdsService.updateItemStatus(readyItem.getId(), new UpdateItemStatusRequest("READY", null));

        OrderItemEntity waitingItem = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        when(orderItemRepository.findById(waitingItem.getId())).thenReturn(Optional.of(waitingItem));
        when(orderItemRepository.save(any(OrderItemEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.findByOrderIdOrderByCreatedAtAsc(order.getId())).thenReturn(List.of(waitingItem));
        kdsService.updateItemStatus(waitingItem.getId(), new UpdateItemStatusRequest("REJECTED", "Hết nguyên liệu tươi"));

        verify(bomStockDeductionService, never()).deductForOrderItems(any());
    }

    @Test
    @DisplayName("UC_OWN_03: completeBatch gọi BomStockDeductionService cho các món WAITING trong mẻ")
    void completeBatch_invokesBomDeductionForTransitionedItems() {
        OrderItemEntity item1 = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        OrderItemEntity item2 = createItem("WAITING", null, now.plus(Duration.ofMinutes(10)));
        when(orderItemRepository.findAllById(List.of(item1.getId(), item2.getId())))
                .thenReturn(List.of(item1, item2));
        when(orderRepository.findAllById(List.of(order.getId()))).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdInOrderByCreatedAtAsc(List.of(order.getId())))
                .thenReturn(List.of(item1, item2));

        kdsService.completeBatch(new CompleteBatchRequest(List.of(item1.getId(), item2.getId())));

        verify(bomStockDeductionService, times(1)).deductForOrderItems(List.of(item1, item2));
    }
}
