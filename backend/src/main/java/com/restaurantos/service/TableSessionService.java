package com.restaurantos.service;

import com.restaurantos.dto.TableSessionDtos;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.TableSessionEntity;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.repository.TableSessionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Quản lý phiên bàn & mã PIN 4 số của Chủ bàn (Table Host) cho Giỏ hàng nhóm.
 * Lưu ý kiến trúc (SF-10): Bộ đếm chống brute-force PIN (pinAttemptsCache) và thứ tự khách (memberSequenceByTable)
 * được lưu trong bộ nhớ của tiến trình hiện tại (single-instance); phiên bàn chính thức lưu bền vững trong bảng
 * table_sessions kèm ràng buộc uq_table_sessions_one_active đảm bảo tối đa 1 phiên active mỗi bàn.
 */
@Service
@Slf4j
public class TableSessionService {

    private final TableRepository tableRepository;
    private final TableSessionRepository tableSessionRepository;
    private final ObjectProvider<TableCartService> tableCartServiceProvider;
    private final SecureRandom secureRandom = new SecureRandom();

    // Lưu vết số lần nhập sai PIN: key = "{tableId}:{deviceId}" hoặc "TABLE:{tableId}", value = [count, lastFailedEpochMs]
    private final Map<String, long[]> pinAttemptsCache = new ConcurrentHashMap<>();
    // Đếm thứ tự khách gia nhập theo bàn để gán tên ngắn gọn ("Khách 2", "Khách 3"...) khi khách không nhập tên
    private final Map<UUID, AtomicInteger> memberSequenceByTable = new ConcurrentHashMap<>();

    private static final int MAX_DEVICE_FAILED_ATTEMPTS = 3;
    private static final int MAX_TABLE_FAILED_ATTEMPTS = 10;
    private static final long LOCKOUT_DURATION_MS = 30_000L;       // Khóa 30s khi vượt ngưỡng
    private static final long ATTEMPT_WINDOW_TTL_MS = 5 * 60_000L; // Reset các lần sai lẻ sau 5 phút không hoạt động

    public TableSessionService(
            TableRepository tableRepository,
            TableSessionRepository tableSessionRepository) {
        this(tableRepository, tableSessionRepository, null);
    }

    @Autowired
    public TableSessionService(
            TableRepository tableRepository,
            TableSessionRepository tableSessionRepository,
            ObjectProvider<TableCartService> tableCartServiceProvider) {
        this.tableRepository = tableRepository;
        this.tableSessionRepository = tableSessionRepository;
        this.tableCartServiceProvider = tableCartServiceProvider;
    }

