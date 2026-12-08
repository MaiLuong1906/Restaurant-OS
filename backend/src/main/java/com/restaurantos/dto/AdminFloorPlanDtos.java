package com.restaurantos.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * DTO phục vụ Quản lý & Thiết kế sơ đồ bàn 2.5D (UC_MGR_02).
 */
public final class AdminFloorPlanDtos {

    private AdminFloorPlanDtos() {}

    public record AdminZoneResponse(
            UUID id,
            String name,
            Integer displayOrder,
            long tableCount
    ) {}

    public record CreateZoneRequest(
            @NotBlank(message = "Tên khu vực không được để trống")
            @Size(max = 100, message = "Tên khu vực tối đa 100 ký tự")
            String name,
            @Min(value = 0, message = "Thứ tự hiển thị phải >= 0")
            @Max(value = 999, message = "Thứ tự hiển thị phải <= 999")
            Integer displayOrder
    ) {}

    public record UpdateZoneRequest(
            @NotBlank(message = "Tên khu vực không được để trống")
            @Size(max = 100, message = "Tên khu vực tối đa 100 ký tự")
            String name,
            @Min(value = 0, message = "Thứ tự hiển thị phải >= 0")
            @Max(value = 999, message = "Thứ tự hiển thị phải <= 999")
            Integer displayOrder
    ) {}

    public record CreateTableRequest(
            @NotBlank(message = "Mã bàn không được để trống")
            @Size(max = 50, message = "Mã bàn tối đa 50 ký tự")
            String tableNumber,
            @NotNull(message = "Khu vực (zoneId) không được để trống")
            UUID zoneId,
            @NotNull(message = "Số ghế tối đa không được để trống")
            @Min(value = 1, message = "Số ghế tối đa phải >= 1")
            @Max(value = 50, message = "Số ghế tối đa phải <= 50")
            Integer capacity,
            OrderDtos.TableLayoutCoordinates layoutCoordinates
    ) {}

    public record UpdateTableRequest(
            @NotBlank(message = "Mã bàn không được để trống")
            @Size(max = 50, message = "Mã bàn tối đa 50 ký tự")
            String tableNumber,
            @NotNull(message = "Khu vực (zoneId) không được để trống")
            UUID zoneId,
            @NotNull(message = "Số ghế tối đa không được để trống")
            @Min(value = 1, message = "Số ghế tối đa phải >= 1")
            @Max(value = 50, message = "Số ghế tối đa phải <= 50")
            Integer capacity,
            OrderDtos.TableLayoutCoordinates layoutCoordinates
    ) {}

    public record TableLayoutItem(
            @NotNull(message = "tableId không được để trống")
            UUID tableId,
            UUID zoneId,
            @NotNull(message = "layoutCoordinates không được để trống")
            OrderDtos.TableLayoutCoordinates layoutCoordinates
    ) {}

    public record BatchUpdateTableLayoutRequest(
            @NotEmpty(message = "Danh sách bàn cập nhật tọa độ không được để trống")
            @Size(max = 200, message = "Tối đa 200 bàn trong một lần cập nhật sơ đồ")
            List<@Valid TableLayoutItem> tables
    ) {}
}
