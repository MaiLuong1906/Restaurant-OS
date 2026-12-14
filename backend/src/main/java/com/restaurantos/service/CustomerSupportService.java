package com.restaurantos.service;

import com.restaurantos.dto.CustomerSupportDtos.CallStaffRequest;
import com.restaurantos.dto.CustomerSupportDtos.CallStaffResponse;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.security.CustomerTableAuthService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Xử lý yêu cầu gọi nhân viên hỗ trợ tại bàn của khách hàng (Slice 2):
 * - Xác thực X-Table-Token khớp bàn.
 * - Lưu trữ In-Memory (single-instance) cho Cooldown 60s/bàn và Idempotency TTL 5 phút,
 *   tự động dọn bản ghi hết hạn để tránh rò rỉ bộ nhớ.
 * - Replay cùng idempotencyKey trong TTL 5 phút trả lại 200 OK (không trả 429, không phát trùng STOMP).
 * - Gửi mới khi bàn còn trong 60s cooldown trả 429 Too Many Requests kèm Retry-After & cooldownSecondsLeft.
 * - Phát STOMP CUSTOMER_CALL_STAFF tới /topic/waiter/alerts.
 */
@Service
@Slf4j
public class CustomerSupportService {

    public static final String WAITER_ALERTS_TOPIC = "/topic/waiter/alerts";
    public static final long COOLDOWN_SECONDS = 60L;
    public static final Duration IDEMPOTENCY_TTL = Duration.ofMinutes(5);

    private record IdempotencyRecord(
            UUID tableId,
            CallStaffResponse response,
            Instant cooldownUntil,
            Instant expiresAt
    ) {}

    private final TableRepository tableRepository;
    private final CustomerTableAuthService customerTableAuthService;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    private final Clock clock;

    private static final int LOCK_STRIPES = 64;

    private final ConcurrentHashMap<String, IdempotencyRecord> idempotencyStore = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Instant> cooldownByTable = new ConcurrentHashMap<>();
    private final Object[] stripedLocks = createLockStripes();

    private static Object[] createLockStripes() {
        Object[] locks = new Object[LOCK_STRIPES];
        for (int i = 0; i < LOCK_STRIPES; i++) {
            locks[i] = new Object();
        }
        return locks;
    }

    @Autowired
    public CustomerSupportService(
            TableRepository tableRepository,
            CustomerTableAuthService customerTableAuthService,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider
    ) {
        this(tableRepository, customerTableAuthService, messagingTemplateProvider, Clock.systemUTC());
    }

    CustomerSupportService(
            TableRepository tableRepository,
            CustomerTableAuthService customerTableAuthService,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            Clock clock
    ) {
        this.tableRepository = tableRepository;
        this.customerTableAuthService = customerTableAuthService;
        this.messagingTemplateProvider = messagingTemplateProvider;
        this.clock = clock;
    }

