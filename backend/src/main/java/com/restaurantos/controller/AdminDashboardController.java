package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.admin.AdminDashboardDtos;
import com.restaurantos.service.AdminDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/dashboard")
@RequiredArgsConstructor
@Tag(name = "Admin Dashboard & KDS SLA", description = "Tổng quan KPI vận hành & Giám sát SLA bếp KDS (UC_MGR_03)")
public class AdminDashboardController {

    private final AdminDashboardService adminDashboardService;

    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('REPORT:OPERATIONS_KPI:VIEW')")
    @Operation(summary = "Lấy KPI vận hành, hàng chờ phê duyệt & đơn hàng gần nhất")
    public ResponseEntity<ApiResponse<AdminDashboardDtos.DashboardSummaryResponse>> getSummary(
            @RequestParam(defaultValue = "live") String period
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminDashboardService.getDashboardSummary(period),
                "Lấy tổng quan KPI thành công"));
    }

    @GetMapping("/kds-sla")
    @PreAuthorize("hasAnyAuthority('REPORT:OPERATIONS_KPI:VIEW', 'KDS:QUEUE:VIEW')")
    @Operation(summary = "Giám sát SLA thực tế các món đang chế biến tại bếp KDS")
    public ResponseEntity<ApiResponse<AdminDashboardDtos.KdsSlaMonitorResponse>> getKdsSlaMonitor() {
        return ResponseEntity.ok(ApiResponse.success(
                adminDashboardService.getKdsSlaMonitor(),
                "Lấy dữ liệu giám sát SLA KDS thành công"));
    }

    @PatchMapping("/kds-sla/items/{orderItemId}/prioritize")
    @PreAuthorize("hasAnyAuthority('REPORT:OPERATIONS_KPI:VIEW', 'ORDER:ITEM_SERVE_EXPEDITE_UPDATE')")
    @Operation(summary = "Ưu tiên nấu gấp một món đang quá hạn SLA trên KDS")
    public ResponseEntity<ApiResponse<AdminDashboardDtos.KdsSlaItemRow>> prioritizeItem(
            @PathVariable UUID orderItemId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminDashboardService.prioritizeKdsItem(orderItemId),
                "Đã gửi lệnh ưu tiên nấu gấp tới bếp KDS"));
    }
}
