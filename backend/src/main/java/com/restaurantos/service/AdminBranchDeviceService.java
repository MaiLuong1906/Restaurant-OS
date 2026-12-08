package com.restaurantos.service;

import com.restaurantos.dto.admin.AdminBranchDeviceDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.PosDeviceEntity;
import com.restaurantos.entity.RestaurantBranchEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.PosDeviceRepository;
import com.restaurantos.repository.RestaurantBranchRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminBranchDeviceService {

    private static final Set<String> VALID_DEVICE_TYPES = Set.of(
            "CASHIER_PRINTER", "KITCHEN_PRINTER", "KDS_TABLET", "POS_TERMINAL");
    private static final Pattern VALID_IP_OR_HOST = Pattern.compile(
            "^(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$|^[a-zA-Z0-9.-]{1,64}$");
    private static final int TCP_PROBE_TIMEOUT_MS = 2000;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final RestaurantBranchRepository branchRepository;
    private final PosDeviceRepository deviceRepository;
    private final AdminAuditLogRepository auditLogRepository;

    @Value("${app.security.jwt-secret:RestaurantOS-Default-Encryption-Seed-Change-In-Prod-2026}")
    private String encryptionSeed;

    @Transactional(readOnly = true)
    public List<AdminBranchDeviceDtos.BranchResponse> listBranches() {
        return branchRepository.findAllByOrderByCreatedAtAsc().stream()
                .map(this::toBranchDto)
                .toList();
    }

    @Transactional
    public AdminBranchDeviceDtos.BranchResponse createBranch(AdminBranchDeviceDtos.UpsertBranchRequest req, UUID actorId) {
        Instant now = Instant.now();
        String code = (req.branchCode() != null && !req.branchCode().isBlank())
                ? req.branchCode().trim().toUpperCase(Locale.ROOT)
                : "BR-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);

        if (branchRepository.findByBranchCodeIgnoreCase(code).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã chi nhánh '" + code + "' đã tồn tại.");
        }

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
                .wifiPassword(encryptWifiPassword(req.wifiPassword()))
                .latitude(req.latitude())
                .longitude(req.longitude())
                .geofenceRadiusMeters(req.geofenceRadiusMeters() != null ? req.geofenceRadiusMeters() : 50)
                .maxTables(req.maxTables() != null ? req.maxTables() : 30)
                .isActive(req.isActive() != null ? req.isActive() : true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        RestaurantBranchEntity saved;
        try {
            saved = branchRepository.save(entity);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã chi nhánh '" + code + "' đã tồn tại.");
        }

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("BRANCH_CREATED")
                .targetType("RESTAURANT_BRANCH")
                .targetId(saved.getId())
                .actorId(actorId)
                .reason("Khởi tạo chi nhánh " + saved.getBranchCode() + " - " + saved.getName())
                .createdAt(now)
                .build());

        return toBranchDto(saved);
    }

    @Transactional
    public AdminBranchDeviceDtos.BranchResponse updateBranch(UUID id, AdminBranchDeviceDtos.UpsertBranchRequest req, UUID actorId) {
        RestaurantBranchEntity entity = branchRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chi nhánh."));

        if (req.branchCode() != null && !req.branchCode().isBlank()) {
            String nextCode = req.branchCode().trim().toUpperCase(Locale.ROOT);
            branchRepository.findByBranchCodeIgnoreCase(nextCode)
                    .filter(other -> !other.getId().equals(id))
                    .ifPresent(other -> {
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã chi nhánh '" + nextCode + "' đã được sử dụng.");
                    });
            entity.setBranchCode(nextCode);
        }

        boolean vietqrChanged = !Objects.equals(entity.getVietqrBankId(), req.vietqrBankId() != null ? req.vietqrBankId().trim().toUpperCase(Locale.ROOT) : entity.getVietqrBankId())
                || !Objects.equals(entity.getVietqrAccountNo(), req.vietqrAccountNo())
                || !Objects.equals(entity.getVietqrAccountName(), req.vietqrAccountName());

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
        if (req.wifiPassword() != null && !req.wifiPassword().isBlank()) {
            entity.setWifiPassword(encryptWifiPassword(req.wifiPassword()));
        }
        entity.setLatitude(req.latitude());
        entity.setLongitude(req.longitude());
        if (req.geofenceRadiusMeters() != null) entity.setGeofenceRadiusMeters(req.geofenceRadiusMeters());
        if (req.maxTables() != null) entity.setMaxTables(req.maxTables());
        if (req.isActive() != null) entity.setIsActive(req.isActive());
        Instant now = Instant.now();
        entity.setUpdatedAt(now);

        RestaurantBranchEntity saved;
        try {
            saved = branchRepository.save(entity);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã chi nhánh bị trùng lặp.");
        }

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType(vietqrChanged ? "BRANCH_VIETQR_UPDATED" : "BRANCH_UPDATED")
                .targetType("RESTAURANT_BRANCH")
                .targetId(saved.getId())
                .actorId(actorId)
                .reason((vietqrChanged ? "Cập nhật cấu hình thanh toán VietQR & " : "Cập nhật ") + "chi nhánh " + saved.getName())
                .createdAt(now)
                .build());

        return toBranchDto(saved);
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
        String deviceType = req.deviceType() != null ? req.deviceType().trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_DEVICE_TYPES.contains(deviceType)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Loại thiết bị không hợp lệ (chỉ chấp nhận CASHIER_PRINTER, KITCHEN_PRINTER, KDS_TABLET, POS_TERMINAL): " + req.deviceType());
        }
        String ip = req.ipAddress() != null ? req.ipAddress().trim() : "";
        if (!VALID_IP_OR_HOST.matcher(ip).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Địa chỉ IP/Hostname không hợp lệ: " + req.ipAddress());
        }
        int port = req.port() != null ? req.port() : 9100;
        if (port < 1 || port > 65535) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cổng kết nối (port) phải từ 1 đến 65535.");
        }
        if (req.branchId() != null && !branchRepository.existsById(req.branchId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chi nhánh: " + req.branchId());
        }

        Instant now = Instant.now();
        // Thiết bị mới chưa được kiểm tra kết nối -> trạng thái UNKNOWN, không giả lập ONLINE/5ms
        PosDeviceEntity entity = PosDeviceEntity.builder()
                .id(UUID.randomUUID())
                .branchId(req.branchId())
                .name(req.name().trim())
                .deviceType(deviceType)
                .model(req.model())
                .ipAddress(ip)
                .port(port)
                .status("UNKNOWN")
                .paperLevelPct(null)
                .lastPingMs(null)
                .lastSeenAt(null)
                .createdAt(now)
                .updatedAt(now)
                .build();
        try {
            return toDeviceDto(deviceRepository.save(entity));
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Thiết bị tại địa chỉ " + ip + ":" + port + " đã tồn tại trong chi nhánh này.");
        }
    }

    @Transactional
    public void deleteDevice(UUID id, UUID actorId) {
        PosDeviceEntity device = deviceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy thiết bị."));
        deviceRepository.delete(device);

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("DEVICE_DELETED")
                .targetType("POS_DEVICE")
                .targetId(device.getId())
                .actorId(actorId)
                .reason("Xóa thiết bị LAN " + device.getName() + " (" + device.getIpAddress() + ":" + device.getPort() + ")")
                .createdAt(Instant.now())
                .build());
    }

    /**
     * Kiểm tra kết nối TCP thực tế tới ipAddress:port (timeout 2s).
     * Chỉ đánh dấu ONLINE khi kết nối thành công; ngược lại đánh dấu OFFLINE và trả 502 Bad Gateway.
     */
    @Transactional
    public AdminBranchDeviceDtos.DeviceResponse testPrintDevice(UUID id) {
        PosDeviceEntity device = deviceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy thiết bị."));
        Instant now = Instant.now();
        int port = device.getPort() != null ? device.getPort() : 9100;

        try {
            int latencyMs = probeTcpDevice(device.getIpAddress(), port);
            device.setStatus("ONLINE");
            device.setLastPingMs(latencyMs);
            device.setLastSeenAt(now);
            device.setUpdatedAt(now);
            return toDeviceDto(deviceRepository.save(device));
        } catch (IOException ex) {
            device.setStatus("OFFLINE");
            device.setLastPingMs(null);
            device.setUpdatedAt(now);
            deviceRepository.save(device);
            log.warn("TCP probe failed for device={} ({}:{}): {}", device.getName(), device.getIpAddress(), port, ex.getMessage());
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Không thể kết nối TCP tới thiết bị '" + device.getName() + "' (" + device.getIpAddress() + ":" + port
                            + "). Vui lòng kiểm tra nguồn điện và mạng LAN nội bộ.");
        }
    }

    protected int probeTcpDevice(String ipAddress, int port) throws IOException {
        long startNs = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ipAddress, port), TCP_PROBE_TIMEOUT_MS);
            long elapsedMs = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
            return (int) Math.min(elapsedMs, Integer.MAX_VALUE);
        }
    }

    /**
     * Mã hóa mật khẩu WiFi bằng AES-256-GCM trước khi lưu DB (không lưu plaintext).
     */
    String encryptWifiPassword(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            return null;
        }
        String trimmed = rawPassword.trim();
        if (trimmed.startsWith("ENC:")) {
            return trimmed;
        }
        try {
            String seed = (encryptionSeed != null && !encryptionSeed.isBlank())
                    ? encryptionSeed
                    : "RestaurantOS-Default-Encryption-Seed-Change-In-Prod-2026";
            byte[] keyBytes = MessageDigest.getInstance("SHA-256")
                    .digest(seed.getBytes(StandardCharsets.UTF_8));
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "AES");
            byte[] iv = new byte[12];
            SECURE_RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(128, iv));
            byte[] encrypted = cipher.doFinal(trimmed.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return "ENC:" + Base64.getEncoder().encodeToString(combined);
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể mã hóa mật khẩu WiFi chi nhánh", ex);
        }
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
