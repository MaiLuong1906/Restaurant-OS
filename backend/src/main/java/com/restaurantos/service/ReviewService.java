package com.restaurantos.service;

import com.restaurantos.dto.ReviewDtos.CreateReviewRequest;
import com.restaurantos.dto.ReviewDtos.PublicReviewItemDto;
import com.restaurantos.dto.ReviewDtos.PublicReviewsSummaryResponse;
import com.restaurantos.dto.ReviewDtos.ReviewResponse;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.ReviewEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.repository.BillRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.ReviewRepository;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.security.CustomerTableAuthService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Nghiệp vụ Đánh giá thực khách & Cảnh báo tiêu cực (UC06 - Slice 4):
 * - Xác thực X-Table-Token khớp restaurant_tables.qr_code_token của đơn hàng (vì qr_code_token giữ ổn định sau khi đóng session).
 * - Chỉ cho phép gửi đánh giá khi orders.status = 'PAID' và nằm trong cửa sổ <= 2 giờ kể từ bills.paid_at.
 * - Idempotent theo idempotencyKey; chặn trùng 1 đơn = 1 đánh giá (409 Conflict).
 * - Đánh giá <= 2 sao hoặc chứa từ khóa nghiêm trọng (đã bỏ dấu tiếng Việt) -> sentiment_label = 'NEGATIVE'
 *   và bắn Red Alert STOMP tới /topic/manager/alerts & /topic/waiter/alerts sau commit.
 */
@Service
@Slf4j
public class ReviewService {

    public static final String MANAGER_ALERTS_TOPIC = "/topic/manager/alerts";
    public static final Duration REVIEW_WINDOW = Duration.ofHours(2);

    // M4: Chỉ dùng các cụm từ dài rõ nghĩa, tuyệt đối bỏ từ đơn dễ va chạm ngữ nghĩa sau bỏ dấu (như "sau", "gian", "ruoi")
    private static final List<String> CRITICAL_KEYWORDS_ASCII = List.of(
            "di vat",
            "con sau",
            "co sau",
            "con gian",
            "gian lan",
            "co toc",
            "thit song",
            "do song",
            "oi thiu",
            "mui hoi",
            "ngo doc",
            "dau bung",
            "thai do te",
            "mat day",
            "tho lo",
            "con ruoi",
            "co ruoi",
            "khong chin",
            "qua te",
            "rat te",
            "cuc te",
            "te hai"
    );

    private final ReviewRepository reviewRepository;
    private final OrderRepository orderRepository;
    private final BillRepository billRepository;
    private final TableRepository tableRepository;
    private final CustomerTableAuthService customerTableAuthService;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    private final Clock clock;

    @Autowired
    public ReviewService(
            ReviewRepository reviewRepository,
            OrderRepository orderRepository,
            BillRepository billRepository,
            TableRepository tableRepository,
            CustomerTableAuthService customerTableAuthService,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider
    ) {
        this(
                reviewRepository,
                orderRepository,
                billRepository,
                tableRepository,
                customerTableAuthService,
                messagingTemplateProvider,
                Clock.systemUTC()
        );
    }

    ReviewService(
            ReviewRepository reviewRepository,
            OrderRepository orderRepository,
            BillRepository billRepository,
            TableRepository tableRepository,
            CustomerTableAuthService customerTableAuthService,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            Clock clock
    ) {
        this.reviewRepository = reviewRepository;
        this.orderRepository = orderRepository;
        this.billRepository = billRepository;
        this.tableRepository = tableRepository;
        this.customerTableAuthService = customerTableAuthService;
        this.messagingTemplateProvider = messagingTemplateProvider;
        this.clock = clock;
    }

    @Transactional
    public ReviewResponse createReview(
            String tableToken,
            String headerIdempotencyKey,
            CreateReviewRequest request
    ) {
        if (request == null) {
            throw BusinessException.badRequest("INVALID_REVIEW_REQUEST", "Thiếu dữ liệu đánh giá.");
        }

        UUID orderId = parseUuid(request.orderId(), "orderId");
        String normalizedKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());

        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng: " + orderId));

        // 1. Xác thực X-Table-Token khớp với bàn của đơn hàng
        customerTableAuthService.verifyCanViewOrder(order.getTableId(), tableToken, null);

