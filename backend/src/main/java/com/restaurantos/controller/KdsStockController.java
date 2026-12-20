package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.CreatePrepBatchRequest;
import com.restaurantos.dto.CreateStockCountRequest;
import com.restaurantos.dto.IngredientCountDto;
import com.restaurantos.dto.PortionAdjustDto;
import com.restaurantos.dto.CreateWastageRequest;
import com.restaurantos.dto.PrepBatchDto;
import com.restaurantos.dto.StockCountSessionDto;
import com.restaurantos.dto.StockItemWithStatusDto;
import com.restaurantos.dto.WasteLogDto;
import com.restaurantos.service.KdsStockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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

    @PatchMapping("/stock/{id}/portions")
    @Operation(summary = "Bếp chỉnh trực tiếp số phần còn lại của món (tăng/giảm), ghi lịch sử")
    public ResponseEntity<ApiResponse<PortionAdjustDto.Result>> adjustDishPortions(
            @PathVariable UUID id,
            @Valid @RequestBody PortionAdjustDto.Request request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                kdsStockService.adjustDishPortions(id, request), "Chỉnh số phần món thành công"));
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

    @PostMapping("/stock-counts")
    @Operation(summary = "Case 8: Chốt phiên kiểm kho cuối ca (bắt buộc lý do 5-200 ký tự nếu lệch)")
    public ResponseEntity<ApiResponse<StockCountSessionDto>> createStockCount(
            @Valid @RequestBody CreateStockCountRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(kdsStockService.createStockCount(request), "Chốt kiểm kho cuối ca thành công"));
    }

    @GetMapping("/stock-counts")
    @Operation(summary = "Case 8: Lấy danh sách phiên kiểm kho đã chốt trong ca")
    public ResponseEntity<ApiResponse<List<StockCountSessionDto>>> listStockCounts() {
        return ResponseEntity.ok(ApiResponse.success(kdsStockService.listStockCounts(), "Lấy danh sách phiên kiểm kho thành công"));
    }


    @GetMapping("/ingredient-counts/items")
    @Operation(summary = "Kiểm đếm cuối ca bếp: nguyên liệu + bán thành phẩm kèm số hệ thống")
    public ResponseEntity<ApiResponse<List<IngredientCountDto.Item>>> listIngredientCountItems() {
        return ResponseEntity.ok(ApiResponse.success(
                kdsStockService.listIngredientCountItems(), "Lấy danh sách kiểm đếm nguyên liệu thành công"));
    }

    @PostMapping("/ingredient-counts")
    @Operation(summary = "Chốt kiểm đếm nguyên liệu cuối ca bếp, tính lại khẩu phần và khóa món tự động")
    public ResponseEntity<ApiResponse<IngredientCountDto.Result>> createIngredientCount(
            @Valid @RequestBody IngredientCountDto.CreateRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                kdsStockService.createIngredientCount(request), "Chốt kiểm đếm nguyên liệu cuối ca thành công"));
    }

    @PostMapping("/wastages")
    @Operation(summary = "Case 9: Ghi nhận hao hụt món ăn tại bếp (quyền KDS:WASTAGE:CREATE)")
    public ResponseEntity<ApiResponse<WasteLogDto>> createWastage(
            @Valid @RequestBody CreateWastageRequest request,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey
    ) {
        return ResponseEntity.ok(ApiResponse.success(kdsStockService.createWastage(request, idempotencyKey), "Ghi nhận hao hụt thành công"));
    }

    @GetMapping("/wastages/today")
    @Operation(summary = "Case 9: Thống kê hao hụt trong ngày hôm nay")
    public ResponseEntity<ApiResponse<WasteLogDto.TodayWastageSummary>> getTodayWastages() {
        return ResponseEntity.ok(ApiResponse.success(kdsStockService.getTodayWastages(), "Lấy thống kê hao hụt hôm nay thành công"));
    }

    @GetMapping("/wastages/dish-options")
    @Operation(summary = "Case 9: Danh sách món ăn để chọn khi ghi hao hụt")
    public ResponseEntity<ApiResponse<List<WasteLogDto.DishOptionDto>>> listWastageDishOptions() {
        return ResponseEntity.ok(ApiResponse.success(kdsStockService.listWastageDishOptions(), "Lấy danh sách món hao hụt thành công"));
    }
}
