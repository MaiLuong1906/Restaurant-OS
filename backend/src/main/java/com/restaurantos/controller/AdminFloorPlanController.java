package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.AdminFloorPlanDtos;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.service.AdminFloorPlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@Tag(name = "Admin Floor Plan Management", description = "Quản lý & thiết kế sơ đồ bàn 2.5D và phân khu (UC_MGR_02)")
public class AdminFloorPlanController {

    private final AdminFloorPlanService adminFloorPlanService;

    // ─── Zones ────────────────────────────────────────────────────────────────

    @GetMapping("/zones")
    @PreAuthorize("hasAnyAuthority('TABLE:FLOOR_PLAN:VIEW', 'TABLE:FLOOR_LAYOUT:UPDATE')")
    @Operation(summary = "Lấy danh sách khu vực kèm số lượng bàn")
    public ResponseEntity<ApiResponse<List<AdminFloorPlanDtos.AdminZoneResponse>>> listZones() {
        return ResponseEntity.ok(ApiResponse.success(adminFloorPlanService.listZones()));
    }

    @PostMapping("/zones")
    @PreAuthorize("hasAuthority('TABLE:FLOOR_LAYOUT:UPDATE')")
    @Operation(summary = "Tạo mới khu vực bàn ăn")
    public ResponseEntity<ApiResponse<AdminFloorPlanDtos.AdminZoneResponse>> createZone(
            @Valid @RequestBody AdminFloorPlanDtos.CreateZoneRequest request
    ) {
        AdminFloorPlanDtos.AdminZoneResponse created = adminFloorPlanService.createZone(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(created, "Tạo khu vực thành công"));
    }

    @PutMapping("/zones/{id}")
    @PreAuthorize("hasAuthority('TABLE:FLOOR_LAYOUT:UPDATE')")
    @Operation(summary = "Cập nhật tên hoặc thứ tự hiển thị khu vực")
    public ResponseEntity<ApiResponse<AdminFloorPlanDtos.AdminZoneResponse>> updateZone(
            @PathVariable UUID id,
            @Valid @RequestBody AdminFloorPlanDtos.UpdateZoneRequest request
    ) {
        AdminFloorPlanDtos.AdminZoneResponse updated = adminFloorPlanService.updateZone(id, request);
        return ResponseEntity.ok(ApiResponse.success(updated, "Cập nhật khu vực thành công"));
    }

    @DeleteMapping("/zones/{id}")
    @PreAuthorize("hasAuthority('TABLE:FLOOR_LAYOUT:UPDATE')")
    @Operation(summary = "Xóa khu vực (chỉ khi không còn bàn ăn nào)")
    public ResponseEntity<ApiResponse<Void>> deleteZone(@PathVariable UUID id) {
        adminFloorPlanService.deleteZone(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Xóa khu vực thành công"));
    }

    // ─── Tables & Layout ──────────────────────────────────────────────────────

    @GetMapping("/tables")
    @PreAuthorize("hasAuthority('TABLE:FLOOR_LAYOUT:UPDATE')")
    @Operation(summary = "Lấy danh sách bàn đầy đủ (kèm qrCodeToken & layoutCoordinates) cho Quản lý/Chủ quán")
    public ResponseEntity<ApiResponse<List<OrderDtos.TableResponse>>> listTablesForAdmin() {
        return ResponseEntity.ok(ApiResponse.success(adminFloorPlanService.listTables()));
    }

    @PostMapping("/tables")
    @PreAuthorize("hasAuthority('TABLE:FLOOR_LAYOUT:UPDATE')")
    @Operation(summary = "Thêm bàn ăn mới vào sơ đồ")
    public ResponseEntity<ApiResponse<OrderDtos.TableResponse>> createTable(
            @Valid @RequestBody AdminFloorPlanDtos.CreateTableRequest request
    ) {
        OrderDtos.TableResponse created = adminFloorPlanService.createTable(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(created, "Tạo bàn ăn thành công"));
    }

    @PutMapping("/tables/{id}")
    @PreAuthorize("hasAuthority('TABLE:FLOOR_LAYOUT:UPDATE')")
    @Operation(summary = "Cập nhật thông số bàn (mã bàn, khu vực, số ghế, tọa độ/hình dáng)")
    public ResponseEntity<ApiResponse<OrderDtos.TableResponse>> updateTable(
            @PathVariable UUID id,
            @Valid @RequestBody AdminFloorPlanDtos.UpdateTableRequest request
    ) {
        OrderDtos.TableResponse updated = adminFloorPlanService.updateTable(id, request);
        return ResponseEntity.ok(ApiResponse.success(updated, "Cập nhật thông tin bàn thành công"));
    }

    @DeleteMapping("/tables/{id}")
    @PreAuthorize("hasAuthority('TABLE:FLOOR_LAYOUT:UPDATE')")
    @Operation(summary = "Xóa bàn ăn (chỉ khi bàn Trống và chưa phát sinh đơn hàng/đặt bàn)")
    public ResponseEntity<ApiResponse<Void>> deleteTable(@PathVariable UUID id) {
        adminFloorPlanService.deleteTable(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Xóa bàn ăn thành công"));
    }

    @PostMapping("/tables/{id}/regenerate-qr")
    @PreAuthorize("hasAuthority('TABLE:FLOOR_LAYOUT:UPDATE')")
    @Operation(summary = "Tạo mới mã QR token cho bàn ăn")
    public ResponseEntity<ApiResponse<OrderDtos.TableResponse>> regenerateQrToken(@PathVariable UUID id) {
        OrderDtos.TableResponse updated = adminFloorPlanService.regenerateQrToken(id);
        return ResponseEntity.ok(ApiResponse.success(updated, "Làm mới mã QR bàn thành công"));
    }

    @PutMapping("/tables/layout")
    @PreAuthorize("hasAuthority('TABLE:FLOOR_LAYOUT:UPDATE')")
    @Operation(summary = "Lưu hàng loạt tọa độ, kích thước, hình dáng và khu vực của sơ đồ bàn 2.5D")
    public ResponseEntity<ApiResponse<List<OrderDtos.TableResponse>>> batchUpdateLayout(
            @Valid @RequestBody AdminFloorPlanDtos.BatchUpdateTableLayoutRequest request
    ) {
        List<OrderDtos.TableResponse> updated = adminFloorPlanService.batchUpdateLayout(request);
        return ResponseEntity.ok(ApiResponse.success(updated, "Lưu sơ đồ bàn thành công"));
    }
}
