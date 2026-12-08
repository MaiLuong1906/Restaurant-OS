package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.dto.PurchaseOrderDtos;
import com.restaurantos.dto.admin.AdminAiHubDtos;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.ReviewEntity;
import com.restaurantos.entity.SupplierEntity;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.ReviewRepository;
import com.restaurantos.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ AI Hub cho Chủ quán:
 * - UC_OWN_10: Dự báo nhu cầu nguyên liệu 7 ngày từ BOM + hệ số thời tiết/cuối tuần & Tự động sinh đơn PO theo NCC.
 * - UC_OWN_11: Phân tích cảm xúc NLP tiếng Việt, trích xuất chủ đề & Trung tâm Cảnh báo đỏ (<= 2 sao / từ khóa nghiêm trọng).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminAiHubService {

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final List<String> SEVERE_KEYWORDS = List.of(
            "dị vật", "ngộ độc", "đau bụng", "xúc phạm", "thái độ tệ", "bẩn", "tóc", "sống", "ôi", "thiu", "côn trùng", "gián"
    );

    private final InventoryItemRepository inventoryItemRepository;
    private final SupplierRepository supplierRepository;
    private final DishRecipeRepository dishRecipeRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final PurchaseOrderService purchaseOrderService;
    private final ReviewRepository reviewRepository;
    private final ObjectMapper objectMapper;

    /**
     * UC_OWN_10: Dự báo nhu cầu nguyên liệu 7 ngày tới.
     */
    @Transactional(readOnly = true)
    public AdminAiHubDtos.DemandForecastResponse getDemandForecast(String factorParam) {
        String factor = factorParam != null ? factorParam.trim().toLowerCase(Locale.ROOT) : "normal";
        double multiplier = switch (factor) {
            case "weekend" -> 1.35;
            case "rain" -> 0.85;
            default -> 1.0;
        };

        Instant thirtyDaysAgo = LocalDate.now(RESTAURANT_ZONE).minusDays(30).atStartOfDay(RESTAURANT_ZONE).toInstant();
        List<OrderEntity> recentOrders = orderRepository
                .findByCreatedAtBetweenOrderByCreatedAtDesc(thirtyDaysAgo, Instant.now()).stream()
                .filter(o -> !"CANCELLED".equalsIgnoreCase(o.getStatus()))
                .toList();
        Set<UUID> orderIds = recentOrders.stream().map(OrderEntity::getId).collect(Collectors.toSet());
        List<OrderItemEntity> soldItems = orderIds.isEmpty()
                ? List.of()
                : orderItemRepository.findByOrderIdIn(orderIds).stream()
                        .filter(oi -> !"REJECTED".equalsIgnoreCase(oi.getStatus()))
                        .toList();

        Map<UUID, Integer> dishSold30d = new HashMap<>();
        for (OrderItemEntity oi : soldItems) {
            dishSold30d.merge(oi.getDishId(), oi.getQuantity() != null ? oi.getQuantity() : 0, Integer::sum);
        }

        // Quy đổi tiêu thụ 30 ngày của từng nguyên liệu qua công thức BOM
        Map<UUID, BigDecimal> itemUsed30d = new HashMap<>();
        for (DishRecipeEntity r : dishRecipeRepository.findAll()) {
            int sold = dishSold30d.getOrDefault(r.getDishId(), 0);
            if (sold <= 0) continue;
            BigDecimal qty = r.getQuantityRequired() != null ? r.getQuantityRequired() : BigDecimal.ZERO;
            BigDecimal waste = r.getWastageRate() != null ? r.getWastageRate() : BigDecimal.ZERO;
            BigDecimal perServing = qty.multiply(BigDecimal.ONE.add(waste.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP)));
            itemUsed30d.merge(r.getInventoryItemId(), perServing.multiply(BigDecimal.valueOf(sold)), BigDecimal::add);
        }

        List<InventoryItemEntity> allItems = inventoryItemRepository.findAll();
        List<SupplierEntity> activeSuppliers = supplierRepository.findAll();
        Map<UUID, SupplierEntity> supplierMap = activeSuppliers.stream()
                .collect(Collectors.toMap(SupplierEntity::getId, s -> s, (a, b) -> a));
        SupplierEntity fallbackSupplier = activeSuppliers.isEmpty() ? null : activeSuppliers.get(0);

        List<AdminAiHubDtos.IngredientForecastRow> rows = new ArrayList<>();
        for (InventoryItemEntity inv : allItems) {
            BigDecimal current = inv.getCurrentStock() != null ? inv.getCurrentStock() : BigDecimal.ZERO;
            BigDecimal minTh = inv.getMinimumThreshold() != null ? inv.getMinimumThreshold() : BigDecimal.ZERO;

            BigDecimal used30d = itemUsed30d.getOrDefault(inv.getId(), BigDecimal.ZERO);
            // Dự báo 7 ngày = (tiêu thụ 30 ngày / 30 * 7 * multiplier); nếu chưa có lịch sử dùng 1.5x ngưỡng an toàn
            BigDecimal projected7d = used30d.compareTo(BigDecimal.ZERO) > 0
                    ? used30d.multiply(BigDecimal.valueOf(7.0 * multiplier / 30.0)).setScale(3, RoundingMode.HALF_UP)
                    : minTh.multiply(BigDecimal.valueOf(1.5 * multiplier)).setScale(3, RoundingMode.HALF_UP);

            BigDecimal targetStock = projected7d.add(minTh);
            BigDecimal reorderQty = targetStock.subtract(current).max(BigDecimal.ZERO).setScale(3, RoundingMode.HALF_UP);
            long unitCost = inv.getCostPerUnit() != null ? inv.getCostPerUnit() : 0L;
            long estCost = reorderQty.multiply(BigDecimal.valueOf(unitCost)).setScale(0, RoundingMode.HALF_UP).longValue();

            String urgency;
            if (current.compareTo(minTh) <= 0) {
                urgency = "CRITICAL";
            } else if (reorderQty.compareTo(BigDecimal.ZERO) > 0) {
                urgency = "RECOMMENDED";
            } else {
                urgency = "SUFFICIENT";
            }

            SupplierEntity sup = inv.getPreferredSupplierId() != null
                    ? supplierMap.getOrDefault(inv.getPreferredSupplierId(), fallbackSupplier)
                    : fallbackSupplier;

            rows.add(new AdminAiHubDtos.IngredientForecastRow(
                    inv.getId(),
                    inv.getName(),
                    inv.getUnit(),
                    sup != null ? sup.getId() : null,
                    sup != null ? sup.getName() : "Chưa gán NCC",
                    current,
                    minTh,
                    projected7d,
                    reorderQty,
                    unitCost,
                    estCost,
                    urgency
            ));
        }

        rows.sort(Comparator.comparingLong(AdminAiHubDtos.IngredientForecastRow::estimatedReorderCostVnd).reversed());
        int needingReorder = (int) rows.stream().filter(r -> r.recommendedReorderQty().compareTo(BigDecimal.ZERO) > 0).count();
        long totalEstVnd = rows.stream().mapToLong(AdminAiHubDtos.IngredientForecastRow::estimatedReorderCostVnd).sum();

        return new AdminAiHubDtos.DemandForecastResponse(factor, multiplier, 7, needingReorder, totalEstVnd, rows);
    }

    /**
     * UC_OWN_10: Tự động gom nhóm theo Nhà cung cấp và tạo các đơn PO (DRAFT) thật trong bảng purchase_orders.
     */
    @Transactional
    public AdminAiHubDtos.AutoPoGenerationResponse generateAutoPurchaseOrders(String factorParam) {
        AdminAiHubDtos.DemandForecastResponse forecast = getDemandForecast(factorParam);

        Map<UUID, List<AdminAiHubDtos.IngredientForecastRow>> bySupplier = forecast.items().stream()
                .filter(r -> r.recommendedReorderQty().compareTo(BigDecimal.ZERO) > 0 && r.preferredSupplierId() != null)
                .collect(Collectors.groupingBy(AdminAiHubDtos.IngredientForecastRow::preferredSupplierId));

        if (bySupplier.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Tồn kho hiện tại đã đủ cho 7 ngày tới (hoặc chưa cấu hình nhà cung cấp ưu tiên cho nguyên liệu thiếu).");
        }

        List<AdminAiHubDtos.GeneratedPoSummary> createdPos = new ArrayList<>();
        long grandTotal = 0L;

        for (Map.Entry<UUID, List<AdminAiHubDtos.IngredientForecastRow>> entry : bySupplier.entrySet()) {
            UUID supplierId = entry.getKey();
            List<PurchaseOrderDtos.CreatePurchaseOrderItemRequest> poItems = entry.getValue().stream()
                    .map(r -> new PurchaseOrderDtos.CreatePurchaseOrderItemRequest(
                            r.inventoryItemId(),
                            r.recommendedReorderQty(),
                            r.unitCostVnd()
                    ))
                    .toList();

            PurchaseOrderDtos.PurchaseOrderResponse po = purchaseOrderService.createPurchaseOrder(
                    PurchaseOrderDtos.CreatePurchaseOrderRequest.builder()
                            .supplierId(supplierId)
                            .items(poItems)
                            .build()
            );
            long total = po.getTotalCost() != null ? po.getTotalCost() : 0L;
            grandTotal += total;
            createdPos.add(new AdminAiHubDtos.GeneratedPoSummary(
                    po.getId(), po.getPoCode(), po.getSupplierName(), poItems.size(), total));
        }

        return new AdminAiHubDtos.AutoPoGenerationResponse(createdPos.size(), grandTotal, createdPos);
    }

    /**
     * UC_OWN_11: Phân tích cảm xúc NLP tiếng Việt, trích xuất chủ đề & Trung tâm Cảnh báo đỏ.
     */
    @Transactional
    public AdminAiHubDtos.SentimentDashboardResponse getSentimentDashboard() {
        List<ReviewEntity> allReviews = reviewRepository.findAllByOrderByCreatedAtDesc();
        if (allReviews.isEmpty()) {
            return new AdminAiHubDtos.SentimentDashboardResponse(0, 0.0, 0, 0, 0, 0, Map.of(), List.of());
        }

        Map<String, Integer> topicCounts = new LinkedHashMap<>();
        List<AdminAiHubDtos.ReviewSentimentItem> items = new ArrayList<>();
        int pos = 0, neu = 0, neg = 0, unresolvedRed = 0;

        for (ReviewEntity r : allReviews) {
            String comment = r.getComment() != null ? r.getComment() : "";
            String sentiment = classifySentiment(r.getRatingStars(), comment);
            List<String> topics = extractTopics(comment);
            boolean redAlert = isSevereReview(r.getRatingStars(), comment);

            // Lưu đồng bộ kết quả phân tích NLP lên entity nếu chưa có
            boolean dirty = false;
            if (!sentiment.equals(r.getSentimentLabel())) {
                r.setSentimentLabel(sentiment);
                dirty = true;
            }
            if (!Boolean.valueOf(redAlert).equals(r.getIsRedAlert())) {
                r.setIsRedAlert(redAlert);
                dirty = true;
            }
            String topicsJson = toJson(topics);
            if (!topicsJson.equals(r.getAiTopicsJson())) {
                r.setAiTopicsJson(topicsJson);
                dirty = true;
            }
            if (dirty) {
                reviewRepository.save(r);
            }

            switch (sentiment) {
                case "POSITIVE" -> pos++;
                case "NEGATIVE" -> neg++;
                default -> neu++;
            }
            if (redAlert && r.getResolvedAt() == null) {
                unresolvedRed++;
            }
            for (String t : topics) {
                topicCounts.merge(t, 1, Integer::sum);
            }

            items.add(new AdminAiHubDtos.ReviewSentimentItem(
                    r.getId(),
                    r.getOrderId(),
                    r.getCustomerName() != null ? r.getCustomerName() : "Thực khách ẩn danh",
                    r.getCustomerPhone(),
                    r.getRatingStars(),
                    r.getFoodQualityScore(),
                    r.getServiceScore(),
                    comment,
                    sentiment,
                    topics,
                    redAlert,
                    r.getManagerResponse(),
                    r.getResolvedAt(),
                    r.getCreatedAt()
            ));
        }

        double avgRating = Math.round(allReviews.stream().mapToInt(ReviewEntity::getRatingStars).average().orElse(0.0) * 10.0) / 10.0;
        return new AdminAiHubDtos.SentimentDashboardResponse(
                allReviews.size(), avgRating, pos, neu, neg, unresolvedRed, topicCounts, items);
    }

    @Transactional
    public AdminAiHubDtos.ReviewSentimentItem respondToReview(
            UUID reviewId,
            String managerResponse,
            UUID responderId
    ) {
        ReviewEntity r = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đánh giá khách hàng."));
        Instant now = Instant.now();
        r.setManagerResponse(managerResponse.trim());
        r.setRespondedBy(responderId);
        r.setResolvedAt(now);
        ReviewEntity saved = reviewRepository.save(r);

        List<String> topics = extractTopics(saved.getComment() != null ? saved.getComment() : "");
        return new AdminAiHubDtos.ReviewSentimentItem(
                saved.getId(), saved.getOrderId(),
                saved.getCustomerName() != null ? saved.getCustomerName() : "Thực khách",
                saved.getCustomerPhone(), saved.getRatingStars(), saved.getFoodQualityScore(),
                saved.getServiceScore(), saved.getComment(),
                saved.getSentimentLabel() != null ? saved.getSentimentLabel() : classifySentiment(saved.getRatingStars(), saved.getComment()),
                topics, Boolean.TRUE.equals(saved.getIsRedAlert()),
                saved.getManagerResponse(), saved.getResolvedAt(), saved.getCreatedAt()
        );
    }

    public String classifySentiment(Integer stars, String comment) {
        String lower = comment != null ? comment.toLowerCase(Locale.ROOT) : "";
        if (isSevereReview(stars, lower)) return "NEGATIVE";
        if (stars != null && stars >= 4) return "POSITIVE";
        if (stars != null && stars <= 2) return "NEGATIVE";
        if (lower.contains("ngon") || lower.contains("tuyệt") || lower.contains("nhiệt tình") || lower.contains("hài lòng")) {
            return "POSITIVE";
        }
        if (lower.contains("chậm") || lower.contains("mặn") || lower.contains("nhạt") || lower.contains("tệ") || lower.contains("nguội")) {
            return "NEGATIVE";
        }
        return "NEUTRAL";
    }

    public boolean isSevereReview(Integer stars, String comment) {
        if (stars != null && stars <= 2) return true;
        String lower = comment != null ? comment.toLowerCase(Locale.ROOT) : "";
        return SEVERE_KEYWORDS.stream().anyMatch(lower::contains);
    }

    public List<String> extractTopics(String comment) {
        String lower = comment != null ? comment.toLowerCase(Locale.ROOT) : "";
        List<String> topics = new ArrayList<>();
        if (lower.contains("mặn") || lower.contains("nhạt") || lower.contains("ngon") || lower.contains("món") || lower.contains("nguội") || lower.contains("nêm")) {
            topics.add("Chất lượng món ăn");
        }
        if (lower.contains("chậm") || lower.contains("lâu") || lower.contains("nhanh") || lower.contains("lên món")) {
            topics.add("Tốc độ phục vụ");
        }
        if (lower.contains("bẩn") || lower.contains("sạch") || lower.contains("vệ sinh") || lower.contains("dị vật") || lower.contains("tóc")) {
            topics.add("Vệ sinh an toàn");
        }
        if (lower.contains("nhân viên") || lower.contains("thái độ") || lower.contains("nhiệt tình") || lower.contains("phục vụ")) {
            topics.add("Thái độ nhân viên");
        }
        if (lower.contains("giá") || lower.contains("đắt") || lower.contains("rẻ") || lower.contains("hợp lý")) {
            topics.add("Giá cả");
        }
        if (topics.isEmpty()) {
            topics.add("Trải nghiệm chung");
        }
        return topics;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }
}
