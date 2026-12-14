package com.restaurantos.service;

import com.restaurantos.dto.OrderDtos;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.security.CustomerTableAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceStockValidationTest {

    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private TableRepository tableRepository;
    @Mock private DishRepository dishRepository;
    @Mock private DishPortionRepository dishPortionRepository;
    @Mock private CustomerTableAuthService customerTableAuthService;
    @Mock private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    @Mock private ObjectProvider<TableCartService> tableCartServiceProvider;
    @Mock private DishRecipeRepository dishRecipeRepository;
    @Mock private InventoryItemRepository inventoryItemRepository;

    private OrderService orderService;
    private UUID tableId;
    private TableEntity table;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(
                orderRepository,
                orderItemRepository,
                tableRepository,
                dishRepository,
                dishPortionRepository,
                customerTableAuthService,
                messagingTemplateProvider,
                tableCartServiceProvider,
                dishRecipeRepository,
                inventoryItemRepository
        );
        tableId = UUID.randomUUID();
        table = TableEntity.builder()
                .id(tableId)
                .tableNumber("Sân 01")
                .status("VACANT")
                .build();
        lenient().when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
    }

    @Test
    @DisplayName("TC-13: Chặn đặt vượt số suất available_portions (INSUFFICIENT_PORTIONS) và không lưu đơn")
    void createOrder_rejectsWhenExceedingAvailablePortions() {
        UUID dishId = UUID.randomUUID();
        UUID portionId = UUID.randomUUID();

        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Nước Ép Dưa Hấu Tươi")
                .price(38000L)
                .isAvailable(true)
                .isBatchCooked(false)
                .build();
        DishPortionEntity portion = DishPortionEntity.builder()
                .id(portionId)
                .dishId(dishId)
                .portionName("Ly 400ml")
                .price(38000L)
                .availablePortions(2)
                .isDefault(true)
                .build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(portion));

        OrderDtos.CreateOrderRequest req = new OrderDtos.CreateOrderRequest(
                tableId.toString(),
                List.of(new OrderDtos.OrderItemRequest(dishId.toString(), 3, null, null, null, null)),
                null,
                null,
                false
        );

        assertThatThrownBy(() -> orderService.createOrder(req))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException be = (BusinessException) ex;
                    assertThat(be.getErrorCode()).isEqualTo("INSUFFICIENT_PORTIONS");
                    assertThat(be.getMessage()).contains("Nước Ép Dưa Hấu Tươi");
                });

        verify(orderRepository, never()).save(any(OrderEntity.class));
    }

    @Test
    @DisplayName("TC-14: Chặn đặt khi tồn kho nguyên liệu BOM không đủ (INSUFFICIENT_STOCK) và không lưu đơn")
    void createOrder_rejectsWhenBomRawStockInsufficient() {
        UUID dishId = UUID.randomUUID();
        UUID portionId = UUID.randomUUID();
        UUID shrimpId = UUID.randomUUID();

        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Gỏi Cuốn Tôm Thịt")
                .price(45000L)
                .isAvailable(true)
                .isBatchCooked(false)
                .build();
        DishPortionEntity portion = DishPortionEntity.builder()
                .id(portionId)
                .dishId(dishId)
                .portionName("Đĩa 3 cuốn")
                .price(45000L)
                .availablePortions(15)
                .isDefault(true)
                .build();
        DishRecipeEntity recipe = DishRecipeEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .inventoryItemId(shrimpId)
                .quantityRequired(new BigDecimal("0.100"))
                .wastageRate(BigDecimal.ZERO)
                .build();
        InventoryItemEntity shrimp = InventoryItemEntity.builder()
                .id(shrimpId)
                .name("Tôm sú tươi loại 1")
                .currentStock(new BigDecimal("0.150"))
                .build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(portion));
        when(dishRecipeRepository.findByDishIdIn(Set.of(dishId))).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findAllById(Set.of(shrimpId))).thenReturn(List.of(shrimp));

        OrderDtos.CreateOrderRequest req = new OrderDtos.CreateOrderRequest(
                tableId.toString(),
                List.of(new OrderDtos.OrderItemRequest(dishId.toString(), 2, null, null, null, null)),
                null,
                null,
                false
        );

        assertThatThrownBy(() -> orderService.createOrder(req))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException be = (BusinessException) ex;
                    assertThat(be.getErrorCode()).isEqualTo("INSUFFICIENT_STOCK");
                    assertThat(be.getMessage()).contains("Gỏi Cuốn Tôm Thịt");
                });

        verify(orderRepository, never()).save(any(OrderEntity.class));
    }

    @Test
    @DisplayName("TC-14 Happy path: Cho phép tạo đơn khi đủ suất và đủ tồn kho BOM")
    void createOrder_succeedsWhenPortionsAndBomStockAreSufficient() {
        UUID dishId = UUID.randomUUID();
        UUID portionId = UUID.randomUUID();
        UUID shrimpId = UUID.randomUUID();

        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Gỏi Cuốn Tôm Thịt")
                .price(45000L)
                .isAvailable(true)
                .isBatchCooked(false)
                .build();
        DishPortionEntity portion = DishPortionEntity.builder()
                .id(portionId)
                .dishId(dishId)
                .portionName("Đĩa 3 cuốn")
                .price(45000L)
                .availablePortions(15)
                .isDefault(true)
                .build();
        DishRecipeEntity recipe = DishRecipeEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .inventoryItemId(shrimpId)
                .quantityRequired(new BigDecimal("0.100"))
                .wastageRate(BigDecimal.ZERO)
                .build();
        InventoryItemEntity shrimp = InventoryItemEntity.builder()
                .id(shrimpId)
                .name("Tôm sú tươi loại 1")
                .currentStock(new BigDecimal("0.150"))
                .build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(portion));
        when(dishRecipeRepository.findByDishIdIn(Set.of(dishId))).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findAllById(Set.of(shrimpId))).thenReturn(List.of(shrimp));
        when(orderRepository.findByTableIdAndStatusIn(any(), any())).thenReturn(List.of());
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.findByOrderId(any())).thenReturn(List.of());

        OrderDtos.CreateOrderRequest req = new OrderDtos.CreateOrderRequest(
                tableId.toString(),
                List.of(new OrderDtos.OrderItemRequest(dishId.toString(), 1, null, null, null, null)),
                null,
                null,
                false
        );

        OrderDtos.OrderResponse res = orderService.createOrder(req);
        assertThat(res).isNotNull();
        verify(orderRepository).save(any(OrderEntity.class));
    }
}
