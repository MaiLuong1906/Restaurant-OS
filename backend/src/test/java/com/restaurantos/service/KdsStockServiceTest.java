package com.restaurantos.service;

import com.restaurantos.dto.StockItemWithStatusDto;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KdsStockServiceTest {

    @Mock
    private DishRepository dishRepository;

    @Mock
    private DishPortionRepository dishPortionRepository;

    @InjectMocks
    private KdsStockService kdsStockService;

    @Test
    @DisplayName("Case 6: listStock trả đúng số lượng và trạng thái đủ / sắp hết / hết")
    void listStock_returnsStatusesCorrectly() {
        UUID d1 = UUID.randomUUID();
        UUID d2 = UUID.randomUUID();
        UUID d3 = UUID.randomUUID();

        DishEntity dish1 = DishEntity.builder().id(d1).name("Phở Bò").isAvailable(true).build();
        DishEntity dish2 = DishEntity.builder().id(d2).name("Bún Chả").isAvailable(true).build();
        DishEntity dish3 = DishEntity.builder().id(d3).name("Cơm Tấm").isAvailable(true).build();

        DishPortionEntity p1 = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(d1).isDefault(true).availablePortions(10).lowStockThreshold(3).build();
        DishPortionEntity p2 = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(d2).isDefault(true).availablePortions(2).lowStockThreshold(3).build();
        DishPortionEntity p3 = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(d3).isDefault(true).availablePortions(0).lowStockThreshold(3).build();

        when(dishRepository.findAll()).thenReturn(List.of(dish1, dish2, dish3));
        when(dishPortionRepository.findAll()).thenReturn(List.of(p1, p2, p3));

        List<StockItemWithStatusDto> result = kdsStockService.listStock();

        assertThat(result).hasSize(3);
        assertThat(result.get(0).getStatus()).isEqualTo("đủ");
        assertThat(result.get(1).getStatus()).isEqualTo("sắp hết");
        assertThat(result.get(2).getStatus()).isEqualTo("hết");
        assertThat(result.get(2).getAutoOut()).isTrue();
    }

    @Test
    @DisplayName("Case 6: getStockById trả về empty khi ID không tồn tại")
    void getStockById_notFound_returnsEmpty() {
        UUID missingId = UUID.randomUUID();
        when(dishRepository.findById(missingId)).thenReturn(Optional.empty());

        Optional<StockItemWithStatusDto> result = kdsStockService.getStockById(missingId);

        assertThat(result).isEmpty();
    }
}
