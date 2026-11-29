package com.restaurantos.service;

import com.restaurantos.dto.StockItemWithStatusDto;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class KdsStockService {

    private final DishRepository dishRepository;
    private final DishPortionRepository dishPortionRepository;

    /**
     * Case 6: Liệt kê tồn kho suất ăn KDS từ dishes + dish_portions (portion mặc định).
     */
    public List<StockItemWithStatusDto> listStock() {
        List<DishEntity> dishes = dishRepository.findAll();
        Map<UUID, DishPortionEntity> defaultPortionByDish = dishPortionRepository.findAll().stream()
                .filter(p -> Boolean.TRUE.equals(p.getIsDefault()))
                .collect(Collectors.toMap(
                        DishPortionEntity::getDishId,
                        p -> p,
                        (a, b) -> a
                ));

        return dishes.stream()
                .map(dish -> toStockItem(dish, defaultPortionByDish.get(dish.getId())))
                .collect(Collectors.toList());
    }

    /**
     * Case 6: Lấy chi tiết tồn kho 1 món theo dishId.
     */
    public Optional<StockItemWithStatusDto> getStockById(UUID dishId) {
        return dishRepository.findById(dishId)
                .map(dish -> {
                    DishPortionEntity portion = dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)
                            .orElse(null);
                    return toStockItem(dish, portion);
                });
    }

    private StockItemWithStatusDto toStockItem(DishEntity dish, DishPortionEntity portion) {
        int portions = portion != null && portion.getAvailablePortions() != null
                ? portion.getAvailablePortions()
                : 0;
        int threshold = portion != null && portion.getLowStockThreshold() != null
                ? portion.getLowStockThreshold()
                : 3;

        boolean manualOut = Boolean.FALSE.equals(dish.getIsAvailable());
        boolean autoOut = portions == 0;

        String status;
        if (manualOut || autoOut) {
            status = "hết";
        } else if (portions <= threshold) {
            status = "sắp hết";
        } else {
            status = "đủ";
        }

        return StockItemWithStatusDto.builder()
                .id(dish.getId())
                .name(dish.getName())
                .portions(portions)
                .manualOut(manualOut)
                .autoOut(autoOut)
                .bom(null)
                .status(status)
                .build();
    }
}
