package com.restaurantos.service;

import com.restaurantos.dto.PurchaseOrderDtos.CreatePurchaseOrderItemRequest;
import com.restaurantos.dto.PurchaseOrderDtos.CreatePurchaseOrderRequest;
import com.restaurantos.dto.PurchaseOrderDtos.PurchaseOrderResponse;
import com.restaurantos.dto.PurchaseOrderDtos.ReceivePurchaseOrderItemRequest;
import com.restaurantos.dto.PurchaseOrderDtos.ReceivePurchaseOrderRequest;
import com.restaurantos.dto.SupplierSummaryResponse;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.InventoryTransactionEntity;
import com.restaurantos.entity.PoReceiptEntity;
import com.restaurantos.entity.PurchaseOrderEntity;
import com.restaurantos.entity.PurchaseOrderItemEntity;
import com.restaurantos.entity.SupplierEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import com.restaurantos.repository.PoReceiptRepository;
import com.restaurantos.repository.PurchaseOrderItemRepository;
import com.restaurantos.repository.PurchaseOrderRepository;
import com.restaurantos.repository.SupplierRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PurchaseOrderServiceTest {

    @Mock
    private PurchaseOrderRepository purchaseOrderRepository;
    @Mock
    private PurchaseOrderItemRepository purchaseOrderItemRepository;
    @Mock
    private PoReceiptRepository poReceiptRepository;
    @Mock
    private SupplierRepository supplierRepository;
    @Mock
    private InventoryItemRepository inventoryItemRepository;
    @Mock
    private InventoryTransactionRepository inventoryTransactionRepository;
    @Mock
    private DishRecipeRepository dishRecipeRepository;
    @Mock
    private DishRepository dishRepository;

    private InventoryService inventoryService;
    private PurchaseOrderWriter purchaseOrderWriter;
    private PurchaseOrderService purchaseOrderService;
    private UUID ownerId;

    @BeforeEach
    void setUp() {
        inventoryService = new InventoryService(
                inventoryItemRepository,
                supplierRepository,
                inventoryTransactionRepository,
                dishRecipeRepository,
                dishRepository);
        purchaseOrderWriter = new PurchaseOrderWriter(
                purchaseOrderRepository,
                purchaseOrderItemRepository);
        purchaseOrderService = new PurchaseOrderService(
                purchaseOrderRepository,
                purchaseOrderItemRepository,
                purchaseOrderWriter,
                poReceiptRepository,
                supplierRepository,
                inventoryItemRepository,
                inventoryService);

        ownerId = UUID.randomUUID();
        UserEntity owner = UserEntity.builder()
                .id(ownerId)
                .username("owner1")
                .fullName("Chủ nhà hàng")
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(owner, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("1. Tạo PO đúng -> DRAFT, totalCost chính xác, poCode PO-YYYYMMDD-NN, orderedBy = JWT user")
    void createPurchaseOrder_valid_returnsDraft() {
        UUID supplierId = UUID.randomUUID();
        UUID itemId1 = UUID.randomUUID();
        UUID itemId2 = UUID.randomUUID();

        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(
                SupplierEntity.builder().id(supplierId).name("NCC Thực Phẩm Miền Trung").isActive(true).build()));
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of(
                InventoryItemEntity.builder().id(itemId1).name("Thịt bò nạm").unit("kg").build(),
                InventoryItemEntity.builder().id(itemId2).name("Xương bò").unit("kg").build()));
        when(purchaseOrderRepository.countByPoCodeStartingWith(anyString())).thenReturn(0L);
        when(purchaseOrderRepository.existsByPoCode(anyString())).thenReturn(false);
        when(purchaseOrderRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        CreatePurchaseOrderRequest req = CreatePurchaseOrderRequest.builder()
                .supplierId(supplierId)
                .items(List.of(
                        CreatePurchaseOrderItemRequest.builder()
                                .itemId(itemId1).quantityOrdered(new BigDecimal("10")).unitCost(280_000L).build(),
                        CreatePurchaseOrderItemRequest.builder()
                                .itemId(itemId2).quantityOrdered(new BigDecimal("5")).unitCost(90_000L).build()))
                .build();

        PurchaseOrderResponse res = purchaseOrderService.createPurchaseOrder(req);

        assertThat(res.getStatus()).isEqualTo("DRAFT");
        assertThat(res.getTotalCost()).isEqualTo(3_250_000L);
        assertThat(res.getPoCode()).matches("^PO-\\d{8}-01$");
        assertThat(res.getOrderedBy()).isEqualTo(ownerId);
        assertThat(res.getItems()).hasSize(2);
        assertThat(res.getItems()).allSatisfy(i -> {
            assertThat(i.getQuantityReceived()).isEqualByComparingTo("0.000");
            assertThat(i.getQualityStatus()).isEqualTo("PENDING");
        });
    }

    @Test
    @DisplayName("2. Tạo PO sai: không item -> 400; qty <= 0 -> 400; unitCost < 0 -> 400; NCC không có -> 404; item không có -> 404")
    void createPurchaseOrder_invalidInputs_throwsExpectedStatus() {
        UUID supplierId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();

        // Không có item -> 400
        assertThatThrownBy(() -> purchaseOrderService.createPurchaseOrder(
                CreatePurchaseOrderRequest.builder().supplierId(supplierId).items(List.of()).build()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        // NCC không tồn tại -> 404
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> purchaseOrderService.createPurchaseOrder(
                CreatePurchaseOrderRequest.builder()
                        .supplierId(supplierId)
                        .items(List.of(CreatePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityOrdered(BigDecimal.ONE).unitCost(1000L).build()))
                        .build()))
                .isInstanceOf(ResourceNotFoundException.class);

        // Supplier tồn tại
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(
                SupplierEntity.builder().id(supplierId).name("NCC").isActive(true).build()));

        // quantityOrdered <= 0 -> 400
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of(
                InventoryItemEntity.builder().id(itemId).name("Bò").unit("kg").build()));
        assertThatThrownBy(() -> purchaseOrderService.createPurchaseOrder(
                CreatePurchaseOrderRequest.builder()
                        .supplierId(supplierId)
                        .items(List.of(CreatePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityOrdered(BigDecimal.ZERO).unitCost(1000L).build()))
                        .build()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        // unitCost < 0 -> 400
        assertThatThrownBy(() -> purchaseOrderService.createPurchaseOrder(
                CreatePurchaseOrderRequest.builder()
                        .supplierId(supplierId)
                        .items(List.of(CreatePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityOrdered(BigDecimal.ONE).unitCost(-1L).build()))
                        .build()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        // item không có -> 404
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of());
        assertThatThrownBy(() -> purchaseOrderService.createPurchaseOrder(
                CreatePurchaseOrderRequest.builder()
                        .supplierId(supplierId)
                        .items(List.of(CreatePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityOrdered(BigDecimal.ONE).unitCost(1000L).build()))
                        .build()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("3. poCode trùng (unique violation) -> thử lại số tiếp theo; trùng 3 lần -> 409")
    void createPurchaseOrder_poCodeCollisionRetriesAndThrows409After3Attempts() {
        UUID supplierId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(
                SupplierEntity.builder().id(supplierId).name("NCC").isActive(true).build()));
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of(
                InventoryItemEntity.builder().id(itemId).name("Bò").unit("kg").build()));
        when(purchaseOrderRepository.countByPoCodeStartingWith(anyString())).thenReturn(0L);
        when(purchaseOrderRepository.existsByPoCode(anyString())).thenReturn(false);

        // Lần 1 collision, lần 2 thành công
        when(purchaseOrderRepository.saveAndFlush(any()))
                .thenThrow(new DataIntegrityViolationException("duplicate key"))
                .thenAnswer(inv -> inv.getArgument(0));

        CreatePurchaseOrderRequest req = CreatePurchaseOrderRequest.builder()
                .supplierId(supplierId)
                .items(List.of(CreatePurchaseOrderItemRequest.builder()
                        .itemId(itemId).quantityOrdered(BigDecimal.ONE).unitCost(10_000L).build()))
                .build();

        PurchaseOrderResponse okRes = purchaseOrderService.createPurchaseOrder(req);
        assertThat(okRes.getPoCode()).endsWith("-02");

        // Trùng cả 3 lần -> 409
        when(purchaseOrderRepository.saveAndFlush(any()))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));
        assertThatThrownBy(() -> purchaseOrderService.createPurchaseOrder(req))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("4. Order sai trạng thái (ORDERED / CANCELLED) -> 409; PO không có -> 404")
    void orderPurchaseOrder_invalidStateOrMissing_throwsExpected() {
        UUID poId = UUID.randomUUID();
        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> purchaseOrderService.orderPurchaseOrder(poId))
                .isInstanceOf(ResourceNotFoundException.class);

        PurchaseOrderEntity orderedPo = PurchaseOrderEntity.builder().id(poId).status("ORDERED").build();
        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(orderedPo));
        assertThatThrownBy(() -> purchaseOrderService.orderPurchaseOrder(poId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        PurchaseOrderEntity cancelledPo = PurchaseOrderEntity.builder().id(poId).status("CANCELLED").build();
        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(cancelledPo));
        assertThatThrownBy(() -> purchaseOrderService.orderPurchaseOrder(poId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("5 & 9. Nhận đủ PO -> cộng kho + bình quân gia quyền + ledger reference_id = po_id + PO chuyển RECEIVED")
    void receivePurchaseOrder_fullReceipt_updatesStockCostLedgerAndMarksReceived() {
        UUID poId = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();

        PurchaseOrderEntity po = PurchaseOrderEntity.builder()
                .id(poId).poCode("PO-20261202-01").supplierId(supplierId).totalCost(1_300_005L)
                .status("ORDERED").orderedBy(ownerId).createdAt(Instant.now()).updatedAt(Instant.now()).build();
        PurchaseOrderItemEntity poItem = PurchaseOrderItemEntity.builder()
                .id(UUID.randomUUID()).poId(poId).inventoryItemId(itemId)
                .quantityOrdered(new BigDecimal("5.000")).quantityReceived(new BigDecimal("0.000"))
                .unitCost(260_001L).qualityStatus("PENDING").build();
        InventoryItemEntity invItem = InventoryItemEntity.builder()
                .id(itemId).name("Thịt bò nạm").unit("kg")
                .currentStock(new BigDecimal("10.000")).costPerUnit(200_000L).build();

        when(poReceiptRepository.findByIdempotencyKey("rec-1")).thenReturn(Optional.empty());
        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(po));
        when(purchaseOrderItemRepository.findByPoIdForUpdate(poId)).thenReturn(List.of(poItem));
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(
                SupplierEntity.builder().id(supplierId).name("NCC Thực Phẩm Miền Trung").build()));
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(invItem));
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of(invItem));

        ReceivePurchaseOrderRequest req = ReceivePurchaseOrderRequest.builder()
                .items(List.of(ReceivePurchaseOrderItemRequest.builder()
                        .itemId(itemId)
                        .quantityReceived(new BigDecimal("5.000"))
                        .qualityStatus("ACCEPTED")
                        .build()))
                .build();

        PurchaseOrderResponse res = purchaseOrderService.receivePurchaseOrder(poId, req, "rec-1");

        assertThat(res.getStatus()).isEqualTo("RECEIVED");
        assertThat(res.getReceivedBy()).isEqualTo(ownerId);
        assertThat(res.getReceivedAt()).isNotNull();
        assertThat(invItem.getCurrentStock()).isEqualByComparingTo("15.000");
        assertThat(invItem.getCostPerUnit()).isEqualTo(220_000L);

        ArgumentCaptor<InventoryTransactionEntity> txCaptor = ArgumentCaptor.forClass(InventoryTransactionEntity.class);
        verify(inventoryTransactionRepository, times(1)).save(txCaptor.capture());
        InventoryTransactionEntity tx = txCaptor.getValue();
        assertThat(tx.getTransactionType()).isEqualTo("PURCHASE_IN");
        assertThat(tx.getReferenceId()).isEqualTo(poId);
        assertThat(tx.getBalanceAfter()).isEqualByComparingTo("15.000");
        assertThat(tx.getNotes()).contains("NCC Thực Phẩm Miền Trung");

        verify(poReceiptRepository, times(1)).save(any(PoReceiptEntity.class));
    }

    @Test
    @DisplayName("6 & 9. Nhận vượt số đặt -> 400; nhận khi DRAFT -> 409; nhận 1 phần -> vẫn ORDERED")
    void receivePurchaseOrder_overReceivePartialAndDraft() {
        UUID poId = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();

        // PO DRAFT -> 409
        PurchaseOrderEntity draftPo = PurchaseOrderEntity.builder().id(poId).status("DRAFT").build();
        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(draftPo));
        assertThatThrownBy(() -> purchaseOrderService.receivePurchaseOrder(poId,
                ReceivePurchaseOrderRequest.builder()
                        .items(List.of(ReceivePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityReceived(BigDecimal.ONE).qualityStatus("ACCEPTED").build()))
                        .build(),
                null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        // PO ORDERED: đã đặt 10, nhận 4 -> vẫn ORDERED; nhận tiếp 7 (> 6 còn lại) -> 400
        PurchaseOrderEntity orderedPo = PurchaseOrderEntity.builder()
                .id(poId).poCode("PO-20261202-02").supplierId(supplierId).status("ORDERED")
                .orderedBy(ownerId).createdAt(Instant.now()).updatedAt(Instant.now()).build();
        PurchaseOrderItemEntity poItem = PurchaseOrderItemEntity.builder()
                .id(UUID.randomUUID()).poId(poId).inventoryItemId(itemId)
                .quantityOrdered(new BigDecimal("10.000")).quantityReceived(new BigDecimal("0.000"))
                .unitCost(100_000L).qualityStatus("PENDING").build();
        InventoryItemEntity invItem = InventoryItemEntity.builder()
                .id(itemId).name("Xương bò").unit("kg")
                .currentStock(new BigDecimal("5.000")).costPerUnit(90_000L).build();

        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(orderedPo));
        when(purchaseOrderItemRepository.findByPoIdForUpdate(poId)).thenReturn(List.of(poItem));
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(
                SupplierEntity.builder().id(supplierId).name("NCC").build()));
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(invItem));
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of(invItem));

        PurchaseOrderResponse partialRes = purchaseOrderService.receivePurchaseOrder(poId,
                ReceivePurchaseOrderRequest.builder()
                        .items(List.of(ReceivePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityReceived(new BigDecimal("4.000")).qualityStatus("ACCEPTED").build()))
                        .build(),
                null);
        assertThat(partialRes.getStatus()).isEqualTo("ORDERED");
        assertThat(poItem.getQuantityReceived()).isEqualByComparingTo("4.000");

        // Nhận tiếp 7 > 6 còn lại -> 400
        assertThatThrownBy(() -> purchaseOrderService.receivePurchaseOrder(poId,
                ReceivePurchaseOrderRequest.builder()
                        .items(List.of(ReceivePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityReceived(new BigDecimal("7.000")).qualityStatus("ACCEPTED").build()))
                        .build(),
                null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    @DisplayName("7. REJECTED thiếu lý do -> 400; REJECTED có lý do -> không cộng kho, không ghi ledger")
    void receivePurchaseOrder_rejectedValidationAndBehavior() {
        UUID poId = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();

        PurchaseOrderEntity po = PurchaseOrderEntity.builder()
                .id(poId).poCode("PO-20261202-03").supplierId(supplierId).status("ORDERED")
                .orderedBy(ownerId).createdAt(Instant.now()).updatedAt(Instant.now()).build();
        PurchaseOrderItemEntity poItem = PurchaseOrderItemEntity.builder()
                .id(UUID.randomUUID()).poId(poId).inventoryItemId(itemId)
                .quantityOrdered(new BigDecimal("5.000")).quantityReceived(BigDecimal.ZERO)
                .unitCost(100_000L).qualityStatus("PENDING").build();

        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(po));
        when(purchaseOrderItemRepository.findByPoIdForUpdate(poId)).thenReturn(List.of(poItem));

        // Thiếu rejectionReason -> 400
        assertThatThrownBy(() -> purchaseOrderService.receivePurchaseOrder(poId,
                ReceivePurchaseOrderRequest.builder()
                        .items(List.of(ReceivePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityReceived(BigDecimal.ZERO)
                                .qualityStatus("REJECTED").rejectionReason("  ").build()))
                        .build(),
                null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        // Có lý do -> REJECTED, không cộng kho, không ghi ledger
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(
                SupplierEntity.builder().id(supplierId).name("NCC").build()));
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of());

        PurchaseOrderResponse res = purchaseOrderService.receivePurchaseOrder(poId,
                ReceivePurchaseOrderRequest.builder()
                        .items(List.of(ReceivePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityReceived(BigDecimal.ZERO)
                                .qualityStatus("REJECTED").rejectionReason("Hàng bị ôi thiu").build()))
                        .build(),
                null);

        assertThat(res.getStatus()).isEqualTo("RECEIVED");
        assertThat(poItem.getQualityStatus()).isEqualTo("REJECTED");
        assertThat(poItem.getRejectionReason()).isEqualTo("Hàng bị ôi thiu");
        verify(inventoryItemRepository, never()).save(any());
        verify(inventoryTransactionRepository, never()).save(any());
    }

    @Test
    @DisplayName("8. Idempotency nhận hàng: gửi lại cùng key -> trả kết quả cũ; khác po_id -> 409")
    void receivePurchaseOrder_idempotencyReplayAndConflict() {
        UUID poId1 = UUID.randomUUID();
        UUID poId2 = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();

        PoReceiptEntity existingReceipt = PoReceiptEntity.builder()
                .id(UUID.randomUUID()).poId(poId1).idempotencyKey("rec-idem-1").build();
        PurchaseOrderEntity po1 = PurchaseOrderEntity.builder()
                .id(poId1).poCode("PO-20261202-04").supplierId(supplierId).status("RECEIVED")
                .orderedBy(ownerId).createdAt(Instant.now()).updatedAt(Instant.now()).build();

        when(poReceiptRepository.findByIdempotencyKey("rec-idem-1")).thenReturn(Optional.of(existingReceipt));
        when(purchaseOrderRepository.findById(poId1)).thenReturn(Optional.of(po1));
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(
                SupplierEntity.builder().id(supplierId).name("NCC").build()));
        when(purchaseOrderItemRepository.findByPoId(poId1)).thenReturn(List.of());

        ReceivePurchaseOrderRequest req = ReceivePurchaseOrderRequest.builder()
                .items(List.of(ReceivePurchaseOrderItemRequest.builder()
                        .itemId(UUID.randomUUID()).quantityReceived(BigDecimal.ONE).qualityStatus("ACCEPTED").build()))
                .build();

        PurchaseOrderResponse replay = purchaseOrderService.receivePurchaseOrder(poId1, req, "rec-idem-1");
        assertThat(replay.getId()).isEqualTo(poId1);
        verify(inventoryItemRepository, never()).save(any());
        verify(inventoryTransactionRepository, never()).save(any());

        // Replay với po_id khác -> 409
        assertThatThrownBy(() -> purchaseOrderService.receivePurchaseOrder(poId2, req, "rec-idem-1"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("10. Cancel DRAFT/ORDERED -> CANCELLED; cancel RECEIVED/CANCELLED -> 409")
    void cancelPurchaseOrder_stateTransitions() {
        UUID poId = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();

        PurchaseOrderEntity draftPo = PurchaseOrderEntity.builder()
                .id(poId).poCode("PO-1").supplierId(supplierId).status("DRAFT")
                .orderedBy(ownerId).createdAt(Instant.now()).updatedAt(Instant.now()).build();
        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(draftPo));
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(
                SupplierEntity.builder().id(supplierId).name("NCC").build()));
        when(purchaseOrderItemRepository.findByPoIdForUpdate(poId)).thenReturn(List.of());
        when(purchaseOrderItemRepository.findByPoId(poId)).thenReturn(List.of());

        assertThat(purchaseOrderService.cancelPurchaseOrder(poId).getStatus()).isEqualTo("CANCELLED");

        PurchaseOrderEntity orderedPo = PurchaseOrderEntity.builder()
                .id(poId).poCode("PO-2").supplierId(supplierId).status("ORDERED")
                .orderedBy(ownerId).createdAt(Instant.now()).updatedAt(Instant.now()).build();
        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(orderedPo));
        assertThat(purchaseOrderService.cancelPurchaseOrder(poId).getStatus()).isEqualTo("CANCELLED");

        PurchaseOrderEntity receivedPo = PurchaseOrderEntity.builder().id(poId).status("RECEIVED").build();
        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(receivedPo));
        assertThatThrownBy(() -> purchaseOrderService.cancelPurchaseOrder(poId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        PurchaseOrderEntity cancelledPo = PurchaseOrderEntity.builder().id(poId).status("CANCELLED").build();
        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(cancelledPo));
        assertThatThrownBy(() -> purchaseOrderService.cancelPurchaseOrder(poId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("12. GET /suppliers -> trả đúng 2 NCC seed đang active")
    void getActiveSuppliers_returnsActiveSuppliers() {
        when(supplierRepository.findByIsActiveTrueOrderByNameAsc()).thenReturn(List.of(
                SupplierEntity.builder().id(UUID.randomUUID()).name("Chợ Hàn — Sạp Rau Củ").isActive(true).build(),
                SupplierEntity.builder().id(UUID.randomUUID()).name("NCC Thực Phẩm Miền Trung").isActive(true).build()));

        List<SupplierSummaryResponse> suppliers = purchaseOrderService.getActiveSuppliers();
        assertThat(suppliers).hasSize(2);
        assertThat(suppliers).extracting(SupplierSummaryResponse::getName)
                .containsExactly("Chợ Hàn — Sạp Rau Củ", "NCC Thực Phẩm Miền Trung");
    }

    @Test
    @DisplayName("MF 1.1: createPurchaseOrder trùng itemId -> 400 BAD_REQUEST, không lưu PO")
    void createPurchaseOrder_duplicateItemId_throws400() {
        UUID supplierId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(
                SupplierEntity.builder().id(supplierId).name("NCC").isActive(true).build()));

        CreatePurchaseOrderRequest req = CreatePurchaseOrderRequest.builder()
                .supplierId(supplierId)
                .items(List.of(
                        CreatePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityOrdered(new BigDecimal("2")).unitCost(10_000L).build(),
                        CreatePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityOrdered(new BigDecimal("3")).unitCost(10_000L).build()))
                .build();

        assertThatThrownBy(() -> purchaseOrderService.createPurchaseOrder(req))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(purchaseOrderRepository, never()).saveAndFlush(any());
        verify(purchaseOrderItemRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("MF 1.1: receivePurchaseOrder trùng itemId (6 + 6 trên đặt 10) -> 400 BAD_REQUEST, không cộng kho")
    void receivePurchaseOrder_duplicateItemId_throws400WithoutMutatingStock() {
        UUID poId = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();

        PurchaseOrderEntity po = PurchaseOrderEntity.builder()
                .id(poId).poCode("PO-20261202-10").supplierId(supplierId).status("ORDERED")
                .orderedBy(ownerId).createdAt(Instant.now()).updatedAt(Instant.now()).build();
        PurchaseOrderItemEntity poItem = PurchaseOrderItemEntity.builder()
                .id(UUID.randomUUID()).poId(poId).inventoryItemId(itemId)
                .quantityOrdered(new BigDecimal("10.000")).quantityReceived(new BigDecimal("0.000"))
                .unitCost(100_000L).qualityStatus("PENDING").build();

        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(po));
        when(purchaseOrderItemRepository.findByPoIdForUpdate(poId)).thenReturn(List.of(poItem));

        ReceivePurchaseOrderRequest req = ReceivePurchaseOrderRequest.builder()
                .items(List.of(
                        ReceivePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityReceived(new BigDecimal("6.000")).qualityStatus("ACCEPTED").build(),
                        ReceivePurchaseOrderItemRequest.builder()
                                .itemId(itemId).quantityReceived(new BigDecimal("6.000")).qualityStatus("ACCEPTED").build()))
                .build();

        assertThatThrownBy(() -> purchaseOrderService.receivePurchaseOrder(poId, req, null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        assertThat(poItem.getQuantityReceived()).isEqualByComparingTo("0.000");
        verify(inventoryItemRepository, never()).save(any());
        verify(inventoryTransactionRepository, never()).save(any());
    }

    @Test
    @DisplayName("MF 1.3: cancelPurchaseOrder PO đã nhận một phần -> 409 CONFLICT")
    void cancelPurchaseOrder_partiallyReceived_throws409() {
        UUID poId = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();
        PurchaseOrderEntity orderedPo = PurchaseOrderEntity.builder()
                .id(poId).poCode("PO-20261202-11").supplierId(supplierId).status("ORDERED")
                .orderedBy(ownerId).createdAt(Instant.now()).updatedAt(Instant.now()).build();
        PurchaseOrderItemEntity partialItem = PurchaseOrderItemEntity.builder()
                .id(UUID.randomUUID()).poId(poId).inventoryItemId(UUID.randomUUID())
                .quantityOrdered(new BigDecimal("10.000")).quantityReceived(new BigDecimal("4.000"))
                .unitCost(100_000L).qualityStatus("ACCEPTED").build();

        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(orderedPo));
        when(purchaseOrderItemRepository.findByPoIdForUpdate(poId)).thenReturn(List.of(partialItem));

        assertThatThrownBy(() -> purchaseOrderService.cancelPurchaseOrder(poId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        verify(purchaseOrderRepository, never()).save(any());
    }

    @Test
    @DisplayName("MF 1.4: receivePurchaseOrder race condition -> phát hiện receipt sau khi giữ lock và trả replay 200")
    void receivePurchaseOrder_idempotencyRaceDetectedAfterLock_returnsReplay() {
        UUID poId = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();

        PurchaseOrderEntity po = PurchaseOrderEntity.builder()
                .id(poId).poCode("PO-20261202-12").supplierId(supplierId).status("RECEIVED")
                .orderedBy(ownerId).createdAt(Instant.now()).updatedAt(Instant.now()).build();
        PoReceiptEntity committedByConcurrentTx = PoReceiptEntity.builder()
                .id(UUID.randomUUID()).poId(poId).idempotencyKey("rec-race-1").build();

        // Lần 1 (trước lock): empty; Lần 2 (sau khi giữ lock): đã có receipt do request song song vừa commit
        when(poReceiptRepository.findByIdempotencyKey("rec-race-1"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(committedByConcurrentTx));
        when(purchaseOrderRepository.findByIdForUpdate(poId)).thenReturn(Optional.of(po));
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(
                SupplierEntity.builder().id(supplierId).name("NCC").build()));
        when(purchaseOrderItemRepository.findByPoId(poId)).thenReturn(List.of());

        ReceivePurchaseOrderRequest req = ReceivePurchaseOrderRequest.builder()
                .items(List.of(ReceivePurchaseOrderItemRequest.builder()
                        .itemId(UUID.randomUUID()).quantityReceived(BigDecimal.ONE).qualityStatus("ACCEPTED").build()))
                .build();

        PurchaseOrderResponse replay = purchaseOrderService.receivePurchaseOrder(poId, req, "rec-race-1");
        assertThat(replay.getId()).isEqualTo(poId);
        assertThat(replay.getStatus()).isEqualTo("RECEIVED");
        verify(inventoryItemRepository, never()).save(any());
        verify(inventoryTransactionRepository, never()).save(any());
        verify(poReceiptRepository, never()).save(any());
    }
}