    /**
     * Lấy trạng thái phiên bàn (MF-1 & MF-2):
     * - Khóa bi quan dòng bàn (SELECT ... FOR UPDATE) + partial unique index uq_table_sessions_one_active
     *   để chống race condition tạo trùng 2 phiên active khi 2 khách quét QR đầu tiên cùng lúc.
     * - Không bao giờ ghi plaintext PIN ra application log.
     */
    @Transactional
    public TableSessionDtos.TableSessionStatusResponse getSessionStatus(UUID tableId, String deviceId, String tableToken) {
        TableEntity table = verifyTableForUpdate(tableId, tableToken);
        // NEW-MF-1: Chuẩn hóa deviceId thống nhất (.trim()), không chấp nhận chuỗi rỗng/khoảng trắng
        String normalizedDeviceId = (deviceId != null && !deviceId.isBlank()) ? deviceId.trim() : null;

        Optional<TableSessionEntity> activeSessionOpt = tableSessionRepository.findByTableIdAndIsActiveTrue(tableId);

        if (activeSessionOpt.isEmpty()) {
            // Chỉ khởi tạo phiên MỚI (người quét đầu tiên thành Chủ bàn) khi bàn đang phục vụ.
            // Bàn đang BILLING (khóa thanh toán) mà không còn phiên thì người lạ không được chiếm quyền chủ bàn.
            if (!"SERVING".equalsIgnoreCase(table.getStatus())) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Bàn đang trong quá trình thanh toán, không thể mở phiên gọi món mới. Vui lòng liên hệ nhân viên phục vụ.");
            }
            if (normalizedDeviceId == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Yêu cầu mã thiết bị (deviceId) hợp lệ để khởi tạo phiên bàn mới.");
            }
            String newPin = String.format("%04d", secureRandom.nextInt(10000));
            Instant now = Instant.now();

            TableSessionEntity session = TableSessionEntity.builder()
                    .tableId(tableId)
                    .sessionPin(newPin)
                    .hostDeviceId(normalizedDeviceId)
                    .isActive(true)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();

            try {
                tableSessionRepository.saveAndFlush(session);
                log.info("Khởi tạo phiên bàn mới thành công: Table={}, HostDevice={}", table.getTableNumber(), normalizedDeviceId);

                return new TableSessionDtos.TableSessionStatusResponse(
                        tableId,
                        table.getTableNumber(),
                        table.getStatus(),
                        true,
                        true,
                        newPin,
                        false,
                        0L
                );
            } catch (DataIntegrityViolationException ex) {
                log.info("Phát hiện tạo đồng thời phiên bàn Table={}, đọc lại phiên active hiện hữu", table.getTableNumber());
                activeSessionOpt = tableSessionRepository.findByTableIdAndIsActiveTrue(tableId);
                if (activeSessionOpt.isEmpty()) {
                    throw ex;
                }
            }
        }

        TableSessionEntity session = activeSessionOpt.get();
        String storedHostDeviceId = session.getHostDeviceId() != null ? session.getHostDeviceId().trim() : null;
        boolean isHost = normalizedDeviceId != null
                && storedHostDeviceId != null
                && !storedHostDeviceId.isEmpty()
                && normalizedDeviceId.equals(storedHostDeviceId);
        String resolvedDeviceId = normalizedDeviceId != null ? normalizedDeviceId : "anonymous";
        long lockoutSecondsLeft = isHost ? 0L : getLockoutSecondsLeft(tableId, resolvedDeviceId);