        // 2. Idempotency replay: cùng idempotencyKey trả lại review đã lưu (200 OK), không phát trùng STOMP
        Optional<ReviewEntity> existingByKey = reviewRepository.findByIdempotencyKey(normalizedKey);
        if (existingByKey.isPresent()) {
            ReviewEntity existing = existingByKey.get();
            if (!orderId.equals(existing.getOrderId())) {
                throw BusinessException.conflict(
                        "IDEMPOTENCY_KEY_REUSED",
                        "Idempotency key này đã được sử dụng cho một đơn hàng khác."
                );
            }
            return toReviewResponse(existing, "NEGATIVE".equalsIgnoreCase(existing.getSentimentLabel()),
                    "Cảm ơn quý khách đã gửi đánh giá.");
        }

        // 3. Bắt buộc đơn hàng đã hoàn tất thanh toán (orders.status = 'COMPLETED' theo chk_orders_status V3)
        if (!"COMPLETED".equalsIgnoreCase(order.getStatus()) && !"PAID".equalsIgnoreCase(order.getStatus())) {
            throw BusinessException.conflict(
                    "ORDER_NOT_PAID",
                    "Chỉ có thể gửi đánh giá sau khi đơn hàng đã hoàn tất thanh toán."
            );
        }

        // 4. Kiểm tra cửa sổ thời gian <= 2 giờ tính từ bills.paid_at (fallback order.updatedAt)
        Instant now = Instant.now(clock);
        Instant paidAt = billRepository.findTopByOrderIdAndStatusOrderByPaidAtDesc(orderId, "PAID")
                .map(BillEntity::getPaidAt)
                .orElse(order.getUpdatedAt());
        if (paidAt != null && now.isAfter(paidAt.plus(REVIEW_WINDOW))) {
            throw BusinessException.conflict(
                    "REVIEW_WINDOW_EXPIRED",
                    "Đã quá thời hạn 2 giờ kể từ khi thanh toán để gửi đánh giá cho đơn hàng này."
            );
        }

        // 5. Chặn trùng 1 đơn hàng = 1 đánh giá (409 Conflict)
        if (reviewRepository.findByOrderId(orderId).isPresent()) {
            throw BusinessException.conflict(
                    "ORDER_ALREADY_REVIEWED",
                    "Đơn hàng này đã được đánh giá trước đó."
            );
        }

        String normalizedComment = trimToNull(request.comment());
        String normalizedName = trimToNull(request.customerName());
        String normalizedPhone = trimToNull(request.customerPhone());

        boolean hasCriticalKeyword = containsCriticalKeyword(normalizedComment);
        boolean isNegative = request.ratingStars() <= 2 || hasCriticalKeyword;
        String sentimentLabel = isNegative
                ? "NEGATIVE"
                : (request.ratingStars() >= 4 ? "POSITIVE" : "NEUTRAL");

        ReviewEntity entity = ReviewEntity.builder()
                .id(UUID.randomUUID())
                .orderId(orderId)
                .ratingStars(request.ratingStars())
                .foodQualityScore(request.foodQualityScore())
                .serviceScore(request.serviceScore())
                .comment(normalizedComment)
                .customerName(normalizedName)
                .customerPhone(normalizedPhone)
                .sentimentLabel(sentimentLabel)
                .idempotencyKey(normalizedKey)
                .createdAt(now)
                .build();

        ReviewEntity saved;
        try {
            saved = reviewRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException ex) {
            log.warn("Xung đột ràng buộc duy nhất khi lưu đánh giá đơn {}: {}", orderId, ex.getMessage());
            throw BusinessException.conflict(
                    "ORDER_ALREADY_REVIEWED",
                    "Đơn hàng này đã được đánh giá trước đó."
            );
        }

