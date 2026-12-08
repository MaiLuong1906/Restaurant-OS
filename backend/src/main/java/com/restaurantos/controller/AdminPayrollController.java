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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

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
            @Valid @RequestBody AdminPayrollDtos.GeneratePayrollRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminPayrollService.generatePayroll(request),
                "Đã tính bảng lương & phân bổ quỹ Tip thành công"));
    }

    @PostMapping("/approve")
    @PreAuthorize("hasAuthority('HR:PAYROLL_TIP_POOL:APPROVE')")
    @Operation(summary = "Chốt & phê duyệt phát hành bảng lương (yêu cầu mã PIN)")
    public ResponseEntity<ApiResponse<AdminPayrollDtos.AdminPayrollSummaryResponse>> approvePayroll(
            @Valid @RequestBody AdminPayrollDtos.ApprovePayrollRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminPayrollService.approveAndLockPayroll(request, currentUser != null ? currentUser.getId() : null),
                "Đã chốt & phát hành phiếu lương tới cổng nhân viên"));
    }
}
