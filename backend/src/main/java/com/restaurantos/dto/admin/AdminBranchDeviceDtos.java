package com.restaurantos.dto.admin;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * DTOs cho Quản lý mạng lưới chi nhánh, VietQR & Thiết bị LAN (UC_OWN_01).
 */
public final class AdminBranchDeviceDtos {

    private AdminBranchDeviceDtos() {}

    public record BranchResponse(
            UUID id,
            String branchCode,
            String name,
            String brandSlogan,
            String address,
            String phone,
            String email,
            String vietqrBankId,
            String vietqrAccountNo,
            String vietqrAccountName,
            BigDecimal defaultVatRate,
            BigDecimal defaultServiceCharge,
            String wifiSsid,
            BigDecimal latitude,
            BigDecimal longitude,
            Integer geofenceRadiusMeters,
            Integer maxTables,
            Boolean isActive,
            Instant updatedAt
    ) {}

    public record UpsertBranchRequest(
            String branchCode,
            @NotBlank(message = "Tên chi nhánh không được để trống")
            String name,
            String brandSlogan,
            @NotBlank(message = "Địa chỉ chi nhánh không được để trống")
            String address,
            @NotBlank(message = "Số điện thoại chi nhánh không được để trống")
            String phone,
            @Email(message = "Địa chỉ email không hợp lệ")
            String email,
            String vietqrBankId,
            String vietqrAccountNo,
            String vietqrAccountName,
            @DecimalMin("0.0") @DecimalMax("100.0")
            BigDecimal defaultVatRate,
            @DecimalMin("0.0") @DecimalMax("100.0")
            BigDecimal defaultServiceCharge,
            String wifiSsid,
            String wifiPassword,
            @DecimalMin("-90.0") @DecimalMax("90.0")
            BigDecimal latitude,
            @DecimalMin("-180.0") @DecimalMax("180.0")
            BigDecimal longitude,
            @Min(10) Integer geofenceRadiusMeters,
            @Min(1) Integer maxTables,
            Boolean isActive
    ) {}

    public record DeviceResponse(
            UUID id,
            UUID branchId,
            String name,
            String deviceType,
            String model,
            String ipAddress,
            Integer port,
            String status,
            Integer paperLevelPct,
            Integer lastPingMs,
            Instant lastSeenAt
    ) {}

    public record CreateDeviceRequest(
            UUID branchId,
            @NotBlank(message = "Tên thiết bị không được để trống")
            String name,
            @NotBlank(message = "Loại thiết bị không được để trống")
            String deviceType,
            String model,
            @NotBlank(message = "Địa chỉ IP không được để trống")
            String ipAddress,
            @Min(1) @Max(65535) Integer port
    ) {}
}
