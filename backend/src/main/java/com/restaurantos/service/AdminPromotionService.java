package com.restaurantos.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.dto.admin.AdminPromotionDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.PromotionEntity;
import com.restaurantos.entity.PromotionRedemptionEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.PromotionRedemptionRepository;
import com.restaurantos.repository.PromotionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Cấu hình Khuyến mãi Happy Hour & Chiết khấu giỏ hàng tự động (UC_OWN_08).
 */
@Service
@RequiredArgsConstructor
public class AdminPromotionService {

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<String> VALID_CAMPAIGN_TYPES = Set.of("HAPPY_HOUR", "CART_DISCOUNT", "COMBO_DEAL");
    private static final Set<String> VALID_DISCOUNT_TYPES = Set.of("PERCENT", "FIXED_VND");
    private static final Set<String> VALID_DAYS = Set.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");

    private final PromotionRepository promotionRepository;
    private final PromotionRedemptionRepository redemptionRepository;
    private final AdminAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public List<AdminPromotionDtos.PromotionResponse> listPromotions() {
        return promotionRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public AdminPromotionDtos.PromotionResponse createPromotion(
            AdminPromotionDtos.UpsertPromotionRequest req,
            UUID creatorId
    ) {
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (promotionRepository.findByCodeIgnoreCase(code).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã khuyến mãi '" + code + "' đã tồn tại.");
        }
        validatePromotionRequest(req);

        List<String> normalizedDays = normalizeDays(req.activeDays());
        List<String> normalizedCats = normalizeCategories(req.targetCategories());
        Instant now = Instant.now();

        PromotionEntity entity = PromotionEntity.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(req.name().trim())
                .campaignType(req.campaignType().trim().toUpperCase(Locale.ROOT))
                .discountType(req.discountType().trim().toUpperCase(Locale.ROOT))
                .discountValue(req.discountValue())
                .minOrderVnd(req.minOrderVnd() != null ? req.minOrderVnd() : 0L)
                .maxDiscountVnd(req.maxDiscountVnd())
                .budgetCapVnd(req.budgetCapVnd())
                .budgetUsedVnd(0L)
                .startTime(req.startTime())
                .endTime(req.endTime())
                .activeDaysJson(toJson(normalizedDays))
                .targetCategoriesJson(toJson(normalizedCats))
                .validFrom(req.validFrom())
                .validTo(req.validTo())
                .isActive(req.isActive() != null ? req.isActive() : true)
                .createdBy(creatorId)
                .createdAt(now)
                .updatedAt(now)
                .build();

        try {
            return toDto(promotionRepository.save(entity));
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã khuyến mãi '" + code + "' đã tồn tại.");
        }
    }

    @Transactional
    public AdminPromotionDtos.PromotionResponse updatePromotion(UUID id, AdminPromotionDtos.UpsertPromotionRequest req) {
        PromotionEntity entity = promotionRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chương trình khuyến mãi."));
        validatePromotionRequest(req);
        entity.setName(req.name().trim());
        entity.setCampaignType(req.campaignType().trim().toUpperCase(Locale.ROOT));
        entity.setDiscountType(req.discountType().trim().toUpperCase(Locale.ROOT));
        entity.setDiscountValue(req.discountValue());
        entity.setMinOrderVnd(req.minOrderVnd() != null ? req.minOrderVnd() : 0L);
        entity.setMaxDiscountVnd(req.maxDiscountVnd());
        entity.setBudgetCapVnd(req.budgetCapVnd());
        entity.setStartTime(req.startTime());
        entity.setEndTime(req.endTime());
        if (req.activeDays() != null) {
            entity.setActiveDaysJson(toJson(normalizeDays(req.activeDays())));
        }
        if (req.targetCategories() != null) {
            entity.setTargetCategoriesJson(toJson(normalizeCategories(req.targetCategories())));
        }
        entity.setValidFrom(req.validFrom());
        entity.setValidTo(req.validTo());
        if (req.isActive() != null) entity.setIsActive(req.isActive());
        entity.setUpdatedAt(Instant.now());
        return toDto(promotionRepository.save(entity));
    }

    @Transactional
    public AdminPromotionDtos.PromotionResponse toggleActive(UUID id) {
        PromotionEntity entity = promotionRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chương trình khuyến mãi."));
        entity.setIsActive(!Boolean.TRUE.equals(entity.getIsActive()));
        entity.setUpdatedAt(Instant.now());
        return toDto(promotionRepository.save(entity));
    }

    @Transactional
    public void deletePromotion(UUID id) {
        deletePromotion(id, null);
    }

    @Transactional
    public void deletePromotion(UUID id, UUID actorId) {
        PromotionEntity promo = promotionRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chương trình khuyến mãi."));

        boolean hasBeenUsed = (promo.getBudgetUsedVnd() != null && promo.getBudgetUsedVnd() > 0L)
                || redemptionRepository.existsByPromotionId(id);
        if (hasBeenUsed) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Không thể xóa cứng khuyến mãi '" + promo.getCode()
                            + "' vì đã có lượt áp dụng vào hóa đơn. Vui lòng tắt kích hoạt (isActive = false) để bảo toàn lịch sử tài chính.");
        }

