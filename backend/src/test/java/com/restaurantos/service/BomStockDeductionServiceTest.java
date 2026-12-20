package com.restaurantos.service;

import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.DishPortionLedgerEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.InventoryTransactionEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.DishPortionLedgerRepository;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BomStockDeductionServiceTest {

    @Mock
    private DishRecipeRepository dishRecipeRepository;

    @Mock
    private DishPortionRepository dishPortionRepository;

    @Mock
    private DishPortionLedgerRepository dishPortionLedgerRepository;

    @Mock
    private DishRepository dishRepository;

    @Mock
    private InventoryItemRepository inventoryItemRepository;

    @Mock
    private InventoryTransactionRepository inventoryTransactionRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private KdsStockService kdsStockService;

    @InjectMocks
    private BomStockDeductionService service;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void mockAuthenticatedUser(UUID userId) {
        UserEntity user = new UserEntity();
        user.setId(userId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @Test
    @DisplayName("Trừ kho BOM chính xác theo định lượng + hao hụt với PESSIMISTIC_WRITE lock và ghi sổ cái BOM_DEDUCTION")
    void deductForOrderItems_deductsStockAndWritesLedger() {
        UUID userId = UUID.randomUUID();
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        UUID orderItemId = UUID.randomUUID();
        mockAuthenticatedUser(userId);

        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Phở Bò")
                .isAvailable(true)
                .autoStockoutLock(true)
                .build();

        OrderItemEntity orderItem = OrderItemEntity.builder()
                .id(orderItemId)
                .dishId(dishId)
                .dish(dish)
                .quantity(2)
                .build();

        // 0.100 * 1.10 = 0.110 kg/suất * 2 suất = 0.220 kg
        DishRecipeEntity recipe = DishRecipeEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.100"))
                .wastageRate(new BigDecimal("10.00"))
                .build();

        InventoryItemEntity inv = InventoryItemEntity.builder()
                .id(invId)
                .name("Thịt bò")
                .unit("kg")
                .currentStock(new BigDecimal("5.000"))
                .minimumThreshold(new BigDecimal("1.000"))
                .costPerUnit(200_000L)
                .build();

        when(dishRecipeRepository.findByDishIdIn(Set.of(dishId))).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(inv));
        when(inventoryTransactionRepository.findByIdempotencyKey(
                BomStockDeductionService.buildIdempotencyKey(orderItemId, invId)))
                .thenReturn(Optional.empty());
        when(dishRecipeRepository.findByInventoryItemIdIn(Set.of(invId))).thenReturn(List.of(recipe));
        when(dishRepository.findAllById(Set.of(dishId))).thenReturn(List.of(dish));

        service.deductForOrderItems(List.of(orderItem));

        verify(inventoryItemRepository).findByIdForUpdate(invId);
        assertThat(inv.getCurrentStock()).isEqualByComparingTo("4.780");
        assertThat(dish.getIsAvailable()).isTrue();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<InventoryTransactionEntity>> txCaptor = ArgumentCaptor.forClass(List.class);
        verify(inventoryTransactionRepository).saveAll(txCaptor.capture());
        List<InventoryTransactionEntity> savedTxs = txCaptor.getValue();
        assertThat(savedTxs).hasSize(1);
        InventoryTransactionEntity tx = savedTxs.get(0);
        assertThat(tx.getTransactionType()).isEqualTo(BomStockDeductionService.TRANSACTION_TYPE_BOM_DEDUCTION);
        assertThat(tx.getQuantityChange()).isEqualByComparingTo("-0.220");
        assertThat(tx.getBalanceAfter()).isEqualByComparingTo("4.780");
        assertThat(tx.getCostPrice()).isEqualTo(44_000L);
        assertThat(tx.getPerformedBy()).isEqualTo(userId);
        verify(messagingTemplate).convertAndSend(
                eq(BomStockDeductionService.INVENTORY_STOCK_TOPIC),
                any(BomStockDeductionService.InventoryStockEvent.class));
    }

    @Test
    @DisplayName("Chống trừ đúp với prep-batch: khi available_portions đủ thì chỉ trừ suất đã sơ chế + ghi dish_portion_ledger, không trừ nguyên liệu thô")
    void deductForOrderItems_usesPreppedPortionsFirstAndSkipsRawDeduction() {
        UUID userId = UUID.randomUUID();
        UUID dishId = UUID.randomUUID();
        UUID portionId = UUID.randomUUID();
        UUID orderItemId = UUID.randomUUID();
        mockAuthenticatedUser(userId);

        DishPortionEntity portion = DishPortionEntity.builder()
                .id(portionId)
                .dishId(dishId)
                .availablePortions(5)
                .isDefault(true)
                .build();

        OrderItemEntity orderItem = OrderItemEntity.builder()
                .id(orderItemId)
                .dishId(dishId)
                .portionId(portionId)
                .quantity(2)
                .build();

        DishEntity batchDish = DishEntity.builder()
                .id(dishId)
                .name("Cơm Tấm")
                .isBatchCooked(true)
                .build();
        when(dishRepository.findAllById(Set.of(dishId))).thenReturn(List.of(batchDish));
        when(dishPortionRepository.findByIdForUpdate(portionId)).thenReturn(Optional.of(portion));
        when(dishPortionLedgerRepository.existsByPortionIdAndReferenceIdAndReason(
                portionId, orderItemId, BomStockDeductionService.PORTION_LEDGER_REASON_SALE_ORDER))
                .thenReturn(false);

        service.deductForOrderItems(List.of(orderItem));

        assertThat(portion.getAvailablePortions()).isEqualTo(3);
        verify(dishPortionRepository).saveAll(any());
        verify(dishPortionLedgerRepository).saveAll(anyList());
        verify(dishRecipeRepository, never()).findByDishIdIn(any());
        verify(inventoryItemRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("Idempotency nhánh available_portions: nếu orderItem đã có dòng SALE_ORDER trong dish_portion_ledger thì bỏ qua không trừ lại")
    void deductForOrderItems_skipsDuplicatePortionDeduction() {
        UUID userId = UUID.randomUUID();
        UUID dishId = UUID.randomUUID();
        UUID portionId = UUID.randomUUID();
        UUID orderItemId = UUID.randomUUID();
        mockAuthenticatedUser(userId);

        DishPortionEntity portion = DishPortionEntity.builder()
                .id(portionId)
                .dishId(dishId)
                .availablePortions(5)
                .isDefault(true)
                .build();

        OrderItemEntity orderItem = OrderItemEntity.builder()
                .id(orderItemId)
                .dishId(dishId)
                .portionId(portionId)
                .quantity(2)
                .build();

        DishEntity batchDish = DishEntity.builder()
                .id(dishId)
                .name("Cơm Tấm")
                .isBatchCooked(true)
                .build();
        when(dishRepository.findAllById(Set.of(dishId))).thenReturn(List.of(batchDish));
        when(dishPortionRepository.findByIdForUpdate(portionId)).thenReturn(Optional.of(portion));
        when(dishPortionLedgerRepository.existsByPortionIdAndReferenceIdAndReason(
                portionId, orderItemId, BomStockDeductionService.PORTION_LEDGER_REASON_SALE_ORDER))
                .thenReturn(true);

        service.deductForOrderItems(List.of(orderItem));

        assertThat(portion.getAvailablePortions()).isEqualTo(5);
        verify(dishPortionRepository, never()).saveAll(any());
        verify(dishPortionLedgerRepository, never()).saveAll(anyList());
        verify(inventoryItemRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("Trừ kết hợp prep-batch + nguyên liệu thô: available_portions=1, đặt 3 suất -> trừ 1 prep và 2 suất nguyên liệu thô")
    void deductForOrderItems_deductsPartialPrepAndRemainingRawBom() {
        UUID userId = UUID.randomUUID();
        UUID dishId = UUID.randomUUID();
        UUID portionId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        UUID orderItemId = UUID.randomUUID();
        mockAuthenticatedUser(userId);

        DishPortionEntity portion = DishPortionEntity.builder()
                .id(portionId)
                .dishId(dishId)
                .availablePortions(1)
                .isDefault(true)
                .build();

        OrderItemEntity orderItem = OrderItemEntity.builder()
                .id(orderItemId)
                .dishId(dishId)
                .portionId(portionId)
                .dishNameSnapshot("Phở Bò")
                .quantity(3)
                .build();

        DishRecipeEntity recipe = DishRecipeEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.100"))
                .wastageRate(BigDecimal.ZERO)
                .build();

        InventoryItemEntity inv = InventoryItemEntity.builder()
                .id(invId)
                .name("Thịt bò")
                .unit("kg")
                .currentStock(new BigDecimal("5.000"))
                .minimumThreshold(new BigDecimal("1.000"))
                .costPerUnit(200_000L)
                .build();

        DishEntity batchDish = DishEntity.builder()
                .id(dishId)
                .name("Phở Bò")
                .isBatchCooked(true)
                .build();
        when(dishRepository.findAllById(Set.of(dishId))).thenReturn(List.of(batchDish));
        when(dishPortionRepository.findByIdForUpdate(portionId)).thenReturn(Optional.of(portion));
        when(dishRecipeRepository.findByDishIdIn(Set.of(dishId))).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(inv));
        when(inventoryTransactionRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(dishRecipeRepository.findByInventoryItemIdIn(Set.of(invId))).thenReturn(List.of());

        service.deductForOrderItems(List.of(orderItem));

        assertThat(portion.getAvailablePortions()).isEqualTo(0);
        // Chỉ trừ cho 2 suất còn lại: 2 * 0.100 = 0.200 kg => 5.000 - 0.200 = 4.800
        assertThat(inv.getCurrentStock()).isEqualByComparingTo("4.800");
    }

    @Test
    @DisplayName("Idempotent: nếu orderItem đã trừ kho trước đó thì bỏ qua, không trừ đúp")
    void deductForOrderItems_skipsAlreadyDeductedItem() {
        UUID userId = UUID.randomUUID();
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        UUID orderItemId = UUID.randomUUID();
        mockAuthenticatedUser(userId);

        OrderItemEntity orderItem = OrderItemEntity.builder()
                .id(orderItemId)
                .dishId(dishId)
                .quantity(1)
                .build();

        DishRecipeEntity recipe = DishRecipeEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.200"))
                .wastageRate(BigDecimal.ZERO)
                .build();

        InventoryItemEntity inv = InventoryItemEntity.builder()
                .id(invId)
                .name("Thịt bò")
                .currentStock(new BigDecimal("3.000"))
                .minimumThreshold(new BigDecimal("0.500"))
                .costPerUnit(200_000L)
                .build();

        when(dishRecipeRepository.findByDishIdIn(Set.of(dishId))).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(inv));
        when(inventoryTransactionRepository.findByIdempotencyKey(
                BomStockDeductionService.buildIdempotencyKey(orderItemId, invId)))
                .thenReturn(Optional.of(new InventoryTransactionEntity()));

        service.deductForOrderItems(List.of(orderItem));

        assertThat(inv.getCurrentStock()).isEqualByComparingTo("3.000");
        verify(inventoryItemRepository, never()).saveAll(anyList());
        verify(inventoryTransactionRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("Throw 401 UNAUTHORIZED ngay đầu hàm nếu không xác định được actor trong SecurityContext")
    void deductForOrderItems_throwsUnauthorizedWhenNoActor() {
        UUID dishId = UUID.randomUUID();
        UUID orderItemId = UUID.randomUUID();

        OrderItemEntity orderItem = OrderItemEntity.builder()
                .id(orderItemId)
                .dishId(dishId)
                .quantity(1)
                .build();

        assertThatThrownBy(() -> service.deductForOrderItems(List.of(orderItem)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));

        verify(dishPortionRepository, never()).findByIdForUpdate(any());
        verify(inventoryItemRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("Tự động ép tồn về 0 khi không đủ kho và tự khóa món nếu bật autoStockoutLock")
    void deductForOrderItems_clampsToZeroAndAutoLocksDish() {
        UUID userId = UUID.randomUUID();
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        UUID orderItemId = UUID.randomUUID();
        mockAuthenticatedUser(userId);

        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Bò Bít Tết")
                .isAvailable(true)
                .autoStockoutLock(true)
                .build();

        OrderItemEntity orderItem = OrderItemEntity.builder()
                .id(orderItemId)
                .dishId(dishId)
                .dish(dish)
                .quantity(3)
                .build();

        DishRecipeEntity recipe = DishRecipeEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.250"))
                .wastageRate(BigDecimal.ZERO)
                .build();

        InventoryItemEntity inv = InventoryItemEntity.builder()
                .id(invId)
                .name("Thăn ngoại bò")
                .unit("kg")
                .currentStock(new BigDecimal("0.400"))
                .minimumThreshold(new BigDecimal("0.500"))
                .costPerUnit(350_000L)
                .build();

        when(dishRecipeRepository.findByDishIdIn(Set.of(dishId))).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(inv));
        when(inventoryTransactionRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(dishRecipeRepository.findByInventoryItemIdIn(Set.of(invId))).thenReturn(List.of(recipe));
        when(dishRepository.findAllById(Set.of(dishId))).thenReturn(List.of(dish));

        service.deductForOrderItems(List.of(orderItem));

        assertThat(inv.getCurrentStock()).isEqualByComparingTo("0.000");
        assertThat(dish.getIsAvailable()).isFalse();
        assertThat(dish.getSoldOutReason()).contains("Thăn ngoại bò");
        verify(dishRepository).saveAll(anyList());
        verify(messagingTemplate).convertAndSend(
                eq(BomStockDeductionService.DISH_AVAILABILITY_TOPIC),
                any(BomStockDeductionService.DishAvailabilityEvent.class));
    }

    @Test
    @DisplayName("Không ghi dòng ledger 0-đồng khi tồn kho vốn đã ở mức 0")
    void deductForOrderItems_skipsZeroQuantityLedgerEntry() {
        UUID userId = UUID.randomUUID();
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        UUID orderItemId = UUID.randomUUID();
        mockAuthenticatedUser(userId);

        OrderItemEntity orderItem = OrderItemEntity.builder()
                .id(orderItemId)
                .dishId(dishId)
                .quantity(1)
                .build();

        DishRecipeEntity recipe = DishRecipeEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.200"))
                .wastageRate(BigDecimal.ZERO)
                .build();

        InventoryItemEntity inv = InventoryItemEntity.builder()
                .id(invId)
                .name("Thăn ngoại bò")
                .unit("kg")
                .currentStock(BigDecimal.ZERO)
                .minimumThreshold(new BigDecimal("0.500"))
                .costPerUnit(350_000L)
                .build();

        when(dishRecipeRepository.findByDishIdIn(Set.of(dishId))).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(inv));
        when(inventoryTransactionRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(dishRecipeRepository.findByInventoryItemIdIn(Set.of(invId))).thenReturn(List.of());

        service.deductForOrderItems(List.of(orderItem));

        assertThat(inv.getCurrentStock()).isEqualByComparingTo("0.000");
        verify(inventoryTransactionRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("Không tự khóa món khi autoStockoutLock = false dù nguyên liệu xuống dưới ngưỡng")
    void deductForOrderItems_doesNotLockWhenAutoStockoutDisabled() {
        UUID userId = UUID.randomUUID();
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        UUID orderItemId = UUID.randomUUID();
        mockAuthenticatedUser(userId);

        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Trà Chanh")
                .isAvailable(true)
                .autoStockoutLock(false)
                .build();

        OrderItemEntity orderItem = OrderItemEntity.builder()
                .id(orderItemId)
                .dishId(dishId)
                .dish(dish)
                .quantity(1)
                .build();

        DishRecipeEntity recipe = DishRecipeEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.500"))
                .wastageRate(BigDecimal.ZERO)
                .build();

        InventoryItemEntity inv = InventoryItemEntity.builder()
                .id(invId)
                .name("Chanh tươi")
                .unit("kg")
                .currentStock(new BigDecimal("0.500"))
                .minimumThreshold(new BigDecimal("0.200"))
                .costPerUnit(30_000L)
                .build();

        when(dishRecipeRepository.findByDishIdIn(Set.of(dishId))).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(inv));
        when(inventoryTransactionRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(dishRecipeRepository.findByInventoryItemIdIn(Set.of(invId))).thenReturn(List.of(recipe));
        when(dishRepository.findAllById(Set.of(dishId))).thenReturn(List.of(dish));

        service.deductForOrderItems(List.of(orderItem));

        assertThat(inv.getCurrentStock()).isEqualByComparingTo("0.000");
        assertThat(dish.getIsAvailable()).isTrue();
        verify(dishRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("Bỏ qua an toàn nếu món ăn chưa có công thức BOM")
    void deductForOrderItems_noOpWhenDishHasNoBom() {
        UUID userId = UUID.randomUUID();
        UUID dishId = UUID.randomUUID();
        mockAuthenticatedUser(userId);
        OrderItemEntity orderItem = OrderItemEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .quantity(2)
                .build();

        when(dishRecipeRepository.findByDishIdIn(Set.of(dishId))).thenReturn(List.of());

        service.deductForOrderItems(List.of(orderItem));

        verify(inventoryItemRepository, never()).findByIdForUpdate(any());
        verify(inventoryTransactionRepository, never()).saveAll(anyList());
    }
}
