package com.restaurantos.service;

import com.restaurantos.dto.TableSessionDtos;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.TableSessionEntity;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.repository.TableSessionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

@Service
@RequiredArgsConstructor
@Slf4j
public class TableSessionService {

    private final TableRepository tableRepository;
    private final TableSessionRepository tableSessionRepository;
    private final SecureRandom secureRandom = new SecureRandom();

    // Lưu vết số lần nhập sai PIN theo tableId:deviceId: value = [count, lastFailedEpochMs]
    private final Map<String, long[]> pinAttemptsCache = new ConcurrentHashMap<>();
    // Đếm thứ tự khách gia nhập theo bàn để gán tên ngắn gọn ("Khách 2", "Khách 3"...) khi khách không nhập tên
    private final Map<UUID, java.util.concurrent.atomic.AtomicInteger> memberSequenceByTable = new ConcurrentHashMap<>();

    private static final int MAX_FAILED_ATTEMPTS = 3;
    private static final long LOCKOUT_DURATION_MS = 30_000L; // 30s lockout

    /**
     * Lấy trạng thái phiên bàn:
     * - Nếu chưa có session -> Tự động sinh session mới, người gọi là Host (kèm PIN 4 số).
     * - Nếu đã có session và deviceId trùng host -> Trả về isHost = true (kèm PIN 4 số).
     * - Nếu đã có session và deviceId khác -> Trả về isHost = false, requiresPin = true (giấu PIN).
     */
    @Transactional
    public TableSessionDtos.TableSessionStatusResponse getSessionStatus(UUID tableId, String deviceId, String tableToken) {
        TableEntity table = verifyTable(tableId, tableToken);

        Optional<TableSessionEntity> activeSessionOpt = tableSessionRepository.findByTableIdAndIsActiveTrue(tableId);

        if (activeSessionOpt.isEmpty()) {
            // Khởi tạo phiên bàn mới cho Host
            String newPin = String.format("%04d", secureRandom.nextInt(10000));
            Instant now = Instant.now();

            TableSessionEntity session = TableSessionEntity.builder()
                    .tableId(tableId)
                    .sessionPin(newPin)
                    .hostDeviceId(deviceId)
                    .isActive(true)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();

            tableSessionRepository.save(session);
            log.info("Khởi tạo phiên bàn mới thành công: Table={}, HostDevice={}, PIN={}", table.getTableNumber(), deviceId, newPin);

            return new TableSessionDtos.TableSessionStatusResponse(
                    tableId,
                    table.getTableNumber(),
                    table.getStatus(),
                    true,
                    true,
                    newPin,
                    false
            );
        }

        TableSessionEntity session = activeSessionOpt.get();
        boolean isHost = deviceId != null && deviceId.equals(session.getHostDeviceId());
        String resolvedDeviceId = deviceId != null ? deviceId.trim() : "anonymous";
        long lockoutSecondsLeft = isHost ? 0L : getLockoutSecondsLeft(tableId + ":" + resolvedDeviceId);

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
     * Khách thứ 2 trở đi nhập mã PIN 4 số để gia nhập phiên bàn:
     * - Rate-limiting: Nhập sai > 3 lần bị khóa 30s.
     * - Nhập đúng -> Cấp sessionToken cho khách.
     */
    @Transactional(readOnly = true)
    public TableSessionDtos.JoinTableSessionResponse joinSession(
            UUID tableId,
            TableSessionDtos.JoinTableSessionRequest request,
            String tableToken) {

        TableEntity table = verifyTable(tableId, tableToken);
        String deviceId = request.deviceId() != null ? request.deviceId().trim() : "anonymous";
        String rateLimitKey = tableId + ":" + deviceId;

        // 1. Kiểm tra Rate-limiting chống brute-force
        checkPinRateLimit(rateLimitKey);

        // 2. Kiểm tra phiên hoạt động của bàn
        TableSessionEntity session = tableSessionRepository.findByTableIdAndIsActiveTrue(tableId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Bàn này hiện chưa có phiên hoạt động nào. Vui lòng quét lại mã QR bàn."));

        // 3. Đối chiếu PIN 4 số
        if (!session.getSessionPin().equals(request.pin().trim())) {
            recordFailedAttempt(rateLimitKey);
            long[] attemptData = pinAttemptsCache.get(rateLimitKey);
            int failedCount = attemptData != null ? (int) attemptData[0] : 1;
            int remaining = Math.max(0, MAX_FAILED_ATTEMPTS - failedCount);

            if (remaining == 0) {
                throw new ResponseStatusException(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "Bạn đã nhập sai mã PIN 3 lần liên tiếp. Vui lòng thử lại sau 30 giây.");
            }
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Mã PIN không chính xác. Bạn còn " + remaining + " lần thử.");
        }

        // 4. Nhập đúng -> Xóa bộ đếm lỗi, gán tên hiển thị (hoặc "Khách 2", "Khách 3"...) và trả về thành công
        pinAttemptsCache.remove(rateLimitKey);
        String rawName = request.customerName() != null ? request.customerName().trim() : "";
        String assignedName;
        if (!rawName.isEmpty()) {
            assignedName = rawName;
        } else {
            int memberNo = memberSequenceByTable
                    .computeIfAbsent(tableId, k -> new java.util.concurrent.atomic.AtomicInteger(1))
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
     * Đóng phiên bàn khi thanh toán hoàn tất hoặc bàn chuyển sang VACANT:
     * - Vô hiệu hóa active session.
     * - Đổi mới qr_code_token của bàn để hủy liên kết các mã QR cũ.
     */
    @Transactional
    public void closeSessionAndRotateQr(UUID tableId) {
        TableEntity table = tableRepository.findById(tableId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bàn không tồn tại"));

        tableSessionRepository.findByTableIdAndIsActiveTrue(tableId).ifPresent(session -> {
            session.setIsActive(false);
            session.setClosedAt(Instant.now());
            session.setUpdatedAt(Instant.now());
            tableSessionRepository.save(session);
            log.info("Đã đóng phiên bàn Table={}", table.getTableNumber());
        });

        // Xoay mã QR mới & reset bộ đếm khách của phiên cũ
        memberSequenceByTable.remove(tableId);
        String newQrToken = UUID.randomUUID().toString();
        table.setQrCodeToken(newQrToken);
        table.setUpdatedAt(Instant.now());
        tableRepository.save(table);
        log.info("Đã làm mới mã QR token cho Table={}", table.getTableNumber());
    }

    private long getLockoutSecondsLeft(String rateLimitKey) {
        long[] attemptData = pinAttemptsCache.get(rateLimitKey);
        if (attemptData == null) {
            return 0L;
        }
        int count = (int) attemptData[0];
        long lastFailedAt = attemptData[1];
        long now = System.currentTimeMillis();

        if (count >= MAX_FAILED_ATTEMPTS) {
            long elapsed = now - lastFailedAt;
            if (elapsed < LOCKOUT_DURATION_MS) {
                return (LOCKOUT_DURATION_MS - elapsed + 999) / 1000;
            }
            pinAttemptsCache.remove(rateLimitKey);
        }
        return 0L;
    }

    private void checkPinRateLimit(String rateLimitKey) {
        long secondsLeft = getLockoutSecondsLeft(rateLimitKey);
        if (secondsLeft > 0) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Bạn đã nhập sai mã PIN quá 3 lần. Vui lòng thử lại sau " + secondsLeft + " giây.");
        }
    }

    private void recordFailedAttempt(String deviceId) {
        long now = System.currentTimeMillis();
        pinAttemptsCache.compute(deviceId, (k, v) -> {
            if (v == null) {
                return new long[]{1, now};
            }
            int currentCount = (int) v[0];
            return new long[]{currentCount + 1, now};
        });
    }

    private TableEntity verifyTable(UUID tableId, String tableToken) {
        if (tableToken == null || tableToken.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Yêu cầu mã QR bàn hợp lệ (X-Table-Token) để truy cập phiên bàn");
        }

        TableEntity table = tableRepository.findById(tableId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bàn không tồn tại"));

        if (table.getQrCodeToken() == null || !table.getQrCodeToken().equals(tableToken.trim())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Mã QR bàn không khớp với bàn này");
        }
        return table;
    }
}
