package com.restaurantos.service;

import com.restaurantos.dto.InventoryStockInRequest;
import com.restaurantos.dto.InventoryStockInResponse;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.InventoryTransactionEntity;
import com.restaurantos.entity.SupplierEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import com.restaurantos.repository.SupplierRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private InventoryItemRepository inventoryItemRepository;

    @Mock
    private SupplierRepository supplierRepository;

    @Mock
    private InventoryTransactionRepository inventoryTransactionRepository;

    @Mock
    private DishRecipeRepository dishRecipeRepository;

    @Mock
    private DishRepository dishRepository;

    @InjectMocks
    private InventoryService inventoryService;

    private UUID managerId;

    @BeforeEach
    void setUpAuth() {
        managerId = UUID.randomUUID();
        UserEntity manager = UserEntity.builder()
                .id(managerId)
                .username("manager1")
                .fullName("Quản lý Ca")
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(manager, null, List.of()));
    }

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("getInventoryItems lowStock=true chỉ trả low/out, không param trả đủ")
    void getInventoryItems_lowStockTrue_filtersLowAndOutOnly() {
        List<InventoryItemEntity> items = List.of(
                inventoryItem("Rau sống", "1.800", "3.000"),
                inventoryItem("Trà lài", "0.400", "1.000"),
                inventoryItem("Muối biển", "0.000", "1.000"),
                inventoryItem("Thịt bò nạm", "16.500", "5.000"));
        when(inventoryItemRepository.findAll(any(Sort.class))).thenReturn(items);

        assertThat(inventoryService.getInventoryItems(null, null, true))
                .extracting(dto -> dto.getName() + ":" + dto.getStatus())
                .containsExactly("Rau sống:low", "Trà lài:low", "Muối biển:out");
        assertThat(inventoryService.getInventoryItems(null, null, null)).hasSize(4);
        assertThat(inventoryService.getInventoryItems(null, null, false)).hasSize(4);
    }

    private InventoryItemEntity inventoryItem(String name, String stock, String threshold) {
        return InventoryItemEntity.builder()
                .id(UUID.randomUUID())
                .code("NL-" + name.hashCode())
                .name(name)
                .unit("kg")
                .currentStock(new BigDecimal(stock))
                .minimumThreshold(new BigDecimal(threshold))
                .costPerUnit(10000L)
                .build();
    }

    @Test
    @DisplayName("stockIn hợp lệ -> tồn kho tăng đúng số, giá mới = bình quân gia quyền làm tròn VND, ledger PURCHASE_IN khớp")
    void stockIn_valid_updatesStockWeightedAverageCostAndWritesLedger() {
        UUID itemId = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();

        // Tồn cũ: 10.000 kg * 200,000 = 2,000,000; Nhập mới: 5.000 kg * 260,001 = 1,300,005
        // Tổng = 3,300,005 / 15 = 220,000.333 -> làm tròn VND = 220,000
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId)
                .code("NL-BO-NAM")
                .name("Thịt bò nạm")
                .unit("kg")
                .currentStock(new BigDecimal("10.000"))
                .minimumThreshold(new BigDecimal("5.000"))
                .costPerUnit(200_000L)
                .build();

        SupplierEntity supplier = SupplierEntity.builder()
                .id(supplierId)
                .name("NCC Thực Phẩm Miền Trung")
                .build();

        when(inventoryTransactionRepository.findByIdempotencyKey("idem-stockin-1")).thenReturn(Optional.empty());
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(supplier));

        InventoryStockInRequest req = InventoryStockInRequest.builder()
                .itemId(itemId)
                .quantity(new BigDecimal("5.000"))
                .unitCost(260_001L)
                .supplierId(supplierId)
                .notes("Nhập ca sáng")
                .idempotencyKey("idem-stockin-1")
                .build();

        InventoryStockInResponse res = inventoryService.stockIn(req);

        assertThat(res.getItemId()).isEqualTo(itemId);
        assertThat(res.getNewStock()).isEqualByComparingTo("15.000");
        assertThat(res.getBalanceAfter()).isEqualByComparingTo("15.000");
        assertThat(res.getNewCostPerUnit()).isEqualTo(220_000L);
        assertThat(res.getTransactionId()).isNotNull();

        assertThat(item.getCurrentStock()).isEqualByComparingTo("15.000");
        assertThat(item.getCostPerUnit()).isEqualTo(220_000L);

        verify(inventoryItemRepository, times(1)).findByIdForUpdate(itemId);
        verify(inventoryItemRepository, never()).findById(any());

        ArgumentCaptor<InventoryTransactionEntity> txCaptor = ArgumentCaptor.forClass(InventoryTransactionEntity.class);
        verify(inventoryTransactionRepository, times(1)).save(txCaptor.capture());

        InventoryTransactionEntity savedTx = txCaptor.getValue();
        assertThat(savedTx.getId()).isEqualTo(res.getTransactionId());
        assertThat(savedTx.getInventoryItemId()).isEqualTo(itemId);
        assertThat(savedTx.getTransactionType()).isEqualTo("PURCHASE_IN");
        assertThat(savedTx.getQuantityChange()).isEqualByComparingTo("5.000");
        assertThat(savedTx.getBalanceAfter()).isEqualByComparingTo("15.000");
        assertThat(savedTx.getCostPrice()).isEqualTo(260_001L);
        assertThat(savedTx.getReferenceId()).isNull();
        assertThat(savedTx.getNotes()).contains("NCC Thực Phẩm Miền Trung").contains("Nhập ca sáng");
        assertThat(savedTx.getPerformedBy()).isEqualTo(managerId);
        assertThat(savedTx.getIdempotencyKey()).isEqualTo("idem-stockin-1");
    }

    @Test
    @DisplayName("stockIn bình quân gia quyền làm tròn HALF_UP lên VND nguyên")
    void stockIn_weightedAverageRoundsHalfUpToVnd() {
        UUID itemId = UUID.randomUUID();
        // Tồn cũ: 2 * 100,000 = 200,000; Nhập mới: 1 * 100,002 = 100,002 -> 300,002 / 3 = 100,000.666... -> 100,001
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId)
                .name("Cà phê")
                .unit("kg")
                .currentStock(new BigDecimal("2.000"))
                .minimumThreshold(new BigDecimal("1.000"))
                .costPerUnit(100_000L)
                .build();

        when(inventoryTransactionRepository.findByIdempotencyKey("idem-round")).thenReturn(Optional.empty());
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));

        InventoryStockInResponse res = inventoryService.stockIn(InventoryStockInRequest.builder()
                .itemId(itemId)
                .quantity(new BigDecimal("1.000"))
                .unitCost(100_002L)
                .idempotencyKey("idem-round")
                .build());

        assertThat(res.getNewCostPerUnit()).isEqualTo(100_001L);
    }

    @Test
    @DisplayName("stockIn trùng idempotencyKey -> trả kết quả lần trước, không cộng kho và không ghi ledger lần 2")
    void stockIn_duplicateIdempotencyKey_doesNotDoubleIncrement() {
        UUID itemId = UUID.randomUUID();
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId)
                .name("Bún tươi")
                .unit("kg")
                .currentStock(new BigDecimal("8.000"))
                .minimumThreshold(new BigDecimal("3.000"))
                .costPerUnit(18_000L)
                .build();

        InventoryStockInRequest req = InventoryStockInRequest.builder()
                .itemId(itemId)
                .quantity(new BigDecimal("4.000"))
                .unitCost(21_000L)
                .idempotencyKey("idem-dup-1")
                .build();

        when(inventoryTransactionRepository.findByIdempotencyKey("idem-dup-1")).thenReturn(Optional.empty());
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
        when(inventoryItemRepository.findById(itemId)).thenReturn(Optional.of(item));

        InventoryStockInResponse first = inventoryService.stockIn(req);
        assertThat(first.getNewStock()).isEqualByComparingTo("12.000");
        assertThat(first.getNewCostPerUnit()).isEqualTo(19_000L);

        InventoryTransactionEntity recordedTx = InventoryTransactionEntity.builder()
                .id(first.getTransactionId())
                .inventoryItemId(itemId)
                .transactionType("PURCHASE_IN")
                .quantityChange(new BigDecimal("4.000"))
                .balanceAfter(new BigDecimal("12.000"))
                .costPrice(21_000L)
                .idempotencyKey("idem-dup-1")
                .performedBy(managerId)
                .build();
        when(inventoryTransactionRepository.findByIdempotencyKey("idem-dup-1"))
                .thenReturn(Optional.of(recordedTx));

        InventoryStockInResponse second = inventoryService.stockIn(req);

        assertThat(second.getTransactionId()).isEqualTo(first.getTransactionId());
        assertThat(second.getNewStock()).isEqualByComparingTo("12.000");
        assertThat(second.getBalanceAfter()).isEqualByComparingTo("12.000");
        assertThat(second.getNewCostPerUnit()).isEqualTo(19_000L);
        assertThat(item.getCurrentStock()).isEqualByComparingTo("12.000");

        verify(inventoryItemRepository, times(1)).save(any());
        verify(inventoryTransactionRepository, times(1)).save(any());
    }

    @Test
    @DisplayName("stockIn quantity <= 0 -> ném 400 BAD_REQUEST")
    void stockIn_nonPositiveQuantity_throws400() {
        UUID itemId = UUID.randomUUID();

        InventoryStockInRequest zeroReq = InventoryStockInRequest.builder()
                .itemId(itemId)
                .quantity(BigDecimal.ZERO)
                .unitCost(50_000L)
                .idempotencyKey("idem-zero")
                .build();

        assertThatThrownBy(() -> inventoryService.stockIn(zeroReq))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        InventoryStockInRequest negReq = InventoryStockInRequest.builder()
                .itemId(itemId)
                .quantity(new BigDecimal("-3.5"))
                .unitCost(50_000L)
                .idempotencyKey("idem-neg")
                .build();

        assertThatThrownBy(() -> inventoryService.stockIn(negReq))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(inventoryItemRepository, never()).save(any());
        verify(inventoryTransactionRepository, never()).save(any());
    }

    @Test
    @DisplayName("stockIn unitCost < 0 -> ném 400 BAD_REQUEST")
    void stockIn_negativeUnitCost_throws400() {
        InventoryStockInRequest badCostReq = InventoryStockInRequest.builder()
                .itemId(UUID.randomUUID())
                .quantity(new BigDecimal("2.0"))
                .unitCost(-1000L)
                .idempotencyKey("idem-neg-cost")
                .build();

        assertThatThrownBy(() -> inventoryService.stockIn(badCostReq))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(inventoryItemRepository, never()).save(any());
        verify(inventoryTransactionRepository, never()).save(any());
    }

    @Test
    @DisplayName("stockIn item không tồn tại -> ném 404 ResourceNotFoundException")
    void stockIn_itemNotFound_throws404() {
        UUID missingId = UUID.randomUUID();
        when(inventoryTransactionRepository.findByIdempotencyKey("idem-404")).thenReturn(Optional.empty());
        when(inventoryItemRepository.findByIdForUpdate(missingId)).thenReturn(Optional.empty());

        InventoryStockInRequest req = InventoryStockInRequest.builder()
                .itemId(missingId)
                .quantity(new BigDecimal("5.0"))
                .unitCost(100_000L)
                .idempotencyKey("idem-404")
                .build();

        assertThatThrownBy(() -> inventoryService.stockIn(req))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("stockIn không có user trong SecurityContext -> ném 401 UNAUTHORIZED")
    void stockIn_withoutAuthenticatedUser_throws401() {
        SecurityContextHolder.clearContext();

        InventoryStockInRequest req = InventoryStockInRequest.builder()
                .itemId(UUID.randomUUID())
                .quantity(new BigDecimal("5.0"))
                .unitCost(100_000L)
                .idempotencyKey("idem-401")
                .build();

        assertThatThrownBy(() -> inventoryService.stockIn(req))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    @DisplayName("stockIn quantity 0.0004 (làm tròn scale 3 = 0.000) -> ném 400 BAD_REQUEST")
    void stockIn_tinyQuantityRoundingToZero_throws400() {
        UUID itemId = UUID.randomUUID();
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId)
                .name("Muối biển")
                .unit("kg")
                .currentStock(new BigDecimal("3.000"))
                .minimumThreshold(new BigDecimal("1.000"))
                .costPerUnit(15_000L)
                .build();

        when(inventoryTransactionRepository.findByIdempotencyKey("idem-tiny")).thenReturn(Optional.empty());
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));

        InventoryStockInRequest req = InventoryStockInRequest.builder()
                .itemId(itemId)
                .quantity(new BigDecimal("0.0004"))
                .unitCost(15_000L)
                .idempotencyKey("idem-tiny")
                .build();

        assertThatThrownBy(() -> inventoryService.stockIn(req))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(inventoryItemRepository, never()).save(any());
        verify(inventoryTransactionRepository, never()).save(any());
    }

    @Test
    @DisplayName("stockIn trùng idempotencyKey nhưng khác itemId -> ném 409 CONFLICT")
    void stockIn_duplicateIdempotencyKeyDifferentItem_throws409() {
        UUID originalItemId = UUID.randomUUID();
        UUID anotherItemId = UUID.randomUUID();

        InventoryTransactionEntity recordedTx = InventoryTransactionEntity.builder()
                .id(UUID.randomUUID())
                .inventoryItemId(originalItemId)
                .transactionType("PURCHASE_IN")
                .quantityChange(new BigDecimal("4.000"))
                .balanceAfter(new BigDecimal("12.000"))
                .costPrice(21_000L)
                .idempotencyKey("idem-conflict")
                .performedBy(managerId)
                .build();

        when(inventoryTransactionRepository.findByIdempotencyKey("idem-conflict"))
                .thenReturn(Optional.of(recordedTx));

        InventoryStockInRequest req = InventoryStockInRequest.builder()
                .itemId(anotherItemId)
                .quantity(new BigDecimal("4.000"))
                .unitCost(21_000L)
                .idempotencyKey("idem-conflict")
                .build();

        assertThatThrownBy(() -> inventoryService.stockIn(req))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        verify(inventoryItemRepository, never()).findByIdForUpdate(any());
        verify(inventoryItemRepository, never()).save(any());
    }

    @Test
    @DisplayName("stockIn supplierId không tồn tại -> ném 400 BAD_REQUEST")
    void stockIn_missingSupplier_throws400() {
        UUID itemId = UUID.randomUUID();
        UUID missingSupplierId = UUID.randomUUID();
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId)
                .name("Thịt bò nạm")
                .unit("kg")
                .currentStock(new BigDecimal("10.000"))
                .minimumThreshold(new BigDecimal("5.000"))
                .costPerUnit(280_000L)
                .build();

        when(inventoryTransactionRepository.findByIdempotencyKey("idem-bad-sup")).thenReturn(Optional.empty());
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
        when(supplierRepository.findById(missingSupplierId)).thenReturn(Optional.empty());

        InventoryStockInRequest req = InventoryStockInRequest.builder()
                .itemId(itemId)
                .quantity(new BigDecimal("5.000"))
                .unitCost(280_000L)
                .supplierId(missingSupplierId)
                .idempotencyKey("idem-bad-sup")
                .build();

        assertThatThrownBy(() -> inventoryService.stockIn(req))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(inventoryItemRepository, never()).save(any());
        verify(inventoryTransactionRepository, never()).save(any());
    }
}
