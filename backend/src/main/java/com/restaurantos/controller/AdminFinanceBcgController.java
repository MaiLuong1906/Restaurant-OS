package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.admin.AdminFinanceBcgDtos;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.AdminFinanceBcgService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@Tag(name = "Admin Finance P&L & BCG Matrix", description = "Báo cáo Tài chính P&L (UC_OWN_06) & Ma trận thực đơn BCG (UC_OWN_07)")
public class AdminFinanceBcgController {

    private final AdminFinanceBcgService financeBcgService;

    @GetMapping("/finance/pnl")
    @PreAuthorize("hasAuthority('REPORT:FINANCE_PNL_BCG:VIEW')")
    @Operation(summary = "Báo cáo Doanh thu, COGS Food Cost %, Lợi nhuận gộp & EBITDA theo kỳ")
    public ResponseEntity<ApiResponse<AdminFinanceBcgDtos.PnlReportResponse>> getPnlReport(
            @RequestParam(defaultValue = "month") String period
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                financeBcgService.getPnlReport(period),
                "Lấy báo cáo P&L thành công"));
    }

    @GetMapping("/finance/pnl/export")
    @PreAuthorize("hasAuthority('REPORT:FINANCE_PNL_BCG:VIEW')")
    @Operation(summary = "Xuất báo cáo P&L định dạng CSV chuẩn Excel")
    public ResponseEntity<byte[]> exportPnlCsv(@RequestParam(defaultValue = "month") String period) {
        String safePeriod = financeBcgService.validatePeriod(period);
        String csv = "\uFEFF" + financeBcgService.exportPnlCsv(safePeriod);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=pnl-" + safePeriod + ".csv")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    @PostMapping("/finance/expenses")
    @PreAuthorize("hasAuthority('REPORT:FINANCE_PNL_BCG:MANAGE')")
    @Operation(summary = "Ghi nhận chi phí vận hành cố định (mặt bằng, điện nước, marketing)")
    public ResponseEntity<ApiResponse<AdminFinanceBcgDtos.OperatingExpenseDto>> createExpense(
            @Valid @RequestBody AdminFinanceBcgDtos.CreateExpenseRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                financeBcgService.createExpense(request, currentUser != null ? currentUser.getId() : null),
                "Đã thêm khoản chi phí vận hành"));
    }

    @DeleteMapping("/finance/expenses/{id}")
    @PreAuthorize("hasAuthority('REPORT:FINANCE_PNL_BCG:MANAGE')")
    @Operation(summary = "Xóa khoản chi phí vận hành")
    public ResponseEntity<ApiResponse<Void>> deleteExpense(@PathVariable UUID id) {
        financeBcgService.deleteExpense(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Đã xóa khoản chi phí"));
    }

    @GetMapping("/analytics/bcg")
    @PreAuthorize("hasAuthority('REPORT:FINANCE_PNL_BCG:VIEW')")
    @Operation(summary = "Phân tích Ma trận thực đơn BCG 4 góc phần tư từ dữ liệu bán hàng & BOM")
    public ResponseEntity<ApiResponse<AdminFinanceBcgDtos.BcgMatrixResponse>> getBcgMatrix(
            @RequestParam(defaultValue = "30") int days
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                financeBcgService.getBcgMatrix(days),
                "Phân tích ma trận BCG thành công"));
    }

    @PatchMapping("/analytics/bcg/dishes/{dishId}/apply-price")
    @PreAuthorize("hasAuthority('MENU:CATALOG:CREATE_UPDATE')")
    @Operation(summary = "Áp dụng nhanh mức giá tối ưu đề xuất từ Ma trận BCG cho món ăn")
    public ResponseEntity<ApiResponse<Map<String, Object>>> applySuggestedPrice(
            @PathVariable UUID dishId,
            @Valid @RequestBody AdminFinanceBcgDtos.ApplySuggestedPriceRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        DishEntity updated = financeBcgService.applySuggestedPrice(
                dishId, request.newPriceVnd(), currentUser != null ? currentUser.getId() : null);
        return ResponseEntity.ok(ApiResponse.success(
                Map.of("dishId", updated.getId(), "dishName", updated.getName(), "newPriceVnd", updated.getPrice()),
                "Đã cập nhật giá bán tối ưu cho món " + updated.getName()));
    }
}
