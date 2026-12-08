package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.dto.PurchaseOrderDtos;
import com.restaurantos.dto.admin.AdminAiHubDtos;
import com.restaurantos.entity.AutoPoRunEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.ReviewEntity;
import com.restaurantos.entity.SupplierEntity;
import com.restaurantos.repository.AutoPoRunRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.ReviewRepository;
import com.restaurantos.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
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
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Phân tích Quy tắc & Tự động hóa (Rule-Based Operations Hub) cho Chủ quán:
 * - UC_OWN_10: Dự báo nhu cầu nguyên liệu 7 ngày từ định mức BOM theo portion + hệ số sự kiện & Tự tạo PO (có idempotency & trần ngân sách).
 * - UC_OWN_11: Phân loại cảm xúc phản hồi tiếng Việt (hỗ trợ ranh giới từ & phủ định) & Trung tâm Cảnh báo đỏ.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminAiHubService {

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final long DEFAULT_AUTO_PO_CAP_VND = 50_000_000L;

    private static final List<Pattern> SEVERE_PATTERNS = compileWordPatterns(List.of(
            "dị vật", "ngộ độc", "đau bụng", "xúc phạm", "thái độ tệ",
            "bẩn", "tóc", "sống", "ôi", "thiu", "côn trùng", "gián"
    ));

    private static final List<Pattern> NEGATED_POSITIVE_PATTERNS = compileWordPatterns(List.of(
            "không ngon", "chẳng ngon", "chưa ngon", "không tươi", "không sạch",
            "không hài lòng", "chưa hài lòng", "không nhiệt tình", "không hợp lý"
    ));

    private static final List<Pattern> POSITIVE_PATTERNS = compileWordPatterns(List.of(
            "ngon", "tuyệt", "nhiệt tình", "hài lòng", "tươi", "xuất sắc"
    ));

    private static final List<Pattern> NEGATIVE_PATTERNS = compileWordPatterns(List.of(
            "chậm", "mặn", "nhạt", "tệ", "nguội", "kém", "dở"
    ));

    private static final Map<String, List<Pattern>> TOPIC_PATTERNS = buildTopicPatterns();

    private final InventoryItemRepository inventoryItemRepository;
    private final SupplierRepository supplierRepository;
    private final DishRecipeRepository dishRecipeRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final PurchaseOrderService purchaseOrderService;
    private final ReviewRepository reviewRepository;
    private final AutoPoRunRepository autoPoRunRepository;
    private final ObjectMapper objectMapper;

    /**
     * UC_OWN_10: Dự báo nhu cầu nguyên liệu 7 ngày tới theo lịch sử bán hàng 30 ngày & công thức BOM theo portion.
     * - Không tự gán fallback NCC đầu tiên cho món chưa gán preferredSupplierId.
     * - Món 0 tiêu thụ trong 30 ngày KHÔNG tự đề xuất nhập 1.5x ngưỡng (tránh mua hàng chết).
     */
    @Transactional(readOnly = true)
    public AdminAiHubDtos.DemandForecastResponse getDemandForecast(String factorParam) {
        String factor = factorParam != null ? factorParam.trim().toLowerCase(Locale.ROOT) : "normal";
        double multiplier = switch (factor) {
            case "holiday" -> 1.50;
            case "weekend" -> 1.35;
            case "rain" -> 0.85;
            default -> {
                factor = "normal";
                yield 1.0;
            }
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

        // Nhóm công thức BOM theo (dishId, portionId) và công thức dùng chung (portionId == null) để không cộng trùng multi-portion
        List<DishRecipeEntity> allRecipes = dishRecipeRepository.findAll();
        Map<String, List<DishRecipeEntity>> recipesByDishPortion = new HashMap<>();
        Map<UUID, List<DishRecipeEntity>> sharedRecipesByDish = new HashMap<>();
        for (DishRecipeEntity r : allRecipes) {
            if (r.getPortionId() != null) {
                recipesByDishPortion.computeIfAbsent(r.getDishId() + "|" + r.getPortionId(), k -> new ArrayList<>()).add(r);
            } else {
                sharedRecipesByDish.computeIfAbsent(r.getDishId(), k -> new ArrayList<>()).add(r);
            }
        }

        // Quy đổi tiêu thụ 30 ngày của từng nguyên liệu chính xác theo (dishId, portionId) của mỗi order_item
        Map<UUID, BigDecimal> itemUsed30d = new HashMap<>();
        for (OrderItemEntity oi : soldItems) {
            int sold = oi.getQuantity() != null ? oi.getQuantity() : 0;
            if (sold <= 0 || oi.getDishId() == null) continue;
            List<DishRecipeEntity> matched = oi.getPortionId() != null
                    ? recipesByDishPortion.get(oi.getDishId() + "|" + oi.getPortionId())
                    : null;
            if (matched == null || matched.isEmpty()) {
                matched = sharedRecipesByDish.getOrDefault(oi.getDishId(), List.of());
            }
            for (DishRecipeEntity r : matched) {
                BigDecimal qty = r.getQuantityRequired() != null ? r.getQuantityRequired() : BigDecimal.ZERO;
                BigDecimal waste = r.getWastageRate() != null ? r.getWastageRate() : BigDecimal.ZERO;
                BigDecimal perServing = qty.multiply(
                        BigDecimal.ONE.add(waste.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP)));
                itemUsed30d.merge(r.getInventoryItemId(), perServing.multiply(BigDecimal.valueOf(sold)), BigDecimal::add);
            }
        }

        List<InventoryItemEntity> allItems = inventoryItemRepository.findAll();
        Map<UUID, SupplierEntity> supplierMap = supplierRepository.findAll().stream()
                .collect(Collectors.toMap(SupplierEntity::getId, s -> s, (a, b) -> a));

        List<AdminAiHubDtos.IngredientForecastRow> rows = new ArrayList<>();
        int unassignedSupplierCount = 0;

        for (InventoryItemEntity inv : allItems) {
            BigDecimal current = inv.getCurrentStock() != null ? inv.getCurrentStock() : BigDecimal.ZERO;
            BigDecimal minTh = inv.getMinimumThreshold() != null ? inv.getMinimumThreshold() : BigDecimal.ZERO;
            BigDecimal used30d = itemUsed30d.getOrDefault(inv.getId(), BigDecimal.ZERO);

            // Nếu 30 ngày không tiêu thụ (used30d == 0) -> KHÔNG đề xuất mua hàng chết
            BigDecimal projected7d;
            BigDecimal reorderQty;
            String urgency;
            if (used30d.compareTo(BigDecimal.ZERO) > 0) {
                projected7d = used30d.multiply(BigDecimal.valueOf(7.0 * multiplier / 30.0))
                        .setScale(3, RoundingMode.HALF_UP);
                BigDecimal targetStock = projected7d.add(minTh);
                reorderQty = targetStock.subtract(current).max(BigDecimal.ZERO).setScale(3, RoundingMode.HALF_UP);
                if (current.compareTo(minTh) <= 0) {
                    urgency = "CRITICAL";
                } else if (reorderQty.compareTo(BigDecimal.ZERO) > 0) {
                    urgency = "RECOMMENDED";
                } else {
                    urgency = "SUFFICIENT";
                }
            } else {
                projected7d = BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP);
                reorderQty = BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP);
                urgency = "SUFFICIENT";
            }

            long unitCost = inv.getCostPerUnit() != null ? inv.getCostPerUnit() : 0L;
            long estCost = reorderQty.multiply(BigDecimal.valueOf(unitCost)).setScale(0, RoundingMode.HALF_UP).longValue();

            // Tuyệt đối không fallback sang NCC đầu tiên trong DB
            SupplierEntity sup = inv.getPreferredSupplierId() != null
                    ? supplierMap.get(inv.getPreferredSupplierId())
                    : null;
            if (reorderQty.compareTo(BigDecimal.ZERO) > 0 && sup == null) {
                unassignedSupplierCount++;
            }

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
        int needingReorder = (int) rows.stream()
                .filter(r -> r.recommendedReorderQty().compareTo(BigDecimal.ZERO) > 0 && r.preferredSupplierId() != null)
                .count();
        long totalEstVnd = rows.stream()
                .filter(r -> r.preferredSupplierId() != null)
                .mapToLong(AdminAiHubDtos.IngredientForecastRow::estimatedReorderCostVnd)
                .sum();

        return new AdminAiHubDtos.DemandForecastResponse(
                factor, multiplier, 7, needingReorder, unassignedSupplierCount, totalEstVnd, rows);
    }

    /**
     * UC_OWN_10: Tự động gom nhóm theo Nhà cung cấp và tạo các đơn PO (DRAFT) thật trong bảng purchase_orders.
     * Bắt buộc idempotencyKey (chống F5/double-submit tạo trùng PO) và áp trần ngân sách an toàn maxTotalVnd.
     */
    @Transactional
    public AdminAiHubDtos.AutoPoGenerationResponse generateAutoPurchaseOrders(
            String factorParam,
            String idempotencyKey,
            Long maxTotalVnd,
            UUID actorId
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Bắt buộc truyền X-Idempotency-Key khi tự động tạo đơn PO để chống tạo trùng.");
        }
        String normalizedKey = idempotencyKey.trim();

        Optional<AutoPoRunEntity> replay = autoPoRunRepository.findByIdempotencyKey(normalizedKey);
        if (replay.isPresent()) {
            return parseAutoPoResponse(replay.get());
        }

        AdminAiHubDtos.DemandForecastResponse forecast = getDemandForecast(factorParam);

        Map<UUID, List<AdminAiHubDtos.IngredientForecastRow>> bySupplier = forecast.items().stream()
                .filter(r -> r.recommendedReorderQty().compareTo(BigDecimal.ZERO) > 0 && r.preferredSupplierId() != null)
                .collect(Collectors.groupingBy(AdminAiHubDtos.IngredientForecastRow::preferredSupplierId));

        if (bySupplier.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Không có mặt hàng nào cần nhập (hoặc các mặt hàng thiếu chưa được gán Nhà cung cấp ưu tiên).");
        }

        long safetyCap = (maxTotalVnd != null && maxTotalVnd > 0L) ? maxTotalVnd : DEFAULT_AUTO_PO_CAP_VND;
        if (forecast.totalEstimatedPoVnd() > safetyCap) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Tổng giá trị PO dự kiến (" + forecast.totalEstimatedPoVnd()
                            + " VND) vượt quá trần an toàn (" + safetyCap + " VND). Vui lòng kiểm tra lại định lượng hoặc nâng trần duyệt.");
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

        AdminAiHubDtos.AutoPoGenerationResponse response = new AdminAiHubDtos.AutoPoGenerationResponse(
                createdPos.size(), grandTotal, createdPos);

        try {
            autoPoRunRepository.save(AutoPoRunEntity.builder()
                    .id(UUID.randomUUID())
                    .idempotencyKey(normalizedKey)
                    .factor(forecast.factor())
                    .createdPoCount(createdPos.size())
                    .totalAmountVnd(grandTotal)
                    .responseJson(toJson(response))
                    .createdBy(actorId)
                    .createdAt(Instant.now())
                    .build());
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Yêu cầu tự động tạo PO này đang được xử lý trùng lặp.");
        }

        return response;
    }

    /**
     * UC_OWN_11: Bảng điều khiển cảm xúc & Cảnh báo đỏ — STRICTLY READ-ONLY (không ghi DB trong GET) và có phân trang.
     */
    @Transactional(readOnly = true)
    public AdminAiHubDtos.SentimentDashboardResponse getSentimentDashboard(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));

        List<ReviewEntity> allReviews = reviewRepository.findAllByOrderByCreatedAtDesc();
        if (allReviews.isEmpty()) {
            return new AdminAiHubDtos.SentimentDashboardResponse(0, 0.0, 0, 0, 0, 0, Map.of(), List.of());
        }

        Map<String, Integer> topicCounts = new LinkedHashMap<>();
        List<AdminAiHubDtos.ReviewSentimentItem> allMapped = new ArrayList<>(allReviews.size());
        int pos = 0, neu = 0, neg = 0, unresolvedRed = 0;

        for (ReviewEntity r : allReviews) {
            String comment = r.getComment() != null ? r.getComment() : "";
            // Tôn trọng nhãn đã lưu trong DB nếu có, chỉ suy luận in-memory khi chưa có (không ghi ngược DB trong GET)
            String sentiment = (r.getSentimentLabel() != null && !r.getSentimentLabel().isBlank())
                    ? r.getSentimentLabel()
                    : classifySentiment(r.getRatingStars(), comment);
            boolean redAlert = Boolean.TRUE.equals(r.getIsRedAlert()) || isSevereReview(r.getRatingStars(), comment);
            List<String> topics = extractTopics(comment);

            switch (sentiment.toUpperCase(Locale.ROOT)) {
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

            allMapped.add(new AdminAiHubDtos.ReviewSentimentItem(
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

        int fromIdx = Math.min(safePage * safeSize, allMapped.size());
        int toIdx = Math.min(fromIdx + safeSize, allMapped.size());
        List<AdminAiHubDtos.ReviewSentimentItem> pageSlice = allMapped.subList(fromIdx, toIdx);

        double avgRating = Math.round(allReviews.stream()
                .mapToInt(r -> r.getRatingStars() != null ? r.getRatingStars() : 0)
                .average().orElse(0.0) * 10.0) / 10.0;

        return new AdminAiHubDtos.SentimentDashboardResponse(
                allReviews.size(), avgRating, pos, neu, neg, unresolvedRed, topicCounts, pageSlice);
    }

    @Transactional
    public AdminAiHubDtos.ReviewSentimentItem respondToReview(
            UUID reviewId,
            String managerResponse,
            UUID responderId
    ) {
        ReviewEntity r = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đánh giá khách hàng."));
        String comment = r.getComment() != null ? r.getComment() : "";
        List<String> topics = extractTopics(comment);
        String sentiment = (r.getSentimentLabel() != null && !r.getSentimentLabel().isBlank())
                ? r.getSentimentLabel()
                : classifySentiment(r.getRatingStars(), comment);
        boolean redAlert = Boolean.TRUE.equals(r.getIsRedAlert()) || isSevereReview(r.getRatingStars(), comment);

        Instant now = Instant.now();
        r.setSentimentLabel(sentiment);
        r.setIsRedAlert(redAlert);
        r.setAiTopicsJson(toJson(topics));
        r.setManagerResponse(managerResponse.trim());
        r.setRespondedBy(responderId);
        r.setResolvedAt(now);
        ReviewEntity saved = reviewRepository.save(r);

        return new AdminAiHubDtos.ReviewSentimentItem(
                saved.getId(), saved.getOrderId(),
                saved.getCustomerName() != null ? saved.getCustomerName() : "Thực khách",
                saved.getCustomerPhone(), saved.getRatingStars(), saved.getFoodQualityScore(),
                saved.getServiceScore(), saved.getComment(),
                saved.getSentimentLabel(), topics, Boolean.TRUE.equals(saved.getIsRedAlert()),
                saved.getManagerResponse(), saved.getResolvedAt(), saved.getCreatedAt()
        );
    }

    /**
     * Phân loại cảm xúc dựa trên quy tắc từ khóa có ranh giới từ (word boundary) và xử lý phủ định tiếng Việt.
     */
    public String classifySentiment(Integer stars, String comment) {
        String text = comment != null ? comment : "";
        if (isSevereReview(stars, text)) return "NEGATIVE";
        if (matchesAny(NEGATED_POSITIVE_PATTERNS, text)) return "NEGATIVE";
        if (stars != null && stars <= 2) return "NEGATIVE";
        if (matchesAny(NEGATIVE_PATTERNS, text) && (stars == null || stars <= 3)) return "NEGATIVE";
        if (stars != null && stars >= 4) return "POSITIVE";
        if (matchesAny(POSITIVE_PATTERNS, text)) return "POSITIVE";
        return "NEUTRAL";
    }

    public boolean isSevereReview(Integer stars, String comment) {
        if (stars != null && stars <= 2) return true;
        String text = comment != null ? comment : "";
        return matchesAny(SEVERE_PATTERNS, text);
    }

    public List<String> extractTopics(String comment) {
        String text = comment != null ? comment : "";
        List<String> topics = new ArrayList<>();
        for (Map.Entry<String, List<Pattern>> entry : TOPIC_PATTERNS.entrySet()) {
            if (matchesAny(entry.getValue(), text)) {
                topics.add(entry.getKey());
            }
        }
        if (topics.isEmpty()) {
            topics.add("Trải nghiệm chung");
        }
        return topics;
    }

    private static List<Pattern> compileWordPatterns(List<String> phrases) {
        return phrases.stream()
                .map(p -> Pattern.compile("(?iu)(?<!\\p{L})" + Pattern.quote(p) + "(?!\\p{L})"))
                .toList();
    }

    private static boolean matchesAny(List<Pattern> patterns, String text) {
        if (text == null || text.isBlank()) return false;
        for (Pattern p : patterns) {
            if (p.matcher(text).find()) return true;
        }
        return false;
    }

    private static Map<String, List<Pattern>> buildTopicPatterns() {
        Map<String, List<Pattern>> map = new LinkedHashMap<>();
        map.put("Chất lượng món ăn", compileWordPatterns(List.of("mặn", "nhạt", "ngon", "món", "nguội", "nêm", "sống", "ôi", "thiu")));
        map.put("Tốc độ phục vụ", compileWordPatterns(List.of("chậm", "lâu", "nhanh", "lên món", "đợi")));
        map.put("Vệ sinh an toàn", compileWordPatterns(List.of("bẩn", "sạch", "vệ sinh", "dị vật", "tóc", "côn trùng", "gián")));
        map.put("Thái độ nhân viên", compileWordPatterns(List.of("nhân viên", "thái độ", "nhiệt tình", "phục vụ")));
        map.put("Giá cả", compileWordPatterns(List.of("giá", "đắt", "rẻ", "hợp lý")));
        return map;
    }

    private AdminAiHubDtos.AutoPoGenerationResponse parseAutoPoResponse(AutoPoRunEntity run) {
        try {
            return objectMapper.readValue(run.getResponseJson(), AdminAiHubDtos.AutoPoGenerationResponse.class);
        } catch (Exception e) {
            return new AdminAiHubDtos.AutoPoGenerationResponse(run.getCreatedPoCount(), run.getTotalAmountVnd(), List.of());
        }
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }
}
