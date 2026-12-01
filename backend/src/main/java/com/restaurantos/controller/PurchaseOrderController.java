package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.PurchaseOrderDtos.CreatePurchaseOrderRequest;
import com.restaurantos.dto.PurchaseOrderDtos.PurchaseOrderResponse;
import com.restaurantos.dto.PurchaseOrderDtos.ReceivePurchaseOrderRequest;
import com.restaurantos.dto.SupplierSummaryResponse;
import com.restaurantos.service.PurchaseOrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/inventory")
@RequiredArgsConstructor
public class PurchaseOrderController {

    private final PurchaseOrderService purchaseOrderService;

    @GetMapping("/suppliers")
    public ResponseEntity<ApiResponse<List<SupplierSummaryResponse>>> getActiveSuppliers() {
        return ResponseEntity.ok(ApiResponse.success(purchaseOrderService.getActiveSuppliers()));
    }

    @GetMapping("/purchase-orders")
    public ResponseEntity<ApiResponse<List<PurchaseOrderResponse>>> getPurchaseOrders(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) String q) {
        return ResponseEntity.ok(ApiResponse.success(
                purchaseOrderService.getPurchaseOrders(status, supplierId, q)));
    }

    @GetMapping("/purchase-orders/{id}")
    public ResponseEntity<ApiResponse<PurchaseOrderResponse>> getPurchaseOrderById(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(purchaseOrderService.getPurchaseOrderById(id)));
    }

    @PostMapping("/purchase-orders")
    public ResponseEntity<ApiResponse<PurchaseOrderResponse>> createPurchaseOrder(
            @Valid @RequestBody CreatePurchaseOrderRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(
                        purchaseOrderService.createPurchaseOrder(request),
                        "Tạo đơn mua hàng thành công"));
    }

    @PostMapping("/purchase-orders/{id}/order")
    public ResponseEntity<ApiResponse<PurchaseOrderResponse>> orderPurchaseOrder(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(
                purchaseOrderService.orderPurchaseOrder(id),
                "Đặt hàng thành công"));
    }

    @PostMapping("/purchase-orders/{id}/receive")
    public ResponseEntity<ApiResponse<PurchaseOrderResponse>> receivePurchaseOrder(
            @PathVariable UUID id,
            @Valid @RequestBody ReceivePurchaseOrderRequest request,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey) {
        return ResponseEntity.ok(ApiResponse.success(
                purchaseOrderService.receivePurchaseOrder(id, request, idempotencyKey),
                "Nhận hàng theo đơn mua hàng thành công"));
    }

    @PostMapping("/purchase-orders/{id}/cancel")
    public ResponseEntity<ApiResponse<PurchaseOrderResponse>> cancelPurchaseOrder(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(
                purchaseOrderService.cancelPurchaseOrder(id),
                "Hủy đơn mua hàng thành công"));
    }
}
