package com.restaurantos.controller;

import com.restaurantos.service.SepayWebhookService;
import com.restaurantos.service.SepayWebhookService.SepayWebhookPayload;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/**
 * Webhook nhận thông báo biến động số dư từ SePay (https://sepay.vn).
 * Xác thực bằng header: Authorization: Apikey <SEPAY_WEBHOOK_API_KEY>
 */
@RestController
@RequestMapping("/api/v1/webhooks")
@RequiredArgsConstructor
@Slf4j
public class SepayWebhookController {

    private final SepayWebhookService sepayWebhookService;

    @Value("${sepay.webhook-api-key:}")
    private String configuredApiKey;

    @PostMapping("/sepay")
    public ResponseEntity<Map<String, Object>> handleSepayWebhook(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestBody(required = false) SepayWebhookPayload payload
    ) {
        String expectedKey = configuredApiKey != null ? configuredApiKey.trim() : "";
        if (expectedKey.isEmpty()) {
            log.warn("[SePay] Webhook bị từ chối vì chưa cấu hình SEPAY_WEBHOOK_API_KEY.");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("success", false, "message", "SEPAY_WEBHOOK_API_KEY is not configured"));
        }

        String providedKey = extractApiKey(authorizationHeader);
        if (providedKey == null || !MessageDigest.isEqual(
                expectedKey.getBytes(StandardCharsets.UTF_8),
                providedKey.getBytes(StandardCharsets.UTF_8)
        )) {
            log.warn("[SePay] Webhook sai API Key.");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("success", false, "message", "Invalid SePay API Key"));
        }

        Map<String, Object> result = sepayWebhookService.processWebhook(payload);
        return ResponseEntity.ok(result);
    }

    private String extractApiKey(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String trimmed = header.trim();
        if (trimmed.regionMatches(true, 0, "Apikey ", 0, 7)) {
            return trimmed.substring(7).trim();
        }
        if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return trimmed.substring(7).trim();
        }
        return null;
    }
}
