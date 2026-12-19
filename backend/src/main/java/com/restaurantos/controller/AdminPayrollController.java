package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.admin.AdminPayrollDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.AdminPayrollService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
@RequestMapping("/api/v1/admin/payroll")
@RequiredArgsConstructor
@Tag(name = "Admin Payroll & Tip Pool", description = "Tính lương tự động & phân bổ Quỹ Tip tập trung (UC_OWN_05)")
public class AdminPayrollController {

    private final AdminPayrollService adminPayrollService;

    @GetMapping
    @PreAuthorize("hasAuthority('HR:PAYROLL_TIP_POOL:APPROVE')")
    @Operation(summary = "Xem bảng lương & quỹ tip theo kỳ tháng (YYYY-MM)")
    public ResponseEntity<ApiResponse<AdminPayrollDtos.AdminPayrollSummaryResponse>> getPayroll(
            @RequestParam(required = false) String month
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminPayrollService.getPayrollByMonth(month),
                "Lấy bảng lương thành công"));
    }

    @PostMapping("/generate")
    @PreAuthorize("hasAuthority('HR:PAYROLL_TIP_POOL:APPROVE')")
    @Operation(summary = "Tự động tính bảng lương và chia quỹ Tip theo giờ công")
    public ResponseEntity<ApiResponse<AdminPayrollDtos.AdminPayrollSummaryResponse>> generatePayroll(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AdminPayrollDtos.GeneratePayrollRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminPayrollService.generatePayroll(request, idempotencyKey, currentUser != null ? currentUser.getId() : null),
                "Đã tính bảng lương & phân bổ quỹ Tip thành công"));
    }

    @PostMapping("/approve")
    @PreAuthorize("hasAuthority('HR:PAYROLL_TIP_POOL:APPROVE')")
    @Operation(summary = "Chốt & phê duyệt phát hành bảng lương (yêu cầu mã PIN, chưa đánh dấu đã chi trả)")
    public ResponseEntity<ApiResponse<AdminPayrollDtos.AdminPayrollSummaryResponse>> approvePayroll(
            @Valid @RequestBody AdminPayrollDtos.ApprovePayrollRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminPayrollService.approveAndLockPayroll(request, currentUser != null ? currentUser.getId() : null),
                "Đã chốt & phát hành phiếu lương (FINAL) tới cổng nhân viên"));
    }

    @PatchMapping("/{id}/adjust")
    @PreAuthorize("hasAuthority('HR:PAYROLL_TIP_POOL:APPROVE')")
    @Operation(summary = "Điều chỉnh Thưởng / Trừ phạt đi trễ / Tạm ứng trên phiếu lương dự tính")
    public ResponseEntity<ApiResponse<AdminPayrollDtos.AdminPayrollSummaryResponse>> adjustPayslip(
            @PathVariable UUID id,
            @Valid @RequestBody AdminPayrollDtos.UpdatePayslipAdjustmentRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminPayrollService.updatePayslipAdjustment(id, request, currentUser != null ? currentUser.getId() : null),
                "Đã cập nhật điều chỉnh phiếu lương thành công"));
    }

    @GetMapping("/adjustments")
    @PreAuthorize("hasAnyAuthority('HR:PAYROLL_TIP_POOL:APPROVE', 'HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Lấy sổ ghi nhận Thưởng / Phạt đi trễ / Vi phạm / Tạm ứng theo tháng")
    public ResponseEntity<ApiResponse<List<AdminPayrollDtos.PayrollAdjustmentItemDto>>> listAdjustments(
            @RequestParam(required = false) String month
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminPayrollService.listAdjustmentsByMonth(month),
                "Lấy sổ ghi nhận thưởng phạt thành công"));
    }

    @PostMapping("/adjustments")
    @PreAuthorize("hasAnyAuthority('HR:PAYROLL_TIP_POOL:APPROVE', 'HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Ghi nhận nhanh Thưởng nóng / Phạt đi trễ / Vi phạm / Tạm ứng trong ca (tự động ánh xạ sang bảng lương)")
    public ResponseEntity<ApiResponse<AdminPayrollDtos.PayrollAdjustmentItemDto>> createAdjustment(
            @Valid @RequestBody AdminPayrollDtos.CreatePayrollAdjustmentRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminPayrollService.createAdjustment(request, currentUser != null ? currentUser.getId() : null),
                "Đã ghi nhận và tự động cập nhật sang bảng lương"));
    }

    @DeleteMapping("/adjustments/{id}")
    @PreAuthorize("hasAnyAuthority('HR:PAYROLL_TIP_POOL:APPROVE', 'HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Xóa một bản ghi thưởng/phạt (khi kỳ lương chưa chốt FINAL)")
    public ResponseEntity<ApiResponse<Void>> deleteAdjustment(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        adminPayrollService.deleteAdjustment(id, currentUser != null ? currentUser.getId() : null);
        return ResponseEntity.ok(ApiResponse.success(null, "Đã xóa bản ghi thưởng/phạt và cập nhật lại bảng lương"));
    }

    @PostMapping("/mark-paid")
    @PreAuthorize("hasAuthority('HR:PAYROLL_TIP_POOL:APPROVE')")
    @Operation(summary = "Xác nhận đã giải ngân/chi trả tiền lương & quỹ Tip cho kỳ lương đã chốt (FINAL)")
    public ResponseEntity<ApiResponse<AdminPayrollDtos.AdminPayrollSummaryResponse>> markPayrollPaid(
            @Valid @RequestBody AdminPayrollDtos.MarkPayrollPaidRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminPayrollService.markPayrollPaid(request, currentUser != null ? currentUser.getId() : null),
                "Đã xác nhận chi trả bảng lương & quỹ Tip thành công"));
    }
}
