package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.admin.AdminPromotionDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.AdminPromotionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/promotions")
@RequiredArgsConstructor
@Tag(name = "Admin Promotions & Happy Hour", description = "Cấu hình khuyến mãi khung giờ vàng Happy Hour & chiết khấu giỏ hàng (UC_OWN_08)")
public class AdminPromotionController {

    private final AdminPromotionService promotionService;

    @GetMapping
    @PreAuthorize("hasAnyAuthority('MENU:CATALOG:VIEW', 'MENU:CATALOG:CREATE_UPDATE', 'REPORT:FINANCE_PNL_BCG:VIEW')")
    @Operation(summary = "Danh sách tất cả chương trình khuyến mãi & Happy Hour")
    public ResponseEntity<ApiResponse<List<AdminPromotionDtos.PromotionResponse>>> listPromotions() {
        return ResponseEntity.ok(ApiResponse.success(promotionService.listPromotions(), "Lấy danh sách khuyến mãi thành công"));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('MENU:CATALOG:CREATE_UPDATE')")
    @Operation(summary = "Tạo mới chương trình khuyến mãi / Happy Hour")
    public ResponseEntity<ApiResponse<AdminPromotionDtos.PromotionResponse>> createPromotion(
            @Valid @RequestBody AdminPromotionDtos.UpsertPromotionRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                promotionService.createPromotion(request, currentUser != null ? currentUser.getId() : null),
                "Tạo chương trình khuyến mãi thành công"));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('MENU:CATALOG:CREATE_UPDATE')")
    @Operation(summary = "Cập nhật chương trình khuyến mãi")
    public ResponseEntity<ApiResponse<AdminPromotionDtos.PromotionResponse>> updatePromotion(
            @PathVariable UUID id,
            @Valid @RequestBody AdminPromotionDtos.UpsertPromotionRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                promotionService.updatePromotion(id, request),
                "Cập nhật khuyến mãi thành công"));
    }

    @PatchMapping("/{id}/toggle")
    @PreAuthorize("hasAuthority('MENU:CATALOG:CREATE_UPDATE')")
    @Operation(summary = "Bật/tắt kích hoạt chiến dịch khuyến mãi")
    public ResponseEntity<ApiResponse<AdminPromotionDtos.PromotionResponse>> togglePromotion(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(
                promotionService.toggleActive(id),
                "Đã đổi trạng thái kích hoạt chiến dịch"));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('MENU:CATALOG:CREATE_UPDATE')")
    @Operation(summary = "Xóa chương trình khuyến mãi (chặn xóa nếu đã có lượt áp dụng vào hóa đơn)")
    public ResponseEntity<ApiResponse<Void>> deletePromotion(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        promotionService.deletePromotion(id, currentUser != null ? currentUser.getId() : null);
        return ResponseEntity.ok(ApiResponse.success(null, "Đã xóa chương trình khuyến mãi"));
    }

    @PostMapping("/evaluate")
    @PreAuthorize("hasAnyAuthority('POS:SETTLEMENT:EXECUTE', 'MENU:CATALOG:VIEW')")
    @Operation(summary = "Đánh giá tự động chiến dịch khuyến mãi tốt nhất cho giỏ hàng theo khung giờ & danh mục")
    public ResponseEntity<ApiResponse<AdminPromotionDtos.EvaluatePromotionResponse>> evaluate(
            @Valid @RequestBody AdminPromotionDtos.EvaluatePromotionRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                promotionService.evaluateBestPromotion(request.orderSubtotalVnd(), request.categories()),
                "Đánh giá khuyến mãi thành công"));
    }

    @PostMapping("/{id}/apply")
    @PreAuthorize("hasAuthority('POS:SETTLEMENT:EXECUTE')")
    @Operation(summary = "Áp dụng và trừ ngân sách khuyến mãi nguyên tử (PESSIMISTIC_WRITE + Idempotency) khi chốt đơn POS")
    public ResponseEntity<ApiResponse<AdminPromotionDtos.EvaluatePromotionResponse>> applyPromotion(
            @PathVariable UUID id,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @Valid @RequestBody AdminPromotionDtos.EvaluatePromotionRequest request
    ) {
        String key = (headerIdempotencyKey != null && !headerIdempotencyKey.isBlank())
                ? headerIdempotencyKey.trim()
                : request.idempotencyKey();
        return ResponseEntity.ok(ApiResponse.success(
                promotionService.consumePromotion(
                        id, request.orderSubtotalVnd(), request.categories(), request.orderId(), key),
                "Áp dụng và ghi nhận ngân sách khuyến mãi thành công"));
    }
}
