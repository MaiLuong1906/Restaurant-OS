package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.common.dto.bom.BomDtos;
import com.restaurantos.service.DishBomService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@Tag(name = "Admin BOM Management", description = "Thiết lập công thức định lượng BOM, tỷ lệ hao hụt sơ chế & ngưỡng tồn kho an toàn (UC_OWN_03)")
public class AdminBomController {

    private final DishBomService dishBomService;

    @GetMapping("/dishes/{dishId}/bom")
    @PreAuthorize("hasAuthority('MENU:BOM_RECIPE:VIEW')")
    @Operation(summary = "Xem công thức BOM và giá vốn món ăn", description = "Trả về danh sách nguyên liệu định lượng, giá vốn VND, Food Cost % và số suất tối đa có thể nấu")
    public ResponseEntity<ApiResponse<BomDtos.DishBomResponse>> getDishBom(
            @Parameter(description = "UUID của món ăn") @PathVariable UUID dishId) {
        BomDtos.DishBomResponse response = dishBomService.getDishBom(dishId);
        return ResponseEntity.ok(ApiResponse.success(response, "Lấy công thức BOM thành công"));
    }

    @PutMapping("/dishes/{dishId}/bom")
    @PreAuthorize("hasAuthority('MENU:BOM_RECIPE:UPDATE')")
    @Operation(summary = "Cập nhật công thức BOM của món ăn", description = "Lưu danh sách nguyên liệu định lượng, tỷ lệ hao hụt sơ chế và cờ tự động khóa món khi thiếu kho")
    public ResponseEntity<ApiResponse<BomDtos.DishBomResponse>> updateDishBom(
            @Parameter(description = "UUID của món ăn") @PathVariable UUID dishId,
            @Valid @RequestBody BomDtos.UpdateDishBomRequest request) {
        BomDtos.DishBomResponse response = dishBomService.updateDishBom(dishId, request);
        return ResponseEntity.ok(ApiResponse.success(response, "Cập nhật công thức BOM thành công"));
    }

    @PatchMapping("/inventory/{inventoryItemId}/threshold")
    @PreAuthorize("hasAuthority('MENU:BOM_RECIPE:UPDATE')")
    @Operation(summary = "Cập nhật ngưỡng tồn kho an toàn tối thiểu", description = "Chỉnh sửa minimum_threshold của nguyên liệu phục vụ cảnh báo kho và tự động khóa món")
    public ResponseEntity<ApiResponse<BomDtos.InventoryThresholdResponse>> updateInventoryThreshold(
            @Parameter(description = "UUID của nguyên liệu kho") @PathVariable UUID inventoryItemId,
            @Valid @RequestBody BomDtos.UpdateInventoryThresholdRequest request) {
        BomDtos.InventoryThresholdResponse response = dishBomService.updateInventoryThreshold(inventoryItemId, request);
        return ResponseEntity.ok(ApiResponse.success(response, "Cập nhật ngưỡng tồn kho an toàn thành công"));
    }
}
