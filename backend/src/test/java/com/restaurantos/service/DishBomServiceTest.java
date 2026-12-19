package com.restaurantos.service;

import com.restaurantos.common.dto.bom.BomDtos;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DishBomServiceTest {

    @Mock
    private DishRepository dishRepository;

    @Mock
    private DishPortionRepository dishPortionRepository;

    @Mock
    private DishRecipeRepository dishRecipeRepository;

    @Mock
    private InventoryItemRepository inventoryItemRepository;

    @InjectMocks
    private DishBomService dishBomService;

    @Test
    @DisplayName("getDishBom tính đúng lượng tiêu hao có hao hụt, giá vốn VND, Food Cost % và số suất tối đa")
    void getDishBom_calculatesCostsAndServingsAccurately() {
        UUID dishId = UUID.randomUUID();
        UUID beefId = UUID.randomUUID();
        UUID noodleId = UUID.randomUUID();
        Instant now = Instant.now();

        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Phở Bò Tái")
                .price(65_000L)
                .isAvailable(true)
                .isCombo(false)
                .autoStockoutLock(true)
                .updatedAt(now)
                .build();

        // Thịt bò: 0.100 kg/suất + 10% hao hụt = 0.110 kg/suất; giá 200,000đ/kg => 22,000đ
        // Tồn 1.100 kg => 10 suất
        InventoryItemEntity beef = InventoryItemEntity.builder()
                .id(beefId)
                .code("NL-BO")
                .name("Thịt bò tươi")
                .unit("kg")
                .currentStock(new BigDecimal("1.100"))
                .minimumThreshold(new BigDecimal("0.500"))
                .costPerUnit(200_000L)
                .build();

        // Bánh phở: 0.150 kg/suất + 0% hao hụt = 0.150 kg/suất; giá 20,000đ/kg => 3,000đ
        // Tồn 0.600 kg (<= minThreshold 1.000 => low) => 4 suất
        InventoryItemEntity noodle = InventoryItemEntity.builder()
                .id(noodleId)
                .code("NL-PHO")
                .name("Bánh phở tươi")
                .unit("kg")
                .currentStock(new BigDecimal("0.600"))
                .minimumThreshold(new BigDecimal("1.000"))
                .costPerUnit(20_000L)
                .build();

        DishRecipeEntity r1 = DishRecipeEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .inventoryItemId(beefId)
                .quantityRequired(new BigDecimal("0.100"))
                .wastageRate(new BigDecimal("10.00"))
                .createdAt(now)
                .updatedAt(now)
                .build();

        DishRecipeEntity r2 = DishRecipeEntity.builder()
                .id(UUID.randomUUID())
                .dishId(dishId)
                .inventoryItemId(noodleId)
                .quantityRequired(new BigDecimal("0.150"))
                .wastageRate(BigDecimal.ZERO)
                .createdAt(now)
                .updatedAt(now)
                .build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of(r1, r2));
        when(inventoryItemRepository.findAllById(Set.of(beefId, noodleId))).thenReturn(List.of(beef, noodle));

        BomDtos.DishBomResponse res = dishBomService.getDishBom(dishId);

        assertThat(res.getTotalCostVnd()).isEqualTo(25_000L);
        assertThat(res.getGrossProfitVnd()).isEqualTo(40_000L);
        assertThat(res.getFoodCostPercent()).isEqualByComparingTo("38.46");
        assertThat(res.getMaxAvailableServings()).isEqualTo(4);
        assertThat(res.getHasLowStockWarning()).isTrue();
        assertThat(res.getIngredients()).hasSize(2);
    }

    @Test
    @DisplayName("updateDishBom chặn thiết lập BOM trực tiếp trên món Combo")
    void updateDishBom_rejectsComboDish() {
        UUID dishId = UUID.randomUUID();
        DishEntity combo = DishEntity.builder()
                .id(dishId)
                .name("Combo Gia Đình")
                .price(299_000L)
                .isAvailable(true)
                .isCombo(true)
                .build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(combo));

        BomDtos.UpdateDishBomRequest req = BomDtos.UpdateDishBomRequest.builder()
                .ingredients(List.of())
                .build();

        assertThatThrownBy(() -> dishBomService.updateDishBom(dishId, req))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Combo");
    }

    @Test
    @DisplayName("updateDishBom chặn nguyên liệu trùng lặp trong cùng công thức")
    void updateDishBom_rejectsDuplicateInventoryItem() {
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Cơm Tấm")
                .price(55_000L)
                .isAvailable(true)
                .isCombo(false)
                .build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));

        BomDtos.UpdateDishBomRequest req = BomDtos.UpdateDishBomRequest.builder()
                .ingredients(List.of(
                        BomDtos.BomIngredientInput.builder()
                                .inventoryItemId(invId)
                                .quantityRequired(new BigDecimal("0.200"))
                                .wastageRate(BigDecimal.ZERO)
                                .build(),
                        BomDtos.BomIngredientInput.builder()
                                .inventoryItemId(invId)
                                .quantityRequired(new BigDecimal("0.100"))
                                .wastageRate(BigDecimal.ZERO)
                                .build()
                ))
                .build();

        assertThatThrownBy(() -> dishBomService.updateDishBom(dishId, req))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("trùng lặp");
    }

    @Test
    @DisplayName("updateDishBom báo 404 nếu nguyên liệu không tồn tại")
    void updateDishBom_throwsNotFoundWhenInventoryMissing() {
        UUID dishId = UUID.randomUUID();
        UUID missingInvId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Bún Chả")
                .price(60_000L)
                .isAvailable(true)
                .isCombo(false)
                .build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(inventoryItemRepository.findAllById(Set.of(missingInvId))).thenReturn(List.of());

        BomDtos.UpdateDishBomRequest req = BomDtos.UpdateDishBomRequest.builder()
                .ingredients(List.of(BomDtos.BomIngredientInput.builder()
                        .inventoryItemId(missingInvId)
                        .quantityRequired(new BigDecimal("0.150"))
                        .wastageRate(new BigDecimal("5.00"))
                        .build()))
                .build();

        assertThatThrownBy(() -> dishBomService.updateDishBom(dishId, req))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("updateDishBom xóa công thức cũ, flush và lưu danh sách mới thành công")
    void updateDishBom_replacesRecipesSuccessfully() {
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder()
                .id(dishId)
                .name("Bò Lúc Lắc")
                .price(120_000L)
                .isAvailable(true)
                .isCombo(false)
                .autoStockoutLock(true)
                .build();

        InventoryItemEntity beef = InventoryItemEntity.builder()
                .id(invId)
                .code("NL-BO")
                .name("Thịt bò")
                .unit("kg")
                .currentStock(new BigDecimal("5.000"))
                .minimumThreshold(new BigDecimal("1.000"))
                .costPerUnit(250_000L)
                .build();

        UUID defaultPortionId = UUID.randomUUID();
        DishPortionEntity defaultPortion = DishPortionEntity.builder()
                .id(defaultPortionId)
                .dishId(dishId)
                .isDefault(true)
                .build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(defaultPortion));
        when(inventoryItemRepository.findAllById(Set.of(invId))).thenReturn(List.of(beef));
        when(dishRecipeRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        BomDtos.UpdateDishBomRequest req = BomDtos.UpdateDishBomRequest.builder()
                .autoStockoutLock(false)
                .ingredients(List.of(BomDtos.BomIngredientInput.builder()
                        .inventoryItemId(invId)
                        .quantityRequired(new BigDecimal("0.200"))
                        .wastageRate(new BigDecimal("5.00"))
                        .build()))
                .build();

        BomDtos.DishBomResponse res = dishBomService.updateDishBom(dishId, req);

        verify(dishRecipeRepository).deleteByDishId(dishId);
        verify(dishRecipeRepository).flush();
        verify(dishRepository).save(dish);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<DishRecipeEntity>> savedCaptor = ArgumentCaptor.forClass(List.class);
        verify(dishRecipeRepository).saveAll(savedCaptor.capture());
        assertThat(savedCaptor.getValue()).hasSize(1);
        assertThat(savedCaptor.getValue().get(0).getPortionId()).isEqualTo(defaultPortionId);

        assertThat(res.getAutoStockoutLock()).isFalse();
        assertThat(res.getTotalCostVnd()).isEqualTo(52_500L); // 0.200 * 1.05 = 0.210 kg * 250,000
    }

    @Test
    @DisplayName("updateInventoryThreshold cập nhật minimumThreshold và trạng thái tồn kho")
    void updateInventoryThreshold_updatesSuccessfully() {
        UUID invId = UUID.randomUUID();
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(invId)
                .name("Tôm sú")
                .unit("kg")
                .currentStock(new BigDecimal("2.000"))
                .minimumThreshold(new BigDecimal("1.000"))
                .costPerUnit(320_000L)
                .build();

        when(inventoryItemRepository.findById(invId)).thenReturn(Optional.of(item));
        when(inventoryItemRepository.save(any(InventoryItemEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        BomDtos.InventoryThresholdResponse res = dishBomService.updateInventoryThreshold(
                invId,
                BomDtos.UpdateInventoryThresholdRequest.builder()
                        .minimumThreshold(new BigDecimal("3.000"))
                        .build());

        assertThat(res.getMinimumThreshold()).isEqualByComparingTo("3.000");
        assertThat(res.getStockStatus()).isEqualTo("low");
    }
}
