package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.admin.AdminAiHubDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.AdminAiHubService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/ai")
@RequiredArgsConstructor
@Tag(name = "Admin Operations Intelligence Hub", description = "Dự báo nguyên liệu & Auto-PO (UC_OWN_10) và Phân loại cảm xúc & Cảnh báo đỏ (UC_OWN_11)")
public class AdminAiHubController {

    private final AdminAiHubService aiHubService;

    @GetMapping("/demand-forecast")
    @PreAuthorize("hasAuthority('AI:VOICE_FORECAST_SENTIMENT:EXECUTE')")
    @Operation(summary = "Dự báo nhu cầu nguyên liệu 7 ngày tới theo BOM & hệ số thời tiết/cuối tuần")
    public ResponseEntity<ApiResponse<AdminAiHubDtos.DemandForecastResponse>> getDemandForecast(
            @RequestParam(defaultValue = "normal") String factor
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                aiHubService.getDemandForecast(factor),
                "Dự báo nhu cầu nguyên liệu thành công"));
    }

    @PostMapping("/demand-forecast/generate-pos")
    @PreAuthorize("hasAuthority('INVENTORY:PO:CREATE_APPROVE')")
    @Operation(summary = "Tự động gom đơn theo Nhà cung cấp và tạo phiếu PO dự trù (bắt buộc X-Idempotency-Key)")
    public ResponseEntity<ApiResponse<AdminAiHubDtos.AutoPoGenerationResponse>> generateAutoPos(
            @RequestParam(defaultValue = "normal") String factor,
            @RequestParam(required = false) Long maxTotalVnd,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                aiHubService.generateAutoPurchaseOrders(
                        factor,
                        idempotencyKey,
                        maxTotalVnd,
                        currentUser != null ? currentUser.getId() : null),
                "Đã tự động khởi tạo các đơn đặt hàng nhà cung cấp (PO)"));
    }

    @GetMapping("/sentiment")
    @PreAuthorize("hasAuthority('AI:VOICE_FORECAST_SENTIMENT:EXECUTE')")
    @Operation(summary = "Phân loại cảm xúc đánh giá khách hàng (chỉ đọc, có phân trang) & Trung tâm cảnh báo đỏ")
    public ResponseEntity<ApiResponse<AdminAiHubDtos.SentimentDashboardResponse>> getSentimentDashboard(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                aiHubService.getSentimentDashboard(page, size),
                "Lấy dữ liệu phân loại cảm xúc đánh giá khách hàng thành công"));
    }

    @PostMapping("/sentiment/{reviewId}/respond")
    @PreAuthorize("hasAuthority('AI:VOICE_FORECAST_SENTIMENT:EXECUTE')")
    @Operation(summary = "Phản hồi xin lỗi / xử lý đánh giá tiêu cực & đóng cảnh báo đỏ")
    public ResponseEntity<ApiResponse<AdminAiHubDtos.ReviewSentimentItem>> respondToReview(
            @PathVariable UUID reviewId,
            @Valid @RequestBody AdminAiHubDtos.RespondReviewRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                aiHubService.respondToReview(reviewId, request.managerResponse(), currentUser != null ? currentUser.getId() : null),
                "Đã ghi nhận phản hồi & đánh dấu xử lý xong"));
    }
}