        promotionRepository.delete(promo);
        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("PROMOTION_DELETED")
                .targetType("PROMOTION")
                .targetId(promo.getId())
                .actorId(actorId)
                .reason("Xóa chương trình khuyến mãi chưa sử dụng: " + promo.getCode() + " (" + promo.getName() + ")")
                .createdAt(Instant.now())
                .build());
    }

    @Transactional(readOnly = true)
    public AdminPromotionDtos.EvaluatePromotionResponse evaluateBestPromotion(long orderSubtotalVnd) {
        return evaluateBestPromotion(orderSubtotalVnd, List.of(), ZonedDateTime.now(RESTAURANT_ZONE));
    }

    @Transactional(readOnly = true)
    public AdminPromotionDtos.EvaluatePromotionResponse evaluateBestPromotion(
            long orderSubtotalVnd,
            List<String> orderCategories
    ) {
        return evaluateBestPromotion(orderSubtotalVnd, orderCategories, ZonedDateTime.now(RESTAURANT_ZONE));
    }

    /**
     * Tự động đánh giá chiến dịch khuyến mãi tốt nhất đang kích hoạt theo khung giờ Happy Hour (hỗ trợ cả qua đêm),
     * thứ trong tuần (parse JSON chính xác), danh mục món áp dụng & trần ngân sách.
     */
    AdminPromotionDtos.EvaluatePromotionResponse evaluateBestPromotion(
            long orderSubtotalVnd,
            List<String> orderCategories,
            ZonedDateTime nowZoned
    ) {
        List<PromotionEntity> activeList = promotionRepository.findByIsActiveTrueOrderByCreatedAtDesc();
        PromotionEntity bestPromo = null;
        long bestDiscount = 0L;

        for (PromotionEntity p : activeList) {
            long discount = computeEligibleDiscount(p, orderSubtotalVnd, orderCategories, nowZoned);
            if (discount > bestDiscount) {
                bestDiscount = discount;
                bestPromo = p;
            }
        }

        if (bestPromo == null) {
            return new AdminPromotionDtos.EvaluatePromotionResponse(false, null, null, null, 0L, orderSubtotalVnd);
        }
        return new AdminPromotionDtos.EvaluatePromotionResponse(
                true, bestPromo.getId(), bestPromo.getCode(), bestPromo.getName(),
                bestDiscount, Math.max(0L, orderSubtotalVnd - bestDiscount));
    }

    /**
     * Áp dụng và ghi nhận trừ ngân sách khuyến mãi nguyên tử (PESSIMISTIC_WRITE + Idempotency) khi chốt đơn POS.
     * Bắt buộc idempotencyKey và kiểm tra trùng (promotionId, orderId) để chặn gọi lặp làm cạn ngân sách.
     */
    @Transactional
    public AdminPromotionDtos.EvaluatePromotionResponse consumePromotion(
            UUID promotionId,
            long orderSubtotalVnd,
            List<String> orderCategories,
            UUID orderId,
            String idempotencyKey
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Bắt buộc truyền X-Idempotency-Key khi áp dụng khuyến mãi để tránh trừ trùng ngân sách.");
        }
        String normalizedKey = idempotencyKey.trim();

        // 1. Idempotency replay -> trả đúng kết quả đã áp dụng, tuyệt đối không trừ thêm ngân sách
        var existingByKey = redemptionRepository.findByIdempotencyKey(normalizedKey);
        if (existingByKey.isPresent()) {
            PromotionRedemptionEntity r = existingByKey.get();
            PromotionEntity p = promotionRepository.findById(r.getPromotionId()).orElse(null);
            return new AdminPromotionDtos.EvaluatePromotionResponse(
                    true,
                    r.getPromotionId(),
                    p != null ? p.getCode() : null,
                    p != null ? p.getName() : null,
                    r.getDiscountAmountVnd(),
                    r.getFinalSubtotalVnd());
        }

        // 2. Chống áp dụng cùng khuyến mãi 2 lần cho cùng 1 đơn hàng
        if (orderId != null && redemptionRepository.findByPromotionIdAndOrderId(promotionId, orderId).isPresent()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Khuyến mãi này đã được áp dụng cho đơn hàng " + orderId + " trước đó.");
        }

        PromotionEntity promo = promotionRepository.findByIdForUpdate(promotionId)
                .or(() -> promotionRepository.findById(promotionId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chương trình khuyến mãi."));

        ZonedDateTime nowZoned = ZonedDateTime.now(RESTAURANT_ZONE);
        long discount = computeEligibleDiscount(promo, orderSubtotalVnd, orderCategories, nowZoned);
        if (discount <= 0L) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Chương trình khuyến mãi '" + promo.getCode()
                            + "' không đủ điều kiện áp dụng (hết hạn, ngoài khung giờ, không đúng danh mục hoặc đã hết ngân sách).");
        }

        long used = promo.getBudgetUsedVnd() != null ? promo.getBudgetUsedVnd() : 0L;
        promo.setBudgetUsedVnd(used + discount);
        promo.setUpdatedAt(nowZoned.toInstant());
        promotionRepository.save(promo);

        long finalSubtotal = Math.max(0L, orderSubtotalVnd - discount);
        try {
            redemptionRepository.save(PromotionRedemptionEntity.builder()
                    .id(UUID.randomUUID())
                    .promotionId(promo.getId())
                    .orderId(orderId)
                    .discountAmountVnd(discount)
                    .finalSubtotalVnd(finalSubtotal)
                    .idempotencyKey(normalizedKey)
                    .createdAt(nowZoned.toInstant())
                    .build());
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Khóa chống trùng lặp hoặc khuyến mãi cho đơn hàng này đã được xử lý đồng thời.");
        }

        return new AdminPromotionDtos.EvaluatePromotionResponse(
                true, promo.getId(), promo.getCode(), promo.getName(), discount, finalSubtotal);
    }

    /**
     * Kiểm tra khung giờ Happy Hour, hỗ trợ cả khung giờ trong ngày (14:00-17:00) lẫn qua đêm (22:00-02:00).
     */
    static boolean isWithinTimeWindow(LocalTime nowTime, LocalTime start, LocalTime end) {
        if (start == null || end == null) {
            return true;
        }
        if (!start.isAfter(end)) {
            return !nowTime.isBefore(start) && !nowTime.isAfter(end);
        }
        // Khung giờ qua đêm (ví dụ 22:00 -> 02:00)
        return !nowTime.isBefore(start) || !nowTime.isAfter(end);
    }

    private long computeEligibleDiscount(
            PromotionEntity p,
            long orderSubtotalVnd,
            List<String> orderCategories,
            ZonedDateTime nowZoned
    ) {
        if (!Boolean.TRUE.equals(p.getIsActive())) return 0L;
        Instant now = nowZoned.toInstant();
        LocalTime nowTime = nowZoned.toLocalTime();
        String dayCode = toDayCode(nowZoned.getDayOfWeek());

        if (p.getValidFrom() != null && now.isBefore(p.getValidFrom())) return 0L;
        if (p.getValidTo() != null && now.isAfter(p.getValidTo())) return 0L;
        if (p.getMinOrderVnd() != null && orderSubtotalVnd < p.getMinOrderVnd()) return 0L;

        Set<String> activeDays = parseUpperSet(p.getActiveDaysJson());
        if (!activeDays.isEmpty() && !activeDays.contains(dayCode)) return 0L;

        if (!isWithinTimeWindow(nowTime, p.getStartTime(), p.getEndTime())) return 0L;

        Set<String> targetCategories = parseUpperSet(p.getTargetCategoriesJson());
        if (!targetCategories.isEmpty()) {
            Set<String> cartCats = orderCategories == null
                    ? Set.of()
                    : orderCategories.stream()
                            .filter(c -> c != null && !c.isBlank())
                            .map(c -> c.trim().toUpperCase(Locale.ROOT))
                            .collect(Collectors.toSet());
            boolean matchesAny = cartCats.stream().anyMatch(targetCategories::contains);
            if (!matchesAny) return 0L;
        }

        long budgetUsed = p.getBudgetUsedVnd() != null ? p.getBudgetUsedVnd() : 0L;
        if (p.getBudgetCapVnd() != null && p.getBudgetCapVnd() > 0 && budgetUsed >= p.getBudgetCapVnd()) {
            return 0L;
        }

        long discount = "PERCENT".equalsIgnoreCase(p.getDiscountType())
                ? Math.round((orderSubtotalVnd * p.getDiscountValue()) / 100.0)
                : p.getDiscountValue();
        if (p.getMaxDiscountVnd() != null && p.getMaxDiscountVnd() > 0) {
            discount = Math.min(discount, p.getMaxDiscountVnd());
        }
        if (p.getBudgetCapVnd() != null && p.getBudgetCapVnd() > 0) {
            long remainingBudget = Math.max(0L, p.getBudgetCapVnd() - budgetUsed);
            discount = Math.min(discount, remainingBudget);
        }
        return Math.max(0L, Math.min(discount, orderSubtotalVnd));
    }

    private void validatePromotionRequest(AdminPromotionDtos.UpsertPromotionRequest req) {
        String campaignType = req.campaignType() != null ? req.campaignType().trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_CAMPAIGN_TYPES.contains(campaignType)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Loại chiến dịch không hợp lệ (chỉ chấp nhận HAPPY_HOUR, CART_DISCOUNT, COMBO_DEAL): " + req.campaignType());
        }
        String discountType = req.discountType() != null ? req.discountType().trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_DISCOUNT_TYPES.contains(discountType)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Kiểu giảm giá không hợp lệ (chỉ chấp nhận PERCENT, FIXED_VND): " + req.discountType());
        }
        if ("PERCENT".equals(discountType) && req.discountValue() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giảm giá phần trăm không được vượt quá 100%.");
        }
        if (req.validFrom() != null && req.validTo() != null && req.validFrom().isAfter(req.validTo())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thời gian bắt đầu hiệu lực (validFrom) phải trước thời gian kết thúc (validTo).");
        }
        if (req.activeDays() != null) {
            for (String day : req.activeDays()) {
                String d = day != null ? day.trim().toUpperCase(Locale.ROOT) : "";
                if (!VALID_DAYS.contains(d)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày áp dụng không hợp lệ: " + day);
                }
            }
        }
    }

    private List<String> normalizeDays(List<String> days) {
        if (days == null || days.isEmpty()) {
            return List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");
        }
        return days.stream()
                .map(d -> d.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
    }

    private List<String> normalizeCategories(List<String> cats) {
        if (cats == null || cats.isEmpty()) {
            return List.of();
        }
        return cats.stream()
                .filter(c -> c != null && !c.isBlank())
                .map(c -> c.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
    }

    private Set<String> parseUpperSet(String json) {
        if (json == null || json.isBlank()) return Set.of();
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<List<String>>() {});
            return list.stream()
                    .filter(s -> s != null && !s.isBlank())
                    .map(s -> s.trim().toUpperCase(Locale.ROOT))
                    .collect(Collectors.toSet());
        } catch (Exception e) {
            return Set.of();
        }
    }

    private String toDayCode(DayOfWeek dow) {
        return switch (dow) {
            case MONDAY -> "MON";
            case TUESDAY -> "TUE";
            case WEDNESDAY -> "WED";
            case THURSDAY -> "THU";
            case FRIDAY -> "FRI";
            case SATURDAY -> "SAT";
            case SUNDAY -> "SUN";
        };
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }

    private AdminPromotionDtos.PromotionResponse toDto(PromotionEntity p) {
        return new AdminPromotionDtos.PromotionResponse(
                p.getId(), p.getCode(), p.getName(), p.getCampaignType(), p.getDiscountType(),
                p.getDiscountValue(), p.getMinOrderVnd(), p.getMaxDiscountVnd(), p.getBudgetCapVnd(),
                p.getBudgetUsedVnd(), p.getStartTime(), p.getEndTime(), p.getActiveDaysJson(),
                p.getTargetCategoriesJson(), p.getValidFrom(), p.getValidTo(), p.getIsActive(), p.getCreatedAt()
        );
    }
}
