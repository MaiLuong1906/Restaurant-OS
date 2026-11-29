package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.CreatePrepBatchRequest;
import com.restaurantos.dto.PrepBatchDto;
import com.restaurantos.dto.StockItemWithStatusDto;
import com.restaurantos.service.KdsStockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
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

    @PostMapping("/prep-batches")
    @Operation(summary = "Case 7: Ghi nhận mẻ chế biến mới và trừ kho nguyên liệu theo BOM")
    public ResponseEntity<ApiResponse<PrepBatchDto>> createPrepBatch(
            @Valid @RequestBody CreatePrepBatchRequest request,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey
    ) {
        PrepBatchDto batch = kdsStockService.createPrepBatch(request, idempotencyKey);
        return ResponseEntity.ok(ApiResponse.success(batch, "Ghi nhận mẻ chế biến thành công"));
    }

    @GetMapping("/prep-batches")
    @Operation(summary = "Case 7: Lấy danh sách mẻ chế biến trong ca")
    public ResponseEntity<ApiResponse<List<PrepBatchDto>>> listPrepBatches() {
        return ResponseEntity.ok(ApiResponse.success(kdsStockService.listPrepBatches(), "Lấy danh sách mẻ chế biến thành công"));
    }
}