        return new TableSessionDtos.TableSessionStatusResponse(
                tableId,
                table.getTableNumber(),
                table.getStatus(),
                true,
                isHost,
                isHost ? session.getSessionPin() : null,
                !isHost,
                lockoutSecondsLeft
        );
    }

    /**
     * Khách thứ 2 trở đi nhập mã PIN 4 số để gia nhập phiên bàn (MF-3):
     * - Rate-limiting 2 tầng:
     *   1) Theo thiết bị (tableId:deviceId): sai 3 lần khóa 30s.
     *   2) Tổng toàn bàn (TABLE:tableId): sai cộng dồn 10 lần trong 5 phút khóa 30s bất kể đổi deviceId.
     * - Các lần sai dưới ngưỡng tự hết hạn sau 5 phút.
     */
    @Transactional(readOnly = true)
    public TableSessionDtos.JoinTableSessionResponse joinSession(
            UUID tableId,
            TableSessionDtos.JoinTableSessionRequest request,
            String tableToken) {

        TableEntity table = verifyTableReadOnly(tableId, tableToken);
        String deviceId = (request.deviceId() != null && !request.deviceId().isBlank())
                ? request.deviceId().trim()
                : "anonymous";
        String deviceKey = deviceRateLimitKey(tableId, deviceId);
        String tableKey = tableRateLimitKey(tableId);

        // 1. Kiểm tra Rate-limiting chống brute-force ở cả cấp bàn lẫn cấp thiết bị
        checkPinRateLimit(tableId, deviceId);

        // 2. Kiểm tra phiên hoạt động của bàn
        TableSessionEntity session = tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Bàn này hiện chưa có phiên hoạt động nào. Vui lòng quét lại mã QR bàn."));

        // 3. Đối chiếu PIN 4 số
        if (!session.getSessionPin().equals(request.pin().trim())) {
            int deviceFailures = recordFailedAttempt(deviceKey);
            int tableFailures = recordFailedAttempt(tableKey);

            if (tableFailures >= MAX_TABLE_FAILED_ATTEMPTS) {
                throw new ResponseStatusException(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "Bàn này đã nhập sai mã PIN quá nhiều lần. Tạm khóa nhập PIN trong 30 giây để bảo vệ phiên bàn.");
            }

            int remaining = Math.max(0, MAX_DEVICE_FAILED_ATTEMPTS - deviceFailures);
            if (remaining == 0) {
                throw new ResponseStatusException(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "Bạn đã nhập sai mã PIN 3 lần liên tiếp. Vui lòng thử lại sau 30 giây.");
            }
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Mã PIN không chính xác. Bạn còn " + remaining + " lần thử.");
        }

        // 4. Nhập đúng -> Xóa bộ đếm lỗi của thiết bị (giữ bộ đếm tổng bàn chống dò mã song song)
        pinAttemptsCache.remove(deviceKey);
        String rawName = request.customerName() != null ? request.customerName().trim() : "";
        String assignedName;
        if (!rawName.isEmpty()) {
            assignedName = rawName;
        } else {
            int memberNo = memberSequenceByTable
                    .computeIfAbsent(tableId, k -> new AtomicInteger(1))
                    .incrementAndGet();
            assignedName = "Khách " + memberNo;
        }
        log.info("Khách gia nhập phiên bàn thành công: Table={}, DeviceId={}, Name={}",
                table.getTableNumber(), deviceId, assignedName);

        return new TableSessionDtos.JoinTableSessionResponse(
                true,
                tableId,
                table.getTableNumber(),
                table.getQrCodeToken(),
                assignedName,
                "Gia nhập phiên bàn thành công"
        );
    }

    /**
     * Đóng phiên bàn khi bàn chuyển về VACANT (MF-6):
     * - Vô hiệu hóa active session và dọn sạch giỏ hàng nhóm + cache rate-limit của phiên cũ.
     * - KHÔNG xoay qr_code_token để giữ nguyên hiệu lực cho mã QR in cố định trên bàn và link đặt bàn trước
     *   (bí mật theo từng lượt khách đã có mã PIN 4 số của phiên bàn bảo vệ).
     */
    @Transactional
    public void closeSession(UUID tableId) {
        TableEntity table = tableRepository.findById(tableId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bàn không tồn tại"));

        Instant now = Instant.now();
        tableSessionRepository.findByTableIdAndIsActiveTrue(tableId).ifPresent(session -> {
            session.setIsActive(false);
            session.setClosedAt(now);
            session.setUpdatedAt(now);
            tableSessionRepository.save(session);
            log.info("Đã đóng phiên bàn Table={}", table.getTableNumber());
        });

        // Dọn dẹp bộ đếm thành viên, rate-limit PIN và giỏ hàng nháp của phiên cũ
        memberSequenceByTable.remove(tableId);
        String prefix = tableId + ":";
        pinAttemptsCache.remove(tableRateLimitKey(tableId));
        pinAttemptsCache.keySet().removeIf(k -> k.startsWith(prefix));

        if (tableCartServiceProvider != null) {
            TableCartService cartService = tableCartServiceProvider.getIfAvailable();
            if (cartService != null) {
                cartService.clearCartForClosedSession(tableId);
            }
        }
    }

    private String deviceRateLimitKey(UUID tableId, String deviceId) {
        return tableId + ":" + deviceId;
    }

    private String tableRateLimitKey(UUID tableId) {
        return "TABLE:" + tableId;
    }

    private long getLockoutSecondsLeft(UUID tableId, String deviceId) {
        long deviceLockout = getKeyLockoutSeconds(deviceRateLimitKey(tableId, deviceId), MAX_DEVICE_FAILED_ATTEMPTS);
        long tableLockout = getKeyLockoutSeconds(tableRateLimitKey(tableId), MAX_TABLE_FAILED_ATTEMPTS);
        return Math.max(deviceLockout, tableLockout);
    }

    private long getKeyLockoutSeconds(String key, int maxAttempts) {
        long[] attemptData = pinAttemptsCache.get(key);
        if (attemptData == null) {
            return 0L;
        }
        int count = (int) attemptData[0];
        long lastFailedAt = attemptData[1];
        long now = System.currentTimeMillis();
        long elapsed = now - lastFailedAt;

        if (count >= maxAttempts) {
            if (elapsed < LOCKOUT_DURATION_MS) {
                return (LOCKOUT_DURATION_MS - elapsed + 999) / 1000;
            }
            pinAttemptsCache.remove(key);
            return 0L;
        }

        // Hết hạn các lần sai lẻ dưới ngưỡng sau 5 phút
        if (elapsed >= ATTEMPT_WINDOW_TTL_MS) {
            pinAttemptsCache.remove(key);
        }
        return 0L;
    }

    private void checkPinRateLimit(UUID tableId, String deviceId) {
        long tableSecondsLeft = getKeyLockoutSeconds(tableRateLimitKey(tableId), MAX_TABLE_FAILED_ATTEMPTS);
        if (tableSecondsLeft > 0) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Bàn này đang tạm khóa nhập mã PIN để chống dò mã. Vui lòng thử lại sau " + tableSecondsLeft + " giây.");
        }
        long deviceSecondsLeft = getKeyLockoutSeconds(deviceRateLimitKey(tableId, deviceId), MAX_DEVICE_FAILED_ATTEMPTS);
        if (deviceSecondsLeft > 0) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Bạn đã nhập sai mã PIN quá 3 lần. Vui lòng thử lại sau " + deviceSecondsLeft + " giây.");
        }
    }

    private int recordFailedAttempt(String key) {
        long now = System.currentTimeMillis();
        long[] updated = pinAttemptsCache.compute(key, (k, v) -> {
            if (v == null || (now - v[1]) >= ATTEMPT_WINDOW_TTL_MS) {
                return new long[]{1, now};
            }
            return new long[]{v[0] + 1, now};
        });
        return (int) updated[0];
    }

    private TableEntity verifyTableForUpdate(UUID tableId, String tableToken) {
        validateTokenHeaderPresent(tableToken);
        TableEntity table = tableRepository.findByIdForUpdate(tableId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bàn không tồn tại"));
        validateQrTokenMatches(table, tableToken);
        validateTableOpenForCustomer(table);
        return table;
    }

    private TableEntity verifyTableReadOnly(UUID tableId, String tableToken) {
        validateTokenHeaderPresent(tableToken);
        TableEntity table = tableRepository.findById(tableId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bàn không tồn tại"));
        validateQrTokenMatches(table, tableToken);
        validateTableOpenForCustomer(table);
        return table;
    }

    private void validateTableOpenForCustomer(TableEntity table) {
        String status = table.getStatus() != null ? table.getStatus().trim().toUpperCase() : "VACANT";
        if ("SERVING".equals(status) || "BILLING".equals(status)) {
            return;
        }
        if ("CLEANING".equals(status)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Bàn đang được dọn dẹp, vui lòng đợi trong giây lát hoặc liên hệ nhân viên phục vụ."
            );
        }
        if ("RESERVED".equals(status)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Bàn này đã được đặt trước. Vui lòng liên hệ nhân viên để làm thủ tục nhận bàn."
            );
        }
        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Bàn chưa được mở, vui lòng liên hệ nhân viên phục vụ."
        );
    }

    private void validateTokenHeaderPresent(String tableToken) {
        if (tableToken == null || tableToken.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Yêu cầu mã QR bàn hợp lệ (X-Table-Token) để truy cập phiên bàn");
        }
    }

    private void validateQrTokenMatches(TableEntity table, String tableToken) {
        if (table.getQrCodeToken() == null || !table.getQrCodeToken().equals(tableToken.trim())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Mã QR bàn không khớp với bàn này");
        }
    }
}
