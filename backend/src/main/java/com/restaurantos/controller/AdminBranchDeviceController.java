package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.admin.AdminBranchDeviceDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.AdminBranchDeviceService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@Tag(name = "Admin Branches & LAN Devices", description = "Quản lý mạng lưới chi nhánh, VietQR, GPS Geofence & Thiết bị LAN (UC_OWN_01)")
public class AdminBranchDeviceController {

    private final AdminBranchDeviceService branchDeviceService;

    @GetMapping("/branches")
    @PreAuthorize("hasAuthority('SYS:STORE_PROFILE_LAN:UPDATE')")
    @Operation(summary = "Danh sách chi nhánh & cấu hình VietQR / Geofence")
    public ResponseEntity<ApiResponse<List<AdminBranchDeviceDtos.BranchResponse>>> listBranches() {
        return ResponseEntity.ok(ApiResponse.success(branchDeviceService.listBranches(), "Lấy danh sách chi nhánh thành công"));
    }

    @PostMapping("/branches")
    @PreAuthorize("hasAuthority('SYS:STORE_PROFILE_LAN:UPDATE')")
    @Operation(summary = "Khởi tạo chi nhánh mới trong mạng lưới")
    public ResponseEntity<ApiResponse<AdminBranchDeviceDtos.BranchResponse>> createBranch(
            @Valid @RequestBody AdminBranchDeviceDtos.UpsertBranchRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                branchDeviceService.createBranch(request, currentUser != null ? currentUser.getId() : null),
                "Tạo chi nhánh mới thành công"));
    }

    @PutMapping("/branches/{id}")
    @PreAuthorize("hasAuthority('SYS:STORE_PROFILE_LAN:UPDATE')")
    @Operation(summary = "Cập nhật thông tin chi nhánh, VietQR, VAT & GPS Geofencing")
    public ResponseEntity<ApiResponse<AdminBranchDeviceDtos.BranchResponse>> updateBranch(
            @PathVariable UUID id,
            @Valid @RequestBody AdminBranchDeviceDtos.UpsertBranchRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                branchDeviceService.updateBranch(id, request, currentUser != null ? currentUser.getId() : null),
                "Cập nhật chi nhánh thành công"));
    }

    @GetMapping("/devices")
    @PreAuthorize("hasAuthority('SYS:STORE_PROFILE_LAN:UPDATE')")
    @Operation(summary = "Danh sách thiết bị phần cứng LAN & máy in ESC/POS")
    public ResponseEntity<ApiResponse<List<AdminBranchDeviceDtos.DeviceResponse>>> listDevices(
            @RequestParam(required = false) UUID branchId
    ) {
        return ResponseEntity.ok(ApiResponse.success(branchDeviceService.listDevices(branchId), "Lấy danh sách thiết bị thành công"));
    }

    @PostMapping("/devices")
    @PreAuthorize("hasAuthority('SYS:STORE_PROFILE_LAN:UPDATE')")
    @Operation(summary = "Thêm thiết bị LAN / Máy in ESC/POS mới")
    public ResponseEntity<ApiResponse<AdminBranchDeviceDtos.DeviceResponse>> createDevice(
            @Valid @RequestBody AdminBranchDeviceDtos.CreateDeviceRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                branchDeviceService.createDevice(request), "Thêm thiết bị LAN thành công"));
    }

    @DeleteMapping("/devices/{id}")
    @PreAuthorize("hasAuthority('SYS:STORE_PROFILE_LAN:UPDATE')")
    @Operation(summary = "Xóa thiết bị LAN")
    public ResponseEntity<ApiResponse<Void>> deleteDevice(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        branchDeviceService.deleteDevice(id, currentUser != null ? currentUser.getId() : null);
        return ResponseEntity.ok(ApiResponse.success(null, "Đã xóa thiết bị"));
    }

    @PostMapping("/devices/{id}/test-print")
    @PreAuthorize("hasAuthority('SYS:STORE_PROFILE_LAN:UPDATE')")
    @Operation(summary = "Kiểm tra kết nối TCP thực tế tới máy in ESC/POS LAN")
    public ResponseEntity<ApiResponse<AdminBranchDeviceDtos.DeviceResponse>> testPrint(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(
                branchDeviceService.testPrintDevice(id), "Kết nối TCP tới thiết bị LAN thành công"));
    }
}
