package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.StockItemWithStatusDto;
import com.restaurantos.service.KdsStockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/kds")
@RequiredArgsConstructor
@Tag(name = "KDS Kho & Hao hụt", description = "API kho bếp KDS (Case 6-9)")
public class KdsStockController {

    private final KdsStockService kdsStockService;

    @GetMapping("/stock")
    @Operation(summary = "Case 6: Lấy danh sách tồn kho món ăn KDS")
    public ResponseEntity<ApiResponse<List<StockItemWithStatusDto>>> listStock() {
        return ResponseEntity.ok(ApiResponse.success(kdsStockService.listStock(), "Lấy danh sách tồn kho KDS thành công"));
    }

    @GetMapping("/stock/{id}")
    @Operation(summary = "Case 6: Xem chi tiết tồn kho 1 món KDS")
    public ResponseEntity<ApiResponse<StockItemWithStatusDto>> getStockById(@PathVariable UUID id) {
        return kdsStockService.getStockById(id)
                .map(item -> ResponseEntity.ok(ApiResponse.success(item, "Lấy chi tiết tồn kho món thành công")))
                .orElseGet(() -> ResponseEntity.status(404)
                        .body(ApiResponse.error("NOT_FOUND", "Không tìm thấy món với ID: " + id, null)));
    }
}
