package com.restaurantos.service;

import com.restaurantos.dto.BillingDtos.PosVietQrPreviewResponse;
import com.restaurantos.dto.BillingDtos.SettleOrderResponse;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Xử lý webhook biến động số dư từ SePay để tự động chốt đơn VietQR
 * và phát sự kiện realtime ORDER_PAID về màn hình khách hàng.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SepayWebhookService {

    // Khớp cả "ORD-1797354750587" lẫn trường hợp ngân hàng bỏ dấu gạch ngang ("ORD1797354750587" hoặc "ORD 1797354750587")
    private static final Pattern ORDER_CODE_PATTERN =
            Pattern.compile("\\bORD[-\\s]?([A-Z0-9]{4,32})\\b", Pattern.CASE_INSENSITIVE);

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final BillingService billingService;

    public record SepayWebhookPayload(
            Long id,
            String gateway,
            String transactionDate,
            String accountNumber,
            String code,
            String content,
            String transferType,
            Long transferAmount,
            Long accumulated,
            String subAccount,
            String referenceCode,
            String description
    ) {}

    public Map<String, Object> processWebhook(SepayWebhookPayload payload) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);

        if (payload == null) {
            result.put("status", "IGNORED_EMPTY_PAYLOAD");
            return result;
        }

        if (!"in".equalsIgnoreCase(payload.transferType())) {
            log.info("[SePay] Bỏ qua giao dịch không phải tiền vào: id={}, type={}", payload.id(), payload.transferType());
            result.put("status", "IGNORED_NON_INCOMING");
            return result;
        }

        long transferAmount = payload.transferAmount() != null ? payload.transferAmount() : 0L;
        if (transferAmount <= 0L) {
            result.put("status", "IGNORED_NON_POSITIVE_AMOUNT");
            return result;
        }

        String rawText = buildSearchableText(payload);
        Optional<OrderEntity> orderOpt = findOrderFromTransferText(rawText);
        if (orderOpt.isEmpty()) {
            log.info("[SePay] Không tìm thấy mã đơn phù hợp trong nội dung chuyển khoản: id={}, content='{}'",
                    payload.id(), payload.content());
            result.put("status", "IGNORED_ORDER_NOT_FOUND");
            return result;
        }

        OrderEntity order = orderOpt.get();
        String orderStatus = order.getStatus() != null ? order.getStatus().trim().toUpperCase(Locale.ROOT) : "";
        if ("COMPLETED".equals(orderStatus) || "PAID".equals(orderStatus)) {
            log.info("[SePay] Đơn {} đã thanh toán trước đó, bỏ qua giao dịch id={}", order.getOrderCode(), payload.id());
            result.put("status", "ALREADY_PAID");
            result.put("orderId", order.getId());
            result.put("orderCode", order.getOrderCode());
            return result;
        }
        if ("CANCELLED".equals(orderStatus)) {
            log.warn("[SePay] Đơn {} đã bị hủy nhưng vẫn nhận chuyển khoản {} VND (id={})",
                    order.getOrderCode(), transferAmount, payload.id());
            result.put("status", "IGNORED_ORDER_CANCELLED");
            result.put("orderId", order.getId());
            return result;
        }

        PosVietQrPreviewResponse preview = billingService.getPosVietQrPreview(order.getId(), 0L);
        long requiredAmount = preview.finalAmount();
        if (transferAmount < requiredAmount) {
            log.warn("[SePay] Chuyển khoản thiếu tiền cho đơn {}: nhận {} VND < cần {} VND (id={})",
                    order.getOrderCode(), transferAmount, requiredAmount, payload.id());
            result.put("status", "IGNORED_UNDERPAID");
            result.put("orderId", order.getId());
            result.put("orderCode", order.getOrderCode());
            result.put("requiredAmount", requiredAmount);
            result.put("receivedAmount", transferAmount);
            return result;
        }

        UUID systemCashierId = resolveSystemCashierId();
        String txRef = (payload.referenceCode() != null && !payload.referenceCode().isBlank())
                ? payload.referenceCode().trim()
                : (payload.id() != null ? "SEPAY-" + payload.id() : "SEPAY-" + System.currentTimeMillis());
        String idempotencyKey = buildIdempotencyKey(payload, order.getId());

        SettleOrderResponse settled = billingService.settleOrderFromBankWebhook(
                order.getId(),
                systemCashierId,
                idempotencyKey,
                txRef
        );

        log.info("[SePay] Đã tự động chốt thanh toán VietQR cho đơn {} ({} VND, billCode={}, sepayId={})",
                order.getOrderCode(), transferAmount, settled.billCode(), payload.id());

        result.put("status", "SETTLED");
        result.put("orderId", order.getId());
        result.put("orderCode", order.getOrderCode());
        result.put("billId", settled.billId());
        result.put("billCode", settled.billCode());
        result.put("amount", transferAmount);
        return result;
    }

    private String buildSearchableText(SepayWebhookPayload payload) {
        StringBuilder sb = new StringBuilder();
        if (payload.code() != null) sb.append(payload.code()).append(' ');
        if (payload.content() != null) sb.append(payload.content()).append(' ');
        if (payload.description() != null) sb.append(payload.description());
        return sb.toString();
    }

    private Optional<OrderEntity> findOrderFromTransferText(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = ORDER_CODE_PATTERN.matcher(text.toUpperCase(Locale.ROOT));
        while (matcher.find()) {
            String suffix = matcher.group(1);
            String withHyphen = "ORD-" + suffix;
            Optional<OrderEntity> exact = orderRepository.findByOrderCodeIgnoreCase(withHyphen);
            if (exact.isPresent()) {
                return exact;
            }
            String withoutHyphen = "ORD" + suffix;
            Optional<OrderEntity> compact = orderRepository.findByOrderCodeIgnoreCase(withoutHyphen);
            if (compact.isPresent()) {
                return compact;
            }
        }
        return Optional.empty();
    }

    private UUID resolveSystemCashierId() {
        return userRepository.findByUsernameAndDeletedAtIsNull("owner")
                .or(() -> userRepository.findByUsernameAndDeletedAtIsNull("manager"))
                .or(() -> userRepository.findAllByDeletedAtIsNullOrderByCreatedAtDesc().stream().findFirst())
                .map(UserEntity::getId)
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy tài khoản hệ thống để ghi nhận hóa đơn SePay."));
    }

    private String buildIdempotencyKey(SepayWebhookPayload payload, UUID orderId) {
        String raw = payload.id() != null
                ? "sepay-" + payload.id()
                : (payload.referenceCode() != null && !payload.referenceCode().isBlank()
                        ? "sepay-ref-" + payload.referenceCode().trim()
                        : "sepay-order-" + orderId);
        return raw.length() <= 100 ? raw : raw.substring(0, 100);
    }
}
