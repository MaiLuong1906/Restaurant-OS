package com.restaurantos.security;

import com.restaurantos.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Simple fixed-window rate limit for the public email manage-link
 * endpoints (/reservations/manage/**). The manage token is a bearer
 * credential in the URL, so guessing/scanning attempts from one address
 * must be throttled. In-memory only: enough for the single-instance
 * deployment; a shared store would be needed behind multiple replicas.
 */
@Component
public class ManageLinkRateLimiter {

    static final int MAX_READS_PER_WINDOW = 60;
    static final int MAX_WRITES_PER_WINDOW = 20;
    static final Duration WINDOW = Duration.ofMinutes(1);
    private static final int MAX_TRACKED_KEYS = 10_000;

    private record Window(Instant startedAt, int count) {}

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    /** Throws 429 when the caller exceeds the per-minute budget. */
    public void check(String clientKey, boolean write) {
        String key = (write ? "w:" : "r:") + (clientKey == null || clientKey.isBlank() ? "unknown" : clientKey);
        int limit = write ? MAX_WRITES_PER_WINDOW : MAX_READS_PER_WINDOW;
        Instant now = Instant.now();
        if (windows.size() > MAX_TRACKED_KEYS) {
            windows.entrySet().removeIf(e -> e.getValue().startedAt().plus(WINDOW).isBefore(now));
        }
        Window updated = windows.compute(key, (k, current) -> {
            if (current == null || !current.startedAt().plus(WINDOW).isAfter(now)) {
                return new Window(now, 1);
            }
            return new Window(current.startedAt(), current.count() + 1);
        });
        if (updated.count() > limit) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "MANAGE_LINK_RATE_LIMITED",
                    "Quý khách thao tác quá nhanh, vui lòng thử lại sau ít phút hoặc gọi hotline nhà hàng");
        }
    }
}
