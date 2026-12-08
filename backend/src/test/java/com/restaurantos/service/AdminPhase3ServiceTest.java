package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.dto.admin.AdminPromotionDtos;
import com.restaurantos.entity.PromotionEntity;
import com.restaurantos.repository.PromotionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminPhase3ServiceTest {

    @Mock private PromotionRepository promotionRepository;

    @Test
    void evaluateBestPromotion_picksHighestDiscountAndRespectsBudgetCap() {
        PromotionEntity promo = PromotionEntity.builder()
                .id(UUID.randomUUID())
                .code("VIP20")
                .name("Giảm 20% hóa đơn từ 500k")
                .campaignType("CART_DISCOUNT")
                .discountType("PERCENT")
                .discountValue(20L)
                .minOrderVnd(500_000L)
                .maxDiscountVnd(300_000L)
                .budgetCapVnd(1_000_000L)
                .budgetUsedVnd(850_000L) // remaining budget = 150,000 VND
                .activeDaysJson("[\"MON\",\"TUE\",\"WED\",\"THU\",\"FRI\",\"SAT\",\"SUN\"]")
                .isActive(true)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(promotionRepository.findByIsActiveTrueOrderByCreatedAtDesc()).thenReturn(List.of(promo));

        AdminPromotionService service = new AdminPromotionService(promotionRepository, new ObjectMapper());
        AdminPromotionDtos.EvaluatePromotionResponse res = service.evaluateBestPromotion(1_000_000L);

        assertThat(res.applied()).isTrue();
        assertThat(res.promotionCode()).isEqualTo("VIP20");
        // 20% of 1,000,000 = 200,000, clamped by remaining budget 150,000
        assertThat(res.discountAmountVnd()).isEqualTo(150_000L);
        assertThat(res.finalSubtotalVnd()).isEqualTo(850_000L);
    }
}
