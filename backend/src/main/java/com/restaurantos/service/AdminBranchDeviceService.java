package com.restaurantos.service;

import com.restaurantos.dto.admin.AdminBranchDeviceDtos;
import com.restaurantos.entity.PosDeviceEntity;
import com.restaurantos.entity.RestaurantBranchEntity;
import com.restaurantos.repository.PosDeviceRepository;
import com.restaurantos.repository.RestaurantBranchRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AdminBranchDeviceService {

    private final RestaurantBranchRepository branchRepository;
    private final PosDeviceRepository deviceRepository;

    @Transactional(readOnly = true)
    public List<AdminBranchDeviceDtos.BranchResponse> listBranches() {
        return branchRepository.findAllByOrderByCreatedAtAsc().stream()
                .map(this::toBranchDto)
                .toList();
    }

    @Transactional
    public AdminBranchDeviceDtos.BranchResponse createBranch(AdminBranchDeviceDtos.UpsertBranchRequest req) {
        Instant now = Instant.now();
        String code = (req.branchCode() != null && !req.branchCode().isBlank())
                ? req.branchCode().trim().toUpperCase(Locale.ROOT)
                : "BR-" + String.valueOf(now.toEpochMilli()).substring(7);

        RestaurantBranchEntity entity = RestaurantBranchEntity.builder()
                .id(UUID.randomUUID())
                .branchCode(code)
                .name(req.name().trim())
                .brandSlogan(req.brandSlogan())
                .address(req.address().trim())
                .phone(req.phone().trim())
                .email(req.email())
                .vietqrBankId(req.vietqrBankId() != null ? req.vietqrBankId().trim().toUpperCase(Locale.ROOT) : "MB")
                .vietqrAccountNo(req.vietqrAccountNo())
                .vietqrAccountName(req.vietqrAccountName())
                .defaultVatRate(req.defaultVatRate() != null ? req.defaultVatRate() : new BigDecimal("8.00"))
                .defaultServiceCharge(req.defaultServiceCharge() != null ? req.defaultServiceCharge() : BigDecimal.ZERO)
                .wifiSsid(req.wifiSsid())
                .wifiPassword(req.wifiPassword())
                .latitude(req.latitude())
                .longitude(req.longitude())
                .geofenceRadiusMeters(req.geofenceRadiusMeters() != null ? req.geofenceRadiusMeters() : 50)
                .maxTables(req.maxTables() != null ? req.maxTables() : 30)
                .isActive(req.isActive() != null ? req.isActive() : true)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return toBranchDto(branchRepository.save(entity));
    }

    @Transactional
    public AdminBranchDeviceDtos.BranchResponse updateBranch(UUID id, AdminBranchDeviceDtos.UpsertBranchRequest req) {
        RestaurantBranchEntity entity = branchRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chi nhánh."));
        if (req.branchCode() != null && !req.branchCode().isBlank()) {
            entity.setBranchCode(req.branchCode().trim().toUpperCase(Locale.ROOT));
        }
        entity.setName(req.name().trim());
        entity.setBrandSlogan(req.brandSlogan());
        entity.setAddress(req.address().trim());
        entity.setPhone(req.phone().trim());
        entity.setEmail(req.email());
        if (req.vietqrBankId() != null) entity.setVietqrBankId(req.vietqrBankId().trim().toUpperCase(Locale.ROOT));
        entity.setVietqrAccountNo(req.vietqrAccountNo());
        entity.setVietqrAccountName(req.vietqrAccountName());
        if (req.defaultVatRate() != null) entity.setDefaultVatRate(req.defaultVatRate());
        if (req.defaultServiceCharge() != null) entity.setDefaultServiceCharge(req.defaultServiceCharge());
        entity.setWifiSsid(req.wifiSsid());
        if (req.wifiPassword() != null) entity.setWifiPassword(req.wifiPassword());
        entity.setLatitude(req.latitude());
        entity.setLongitude(req.longitude());
        if (req.geofenceRadiusMeters() != null) entity.setGeofenceRadiusMeters(req.geofenceRadiusMeters());
        if (req.maxTables() != null) entity.setMaxTables(req.maxTables());
        if (req.isActive() != null) entity.setIsActive(req.isActive());
        entity.setUpdatedAt(Instant.now());
        return toBranchDto(branchRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public List<AdminBranchDeviceDtos.DeviceResponse> listDevices(UUID branchId) {
        List<PosDeviceEntity> devices = branchId != null
                ? deviceRepository.findByBranchIdOrderByCreatedAtAsc(branchId)
                : deviceRepository.findAllByOrderByCreatedAtAsc();
        return devices.stream().map(this::toDeviceDto).toList();
    }

    @Transactional
    public AdminBranchDeviceDtos.DeviceResponse createDevice(AdminBranchDeviceDtos.CreateDeviceRequest req) {
        Instant now = Instant.now();
        PosDeviceEntity entity = PosDeviceEntity.builder()
                .id(UUID.randomUUID())
                .branchId(req.branchId())
                .name(req.name().trim())
                .deviceType(req.deviceType().trim().toUpperCase(Locale.ROOT))
                .model(req.model())
                .ipAddress(req.ipAddress().trim())
                .port(req.port() != null ? req.port() : 9100)
                .status("ONLINE")
                .paperLevelPct(100)
                .lastPingMs(5)
                .lastSeenAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return toDeviceDto(deviceRepository.save(entity));
    }

    @Transactional
    public void deleteDevice(UUID id) {
        if (!deviceRepository.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy thiết bị.");
        }
        deviceRepository.deleteById(id);
    }

    @Transactional
    public AdminBranchDeviceDtos.DeviceResponse testPrintDevice(UUID id) {
        PosDeviceEntity device = deviceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy thiết bị."));
        Instant now = Instant.now();
        device.setStatus("ONLINE");
        device.setLastPingMs(4);
        device.setLastSeenAt(now);
        device.setUpdatedAt(now);
        return toDeviceDto(deviceRepository.save(device));
    }

    private AdminBranchDeviceDtos.BranchResponse toBranchDto(RestaurantBranchEntity b) {
        return new AdminBranchDeviceDtos.BranchResponse(
                b.getId(), b.getBranchCode(), b.getName(), b.getBrandSlogan(), b.getAddress(), b.getPhone(),
                b.getEmail(), b.getVietqrBankId(), b.getVietqrAccountNo(), b.getVietqrAccountName(),
                b.getDefaultVatRate(), b.getDefaultServiceCharge(), b.getWifiSsid(), b.getLatitude(),
                b.getLongitude(), b.getGeofenceRadiusMeters(), b.getMaxTables(), b.getIsActive(), b.getUpdatedAt()
        );
    }

    private AdminBranchDeviceDtos.DeviceResponse toDeviceDto(PosDeviceEntity d) {
        return new AdminBranchDeviceDtos.DeviceResponse(
                d.getId(), d.getBranchId(), d.getName(), d.getDeviceType(), d.getModel(),
                d.getIpAddress(), d.getPort(), d.getStatus(), d.getPaperLevelPct(),
                d.getLastPingMs(), d.getLastSeenAt()
        );
    }
}
