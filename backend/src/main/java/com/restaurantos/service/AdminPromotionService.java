package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.dto.admin.AdminPromotionDtos;
import com.restaurantos.entity.PromotionEntity;
import com.restaurantos.repository.PromotionRepository;
import lombok.RequiredArgsConstructor;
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
import java.util.UUID;

/**
 * Nghiệp vụ Cấu hình Khuyến mãi Happy Hour & Chiết khấu giỏ hàng tự động (UC_OWN_08).
 */
@Service
@RequiredArgsConstructor
public class AdminPromotionService {

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final PromotionRepository promotionRepository;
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
        validateDiscount(req);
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
                .activeDaysJson(toJson(req.activeDays() != null && !req.activeDays().isEmpty()
                        ? req.activeDays() : List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")))
                .targetCategoriesJson(toJson(req.targetCategories() != null ? req.targetCategories() : List.of()))
                .validFrom(req.validFrom())
                .validTo(req.validTo())
                .isActive(req.isActive() != null ? req.isActive() : true)
                .createdBy(creatorId)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return toDto(promotionRepository.save(entity));
    }

    @Transactional
    public AdminPromotionDtos.PromotionResponse updatePromotion(UUID id, AdminPromotionDtos.UpsertPromotionRequest req) {
        PromotionEntity entity = promotionRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chương trình khuyến mãi."));
        validateDiscount(req);
        entity.setName(req.name().trim());
        entity.setCampaignType(req.campaignType().trim().toUpperCase(Locale.ROOT));
        entity.setDiscountType(req.discountType().trim().toUpperCase(Locale.ROOT));
        entity.setDiscountValue(req.discountValue());
        entity.setMinOrderVnd(req.minOrderVnd() != null ? req.minOrderVnd() : 0L);
        entity.setMaxDiscountVnd(req.maxDiscountVnd());
        entity.setBudgetCapVnd(req.budgetCapVnd());
        entity.setStartTime(req.startTime());
        entity.setEndTime(req.endTime());
        if (req.activeDays() != null) entity.setActiveDaysJson(toJson(req.activeDays()));
        if (req.targetCategories() != null) entity.setTargetCategoriesJson(toJson(req.targetCategories()));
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
        if (!promotionRepository.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chương trình khuyến mãi.");
        }
        promotionRepository.deleteById(id);
    }

    /**
     * Tự động đánh giá chiến dịch khuyến mãi tốt nhất đang kích hoạt theo khung giờ Happy Hour, thứ trong tuần & trần ngân sách.
     */
    @Transactional(readOnly = true)
    public AdminPromotionDtos.EvaluatePromotionResponse evaluateBestPromotion(long orderSubtotalVnd) {
        ZonedDateTime nowZoned = ZonedDateTime.now(RESTAURANT_ZONE);
        Instant now = nowZoned.toInstant();
        LocalTime nowTime = nowZoned.toLocalTime();
        String dayCode = toDayCode(nowZoned.getDayOfWeek());

        List<PromotionEntity> activeList = promotionRepository.findByIsActiveTrueOrderByCreatedAtDesc();
        PromotionEntity bestPromo = null;
        long bestDiscount = 0L;

        for (PromotionEntity p : activeList) {
            if (p.getValidFrom() != null && now.isBefore(p.getValidFrom())) continue;
            if (p.getValidTo() != null && now.isAfter(p.getValidTo())) continue;
            if (p.getMinOrderVnd() != null && orderSubtotalVnd < p.getMinOrderVnd()) continue;
            if (p.getActiveDaysJson() != null && !p.getActiveDaysJson().contains(dayCode)) continue;
            if (p.getStartTime() != null && p.getEndTime() != null) {
                if (nowTime.isBefore(p.getStartTime()) || nowTime.isAfter(p.getEndTime())) continue;
            }
            if (p.getBudgetCapVnd() != null && p.getBudgetCapVnd() > 0 && p.getBudgetUsedVnd() >= p.getBudgetCapVnd()) {
                continue;
            }

            long discount = "PERCENT".equalsIgnoreCase(p.getDiscountType())
                    ? Math.round((orderSubtotalVnd * p.getDiscountValue()) / 100.0)
                    : p.getDiscountValue();
            if (p.getMaxDiscountVnd() != null && p.getMaxDiscountVnd() > 0) {
                discount = Math.min(discount, p.getMaxDiscountVnd());
            }
            if (p.getBudgetCapVnd() != null && p.getBudgetCapVnd() > 0) {
                long remainingBudget = Math.max(0L, p.getBudgetCapVnd() - p.getBudgetUsedVnd());
                discount = Math.min(discount, remainingBudget);
            }
            discount = Math.min(discount, orderSubtotalVnd);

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

    private void validateDiscount(AdminPromotionDtos.UpsertPromotionRequest req) {
        if ("PERCENT".equalsIgnoreCase(req.discountType()) && req.discountValue() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giảm giá phần trăm không được vượt quá 100%.");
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
