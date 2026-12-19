package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.InventoryItemDetailResponse;
import com.restaurantos.dto.InventoryItemStockResponse;
import com.restaurantos.dto.InventoryStockInRequest;
import com.restaurantos.dto.InventoryStockInResponse;
import com.restaurantos.service.InventoryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;

    @GetMapping("/items")
    public ResponseEntity<ApiResponse<List<InventoryItemStockResponse>>> getInventoryItems(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Boolean lowStock) {
        return ResponseEntity.ok(ApiResponse.success(inventoryService.getInventoryItems(status, q, lowStock)));
    }

    @GetMapping("/items/{id}")
    public ResponseEntity<ApiResponse<InventoryItemDetailResponse>> getInventoryItemDetail(
            @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(inventoryService.getInventoryItemDetail(id)));
    }

    @PostMapping("/stock-in")
    public ResponseEntity<ApiResponse<InventoryStockInResponse>> stockIn(
            @Valid @RequestBody InventoryStockInRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                inventoryService.stockIn(request),
                "Nhập kho nguyên vật liệu thành công"));
    }
}