    public CallStaffResponse callStaff(
            UUID tableId,
            String tableToken,
            String headerIdempotencyKey,
            CallStaffRequest request
    ) {
        // 1. Xác thực X-Table-Token khớp với bàn (ném 401/403/404 chuẩn dự án)
        customerTableAuthService.verifyCanViewOrder(tableId, tableToken, null);

        TableEntity table = tableRepository.findById(tableId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bàn không tồn tại"));

        // Chỉ cho gọi nhân viên khi bàn đã được mở (chặn spam chuông từ ảnh QR bàn trống / đang dọn / đã đặt trước)
        customerTableAuthService.verifyTableOpenForAssistance(table);

        // 2. Chuẩn hóa & kiểm tra bắt buộc idempotencyKey (từ header X-Idempotency-Key hoặc body)
        String normalizedKey = resolveIdempotencyKey(headerIdempotencyKey, request != null ? request.idempotencyKey() : null);

        Instant now = Instant.now(clock);
        evictExpiredEntries(now);

        // 3. Kiểm tra replay idempotencyKey trước khi xét khóa bàn (chống dùng chéo key sang bàn khác)
        IdempotencyRecord existingGlobal = idempotencyStore.get(normalizedKey);
        if (existingGlobal != null && !now.isAfter(existingGlobal.expiresAt())) {
            if (!tableId.equals(existingGlobal.tableId())) {
                throw BusinessException.conflict(
                        "IDEMPOTENCY_KEY_REUSED",
                        "Idempotency key này đã được sử dụng cho một bàn khác."
                );
            }
            return toReplayedResponse(existingGlobal, now);
        }

        List<String> normalizedTags = normalizeTags(request != null ? request.tags() : null);
        String normalizedNote = normalizeNote(request != null ? request.note() : null);
        String tableNumber = table.getTableNumber() != null ? table.getTableNumber() : "Bàn";
        String summary = buildSummary(normalizedTags, normalizedNote, tableNumber);

        CallStaffResponse createdResponse;
        Object tableLock = stripedLocks[Math.floorMod(tableId.hashCode(), LOCK_STRIPES)];
        synchronized (tableLock) {
            Instant lockNow = Instant.now(clock);

            // Kiểm tra lại idempotency sau khi giữ khóa bàn (chống race khi bấm đúp 2 request song song)
            IdempotencyRecord existingAfterLock = idempotencyStore.get(normalizedKey);
            if (existingAfterLock != null && !lockNow.isAfter(existingAfterLock.expiresAt())) {
                if (!tableId.equals(existingAfterLock.tableId())) {
                    throw BusinessException.conflict(
                            "IDEMPOTENCY_KEY_REUSED",
                            "Idempotency key này đã được sử dụng cho một bàn khác."
                    );
                }
                return toReplayedResponse(existingAfterLock, lockNow);
            }

            // 4. Kiểm tra cooldown 60s/bàn cho yêu cầu mới
            Instant cooldownUntil = cooldownByTable.get(tableId);
            if (cooldownUntil != null && lockNow.isBefore(cooldownUntil)) {
                long millisLeft = Duration.between(lockNow, cooldownUntil).toMillis();
                long cooldownSecondsLeft = Math.max(1L, (millisLeft + 999) / 1000);
                throw new BusinessException(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "CALL_STAFF_COOLDOWN",
                        "Nhân viên đã nhận yêu cầu của " + tableNumber + ". Vui lòng đợi " + cooldownSecondsLeft + " giây trước khi gửi lại.",
                        Map.of("cooldownSecondsLeft", cooldownSecondsLeft)
                );
            }

            Instant nextCooldownUntil = lockNow.plusSeconds(COOLDOWN_SECONDS);
            Instant recordExpiresAt = lockNow.plus(IDEMPOTENCY_TTL);

            createdResponse = new CallStaffResponse(
                    tableId,
                    tableNumber,
                    summary,
                    COOLDOWN_SECONDS,
                    lockNow,
                    "Đã gửi yêu cầu hỗ trợ tới nhân viên phục vụ."
            );

            cooldownByTable.put(tableId, nextCooldownUntil);
            idempotencyStore.put(
                    normalizedKey,
                    new IdempotencyRecord(tableId, createdResponse, nextCooldownUntil, recordExpiresAt)
            );
        }

        // 5. Broadcast STOMP tới /topic/waiter/alerts ngoài vùng khóa bàn
        publishWaiterAlert(tableId, tableNumber, normalizedTags, normalizedNote, summary, createdResponse.requestedAt());

        return createdResponse;
    }

    private CallStaffResponse toReplayedResponse(IdempotencyRecord record, Instant now) {
        long millisLeft = Duration.between(now, record.cooldownUntil()).toMillis();
        long remainingSeconds = millisLeft > 0 ? (millisLeft + 999) / 1000 : 0L;
        CallStaffResponse orig = record.response();
        return new CallStaffResponse(
                orig.tableId(),
                orig.tableNumber(),
                orig.summary(),
                remainingSeconds,
                orig.requestedAt(),
                orig.message()
        );
    }

    private String resolveIdempotencyKey(String headerKey, String bodyKey) {
        String h = headerKey != null && !headerKey.isBlank() ? headerKey.trim() : null;
        String b = bodyKey != null && !bodyKey.isBlank() ? bodyKey.trim() : null;

        if (h == null && b == null) {
            throw BusinessException.badRequest(
                    "MISSING_IDEMPOTENCY_KEY",
                    "Bắt buộc cung cấp idempotencyKey khi gửi yêu cầu gọi nhân viên."
            );
        }
        if (h != null && b != null && !h.equals(b)) {
            throw BusinessException.badRequest(
                    "IDEMPOTENCY_KEY_MISMATCH",
                    "X-Idempotency-Key trên header không khớp với idempotencyKey trong body."
            );
        }
        String resolved = h != null ? h : b;
        if (resolved.length() > 100) {
            throw BusinessException.badRequest(
                    "INVALID_IDEMPOTENCY_KEY",
                    "idempotencyKey không vượt quá 100 ký tự."
            );
        }
        return resolved;
    }

    private List<String> normalizeTags(List<String> rawTags) {
        if (rawTags == null || rawTags.isEmpty()) {
            return List.of();
        }
        List<String> cleaned = new ArrayList<>();
        for (String tag : rawTags) {
            if (tag != null && !tag.isBlank()) {
                cleaned.add(tag.trim());
            }
        }
        return cleaned;
    }

    private String normalizeNote(String rawNote) {
        if (rawNote == null || rawNote.isBlank()) {
            return null;
        }
        return rawNote.trim();
    }

    private String buildSummary(List<String> tags, String note, String tableNumber) {
        List<String> parts = new ArrayList<>(tags);
        if (note != null) {
            parts.add(note);
        }
        if (parts.isEmpty()) {
            return "Hỗ trợ trực tiếp tại " + tableNumber;
        }
        return String.join(", ", parts);
    }

    private void publishWaiterAlert(
            UUID tableId,
            String tableNumber,
            List<String> tags,
            String note,
            String summary,
            Instant timestamp
    ) {
        SimpMessagingTemplate template = messagingTemplateProvider != null
                ? messagingTemplateProvider.getIfAvailable()
                : null;
        if (template == null) {
            return;
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", "CUSTOMER_CALL_STAFF");
        payload.put("type", "CUSTOMER_CALL_STAFF");
        payload.put("tableId", tableId.toString());
        payload.put("tableNumber", tableNumber);
        payload.put("tags", tags);
        if (note != null) {
            payload.put("note", note);
        }
        payload.put("summary", summary);
        payload.put("message", "Bàn " + tableNumber + " gọi hỗ trợ: " + summary);
        payload.put("timestamp", timestamp.toString());

        try {
            template.convertAndSend(WAITER_ALERTS_TOPIC, payload);
        } catch (Exception ex) {
            log.warn("Không thể gửi STOMP CUSTOMER_CALL_STAFF tới {}: {}", WAITER_ALERTS_TOPIC, ex.getMessage());
        }
    }

    private void evictExpiredEntries(Instant now) {
        idempotencyStore.entrySet().removeIf(e -> now.isAfter(e.getValue().expiresAt()));
        cooldownByTable.entrySet().removeIf(e -> !now.isBefore(e.getValue()));
    }
}