        if (isNegative) {
            TableEntity table = tableRepository.findById(order.getTableId()).orElse(null);
            String tableNumber = table != null && table.getTableNumber() != null ? table.getTableNumber() : "Bàn";
            String orderCode = order.getOrderCode() != null ? order.getOrderCode() : order.getId().toString();

            Map<String, Object> alertPayload = new LinkedHashMap<>();
            alertPayload.put("action", "NEGATIVE_REVIEW_ALERT");
            alertPayload.put("type", "NEGATIVE_REVIEW_ALERT");
            alertPayload.put("severity", "CRITICAL");
            alertPayload.put("reviewId", saved.getId().toString());
            alertPayload.put("orderId", orderId.toString());
            alertPayload.put("orderCode", orderCode);
            alertPayload.put("tableId", order.getTableId().toString());
            alertPayload.put("tableNumber", tableNumber);
            alertPayload.put("ratingStars", saved.getRatingStars());
            alertPayload.put("sentimentLabel", "NEGATIVE");
            alertPayload.put("comment", normalizedComment != null ? normalizedComment : "");
            alertPayload.put("message", "Cảnh báo đỏ: " + tableNumber + " (" + orderCode + ") đánh giá "
                    + saved.getRatingStars() + " sao"
                    + (normalizedComment != null ? " — " + normalizedComment : ""));
            alertPayload.put("timestamp", now.toString());

            publishRealtimeEventAfterCommit(MANAGER_ALERTS_TOPIC, alertPayload);
            publishRealtimeEventAfterCommit(CustomerSupportService.WAITER_ALERTS_TOPIC, alertPayload);
        }

        return toReviewResponse(saved, isNegative, "Cảm ơn quý khách đã đóng góp đánh giá!");
    }

    @Transactional(readOnly = true)
    public PublicReviewsSummaryResponse getPublicReviews() {
        long total = reviewRepository.count();
        Double rawAvg = total > 0 ? reviewRepository.findAverageRatingStars() : 0.0;
        double averageRating = rawAvg != null ? Math.round(rawAvg * 10.0) / 10.0 : 0.0;

        List<PublicReviewItemDto> items = reviewRepository.findTop20ByOrderByCreatedAtDesc().stream()
                .map(r -> new PublicReviewItemDto(
                        r.getId(),
                        r.getRatingStars(),
                        r.getFoodQualityScore(),
                        r.getServiceScore(),
                        r.getComment(),
                        (r.getCustomerName() != null && !r.getCustomerName().isBlank())
                                ? r.getCustomerName().trim()
                                : "Thực khách Phố Cổ",
                        r.getSentimentLabel(),
                        r.getManagerResponse(),
                        r.getCreatedAt()
                ))
                .toList();

        return new PublicReviewsSummaryResponse(averageRating, total, items);
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    boolean containsCriticalKeyword(String comment) {
        if (comment == null || comment.isBlank()) {
            return false;
        }
        String normalized = normalizeVietnameseAscii(comment);
        for (String keyword : CRITICAL_KEYWORDS_ASCII) {
            if (normalized.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private String normalizeVietnameseAscii(String input) {
        return Normalizer.normalize(input, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .trim();
    }

    private ReviewResponse toReviewResponse(ReviewEntity entity, boolean alertTriggered, String message) {
        return new ReviewResponse(
                entity.getId(),
                entity.getOrderId(),
                entity.getRatingStars(),
                entity.getFoodQualityScore(),
                entity.getServiceScore(),
                entity.getComment(),
                entity.getCustomerName(),
                entity.getSentimentLabel(),
                alertTriggered,
                entity.getCreatedAt(),
                message
        );
    }

    private String resolveIdempotencyKey(String headerKey, String bodyKey) {
        String h = headerKey != null && !headerKey.isBlank() ? headerKey.trim() : null;
        String b = bodyKey != null && !bodyKey.isBlank() ? bodyKey.trim() : null;
        if (h == null && b == null) {
            throw BusinessException.badRequest(
                    "MISSING_IDEMPOTENCY_KEY",
                    "Bắt buộc cung cấp UUID idempotencyKey khi gửi đánh giá."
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

    private UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " không phải UUID hợp lệ: " + value);
        }
    }

    private String trimToNull(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : null;
    }

    private void publishRealtimeEventAfterCommit(String topic, Object payload) {
        SimpMessagingTemplate template = messagingTemplateProvider != null
                ? messagingTemplateProvider.getIfAvailable()
                : null;
        if (template == null) {
            return;
        }
        Runnable sendAction = () -> {
            try {
                template.convertAndSend(topic, payload);
            } catch (Exception ex) {
                log.warn("Không thể gửi STOMP NEGATIVE_REVIEW_ALERT tới {}: {}", topic, ex.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendAction.run();
                }
            });
        } else {
            sendAction.run();
        }
    }
}
