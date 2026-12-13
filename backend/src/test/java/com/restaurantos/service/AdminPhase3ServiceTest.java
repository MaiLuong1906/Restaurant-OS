package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.dto.admin.AdminFinanceBcgDtos;
import com.restaurantos.dto.admin.AdminPromotionDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.PayslipEntity;
import com.restaurantos.entity.PromotionEntity;
import com.restaurantos.entity.PromotionRedemptionEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.BillRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.KitchenWastageRepository;
import com.restaurantos.repository.OperatingExpenseRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.PayslipRepository;
import com.restaurantos.repository.PromotionRedemptionRepository;
import com.restaurantos.repository.PromotionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminPhase3ServiceTest {

    @Mock private PromotionRepository promotionRepository;
    @Mock private PromotionRedemptionRepository redemptionRepository;
    @Mock private AdminAuditLogRepository auditLogRepository;
    @Mock private BillRepository billRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private DishRepository dishRepository;
    @Mock private DishRecipeRepository dishRecipeRepository;
    @Mock private InventoryItemRepository inventoryItemRepository;
    @Mock private KitchenWastageRepository kitchenWastageRepository;
    @Mock private PayslipRepository payslipRepository;
    @Mock private OperatingExpenseRepository expenseRepository;

    private AdminFinanceBcgService newFinanceService() {
        return new AdminFinanceBcgService(
                billRepository, orderRepository, orderItemRepository, dishRepository,
                dishRecipeRepository, inventoryItemRepository, kitchenWastageRepository,
                payslipRepository, expenseRepository, auditLogRepository);
    }

    private AdminPromotionService newPromoService() {
        return new AdminPromotionService(promotionRepository, redemptionRepository, auditLogRepository, new ObjectMapper());
    }

    @Test
    void evaluateAndConsumePromotion_picksHighestDiscountRespectsBudgetAndUpdatesUsed() {
        UUID promoId = UUID.randomUUID();
        PromotionEntity promo = PromotionEntity.builder()
                .id(promoId).code("VIP20").name("Giảm 20% hóa đơn từ 500k")
                .campaignType("CART_DISCOUNT").discountType("PERCENT").discountValue(20L)
                .minOrderVnd(500_000L).maxDiscountVnd(300_000L)
                .budgetCapVnd(1_000_000L).budgetUsedVnd(850_000L) // remaining = 150,000 VND
                .activeDaysJson("[\"MON\",\"TUE\",\"WED\",\"THU\",\"FRI\",\"SAT\",\"SUN\"]")
                .targetCategoriesJson("[]").isActive(true)
                .createdAt(Instant.now()).updatedAt(Instant.now()).build();

        when(promotionRepository.findByIsActiveTrueOrderByCreatedAtDesc()).thenReturn(List.of(promo));

        AdminPromotionService service = newPromoService();
        AdminPromotionDtos.EvaluatePromotionResponse res = service.evaluateBestPromotion(1_000_000L);
        assertThat(res.applied()).isTrue();
        assertThat(res.discountAmountVnd()).isEqualTo(150_000L);
        assertThat(res.finalSubtotalVnd()).isEqualTo(850_000L);

        // Missing idempotencyKey -> 400 Bad Request
        assertThatThrownBy(() -> service.consumePromotion(promoId, 1_000_000L, List.of(), null, " "))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        // Consume atomically increments budgetUsedVnd to 1,000,000
        UUID orderId = UUID.randomUUID();
        when(redemptionRepository.findByIdempotencyKey("idem-promo-1")).thenReturn(Optional.empty());
        when(redemptionRepository.findByPromotionIdAndOrderId(promoId, orderId)).thenReturn(Optional.empty());
        when(promotionRepository.findByIdForUpdate(promoId)).thenReturn(Optional.of(promo));
        when(promotionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(redemptionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        AdminPromotionDtos.EvaluatePromotionResponse consumed = service.consumePromotion(
                promoId, 1_000_000L, List.of(), orderId, "idem-promo-1");
        assertThat(consumed.discountAmountVnd()).isEqualTo(150_000L);
        assertThat(promo.getBudgetUsedVnd()).isEqualTo(1_000_000L);

        // Idempotent replay with same key returns cached discount without deducting budget again
        when(redemptionRepository.findByIdempotencyKey("idem-promo-1")).thenReturn(Optional.of(
                PromotionRedemptionEntity.builder()
                        .id(UUID.randomUUID()).promotionId(promoId).orderId(orderId)
                        .discountAmountVnd(150_000L).finalSubtotalVnd(850_000L)
                        .idempotencyKey("idem-promo-1").createdAt(Instant.now()).build()));
        when(promotionRepository.findById(promoId)).thenReturn(Optional.of(promo));
        AdminPromotionDtos.EvaluatePromotionResponse replayed = service.consumePromotion(
                promoId, 1_000_000L, List.of(), orderId, "idem-promo-1");
        assertThat(replayed.discountAmountVnd()).isEqualTo(150_000L);
        assertThat(promo.getBudgetUsedVnd()).isEqualTo(1_000_000L);

        // Next consume with a new key throws 409 because budget is exhausted
        when(redemptionRepository.findByIdempotencyKey("idem-promo-2")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.consumePromotion(promoId, 1_000_000L, List.of(), null, "idem-promo-2"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void happyHourOvernightWindowAndTargetCategories_evaluatedAccurately() {
        PromotionEntity overnight = PromotionEntity.builder()
                .id(UUID.randomUUID()).code("LATE20").name("Đêm khuya giảm 20% đồ uống")
                .campaignType("HAPPY_HOUR").discountType("PERCENT").discountValue(20L)
                .minOrderVnd(0L).budgetUsedVnd(0L)
                .startTime(LocalTime.of(22, 0)).endTime(LocalTime.of(2, 0))
                .activeDaysJson("[\"FRI\",\"SAT\"]")
                .targetCategoriesJson("[\"DRINK\"]")
                .isActive(true).createdAt(Instant.now()).updatedAt(Instant.now()).build();

        when(promotionRepository.findByIsActiveTrueOrderByCreatedAtDesc()).thenReturn(List.of(overnight));
        AdminPromotionService service = newPromoService();

        ZoneId vn = ZoneId.of("Asia/Ho_Chi_Minh");
        // Thứ 6 lúc 23:30 + có DRINK -> áp dụng
        ZonedDateTime friNight = ZonedDateTime.of(2026, 12, 11, 23, 30, 0, 0, vn);
        assertThat(service.evaluateBestPromotion(200_000L, List.of("DRINK"), friNight).applied()).isTrue();

        // Thứ 7 lúc 01:30 + có DRINK -> áp dụng (qua đêm!)
        ZonedDateTime satAfterMidnight = ZonedDateTime.of(2026, 12, 12, 1, 30, 0, 0, vn);
        assertThat(service.evaluateBestPromotion(200_000L, List.of("DRINK"), satAfterMidnight).applied()).isTrue();

        // Thứ 7 lúc 03:00 -> ngoài khung 22:00-02:00 -> không áp dụng
        ZonedDateTime sat3am = ZonedDateTime.of(2026, 12, 12, 3, 0, 0, 0, vn);
        assertThat(service.evaluateBestPromotion(200_000L, List.of("DRINK"), sat3am).applied()).isFalse();

        // Đúng giờ nhưng giỏ chỉ có MAIN (không có DRINK) -> không áp dụng
        assertThat(service.evaluateBestPromotion(200_000L, List.of("MAIN"), friNight).applied()).isFalse();
    }

    @Test
    void pnlReport_countsOnlyFinalPayslipsAndIncludesRefundedCogsAndExcludesCancelledFromVoidLoss() {
        UUID paidOrderId = UUID.randomUUID();
        UUID refundedOrderId = UUID.randomUUID();
        UUID cancelledOrderId = UUID.randomUUID();
        UUID dishId = UUID.randomUUID();
        UUID portionM = UUID.randomUUID();
        UUID portionL = UUID.randomUUID();
        UUID invId = UUID.randomUUID();

        BillEntity paidBill = BillEntity.builder()
                .id(UUID.randomUUID()).orderId(paidOrderId).status("PAID")
                .subtotal(200_000L).discountAmount(0L).finalAmount(200_000L).build();
        BillEntity refundedBill = BillEntity.builder()
                .id(UUID.randomUUID()).orderId(refundedOrderId).status("REFUNDED")
                .subtotal(100_000L).finalAmount(100_000L).refundAmount(100_000L).build();
        BillEntity cancelledBill = BillEntity.builder()
                .id(UUID.randomUUID()).orderId(cancelledOrderId).status("CANCELLED")
                .subtotal(500_000L).finalAmount(500_000L).refundAmount(0L).build();

        // Món có 2 portion (Size M = 30k BOM, Size L = 50k BOM) -> KHÔNG được cộng dồn thành 80k!
        InventoryItemEntity beef = InventoryItemEntity.builder()
                .id(invId).costPerUnit(100_000L).build();
        DishRecipeEntity recipeM = DishRecipeEntity.builder()
                .id(UUID.randomUUID()).dishId(dishId).portionId(portionM).inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.300")).wastageRate(BigDecimal.ZERO).build();
        DishRecipeEntity recipeL = DishRecipeEntity.builder()
                .id(UUID.randomUUID()).dishId(dishId).portionId(portionL).inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.500")).wastageRate(BigDecimal.ZERO).build();

        OrderItemEntity soldM = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(paidOrderId).dishId(dishId).portionId(portionM)
                .quantity(2).unitPrice(100_000L).status("SERVED").build(); // 2 * 30k = 60k BOM
        OrderItemEntity refundedL = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(refundedOrderId).dishId(dishId).portionId(portionL)
                .quantity(1).unitPrice(100_000L).status("SERVED").build(); // 1 * 50k = 50k BOM

        PayslipEntity finalSlip = new PayslipEntity();
        finalSlip.setStatus("FINAL");
        finalSlip.setNetSalary(8_000_000L);
        PayslipEntity draftSlip = new PayslipEntity();
        draftSlip.setStatus("PROVISIONAL");
        draftSlip.setNetSalary(99_000_000L);

        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any()))
                .thenReturn(List.of(paidBill, refundedBill, cancelledBill));
        when(dishRecipeRepository.findAll()).thenReturn(List.of(recipeM, recipeL));
        when(inventoryItemRepository.findAll()).thenReturn(List.of(beef));
        when(orderItemRepository.findByOrderIdIn(any())).thenReturn(List.of(soldM, refundedL));
        when(kitchenWastageRepository.findByApprovedAtGreaterThanEqualOrderByApprovedAtDesc(any())).thenReturn(List.of());
        when(payslipRepository.findByMonthOrderByStaffNameAsc(any())).thenReturn(List.of(finalSlip, draftSlip));
        when(expenseRepository.findByPeriodMonthInOrderByPeriodMonthDescCreatedAtDesc(any())).thenReturn(List.of());

        AdminFinanceBcgDtos.PnlReportResponse pnl = newFinanceService().getPnlReport("month");
        assertThat(pnl.netRevenueVnd()).isEqualTo(200_000L);
        // COGS = 60k (2x Size M) + 50k (1x Size L refunded) = 110k (KHÔNG double-count 2 portions!)
        assertThat(pnl.cogsBomVnd()).isEqualTo(110_000L);
        // voidBillLoss chỉ tính REFUNDED 100k, KHÔNG cộng CANCELLED 500k
        assertThat(pnl.wastageAndVoidLossVnd()).isEqualTo(100_000L);
        // laborCost chỉ tính FINAL 8M, bỏ qua PROVISIONAL 99M
        assertThat(pnl.laborCostVnd()).isEqualTo(8_000_000L);
    }

    @Test
    void validation_rejectsInvalidPeriodAndExpenseCategoryAndPromotionTypes() {
        AdminFinanceBcgService fin = newFinanceService();
        assertThatThrownBy(() -> fin.getPnlReport("invalid_period"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThatThrownBy(() -> fin.createExpense(
                new AdminFinanceBcgDtos.CreateExpenseRequest("2026-12", "INVALID_CAT", "Test", 100_000L, null),
                UUID.randomUUID()
        )).isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        AdminPromotionService promo = newPromoService();
        when(promotionRepository.findByCodeIgnoreCase("BAD1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> promo.createPromotion(
                new AdminPromotionDtos.UpsertPromotionRequest(
                        "BAD1", "Bad", "UNKNOWN_TYPE", "PERCENT", 10L, 0L, null, null,
                        null, null, List.of("MON"), List.of(), null, null, true),
                UUID.randomUUID()
        )).isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void bcgMatrix_usesPaidBillsOnlyAndMarksEstimatedBom() {
        UUID dishWithBom = UUID.randomUUID();
        UUID dishNoBom = UUID.randomUUID();
        UUID invId = UUID.randomUUID();

        DishEntity d1 = DishEntity.builder().id(dishWithBom).name("Phở Bò").category("MAIN").price(100_000L).build();
        DishEntity d2 = DishEntity.builder().id(dishNoBom).name("Trà Đá").category("DRINK").price(20_000L).build();
        InventoryItemEntity beef = InventoryItemEntity.builder().id(invId).costPerUnit(100_000L).build();
        DishRecipeEntity r1 = DishRecipeEntity.builder()
                .id(UUID.randomUUID()).dishId(dishWithBom).portionId(UUID.randomUUID())
                .inventoryItemId(invId).quantityRequired(new BigDecimal("0.300")).wastageRate(BigDecimal.ZERO).build();
        DishRecipeEntity r2 = DishRecipeEntity.builder()
                .id(UUID.randomUUID()).dishId(dishWithBom).portionId(UUID.randomUUID())
                .inventoryItemId(invId).quantityRequired(new BigDecimal("0.500")).wastageRate(BigDecimal.ZERO).build();

        when(dishRepository.findAll()).thenReturn(List.of(d1, d2));
        when(dishRecipeRepository.findAll()).thenReturn(List.of(r1, r2));
        when(inventoryItemRepository.findAll()).thenReturn(List.of(beef));
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());

        AdminFinanceBcgDtos.BcgMatrixResponse bcg = newFinanceService().getBcgMatrix(30);
        assertThat(bcg.dishes()).hasSize(2);
        var pho = bcg.dishes().stream().filter(d -> d.dishId().equals(dishWithBom)).findFirst().orElseThrow();
        var tea = bcg.dishes().stream().filter(d -> d.dishId().equals(dishNoBom)).findFirst().orElseThrow();
        // Không cộng dồn 2 portion (30k + 50k = 80k) -> chọn portion cơ sở 30k
        assertThat(pho.bomUnitCostVnd()).isEqualTo(30_000L);
        assertThat(pho.bomEstimated()).isFalse();
        // Fallback thống nhất 30% -> 20,000 * 0.30 = 6,000 VND
        assertThat(tea.bomUnitCostVnd()).isEqualTo(6_000L);
        assertThat(tea.bomEstimated()).isTrue();
    }

    @Test
    void deletePromotion_blocksHardDeleteWhenRedeemedAndWritesAuditLogWhenUnused() {
        UUID usedId = UUID.randomUUID();
        UUID unusedId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        PromotionEntity usedPromo = PromotionEntity.builder()
                .id(usedId).code("USED10").name("Đã áp dụng").budgetUsedVnd(50_000L).build();
        when(promotionRepository.findById(usedId)).thenReturn(Optional.of(usedPromo));

        AdminPromotionService service = newPromoService();
        assertThatThrownBy(() -> service.deletePromotion(usedId, actorId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        verify(promotionRepository, never()).delete(usedPromo);

        PromotionEntity unusedPromo = PromotionEntity.builder()
                .id(unusedId).code("NEW10").name("Chưa dùng").budgetUsedVnd(0L).build();
        when(promotionRepository.findById(unusedId)).thenReturn(Optional.of(unusedPromo));
        when(redemptionRepository.existsByPromotionId(unusedId)).thenReturn(false);

        service.deletePromotion(unusedId, actorId);
        verify(promotionRepository).delete(unusedPromo);

        ArgumentCaptor<AdminAuditLogEntity> captor = ArgumentCaptor.forClass(AdminAuditLogEntity.class);
        verify(auditLogRepository).save(captor.capture());
        assertThat(captor.getValue().getActionType()).isEqualTo("PROMOTION_DELETED");
        assertThat(captor.getValue().getTargetId()).isEqualTo(unusedId);
    }

    @Test
    void applySuggestedPrice_recordsDishPriceUpdatedAuditLog() {
        UUID dishId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder().id(dishId).name("Bò bít tết").price(250_000L).build();
        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        DishEntity updated = newFinanceService().applySuggestedPrice(dishId, 265_000L, actorId);
        assertThat(updated.getPrice()).isEqualTo(265_000L);

        ArgumentCaptor<AdminAuditLogEntity> captor = ArgumentCaptor.forClass(AdminAuditLogEntity.class);
        verify(auditLogRepository).save(captor.capture());
        assertThat(captor.getValue().getActionType()).isEqualTo("DISH_PRICE_UPDATED");
        assertThat(captor.getValue().getTargetId()).isEqualTo(dishId);
        assertThat(captor.getValue().getReason()).contains("250000").contains("265000");
    }

    @Test
    void bcgMatrix_avgPopularityExcludesZeroSoldDishes() {
        UUID orderId = UUID.randomUUID();
        UUID hotDish = UUID.randomUUID();
        UUID slowDish = UUID.randomUUID();
        UUID zeroDish1 = UUID.randomUUID();
        UUID zeroDish2 = UUID.randomUUID();

        List<DishEntity> dishes = List.of(
                DishEntity.builder().id(hotDish).name("Món hot").category("MAIN").price(100_000L).build(),
                DishEntity.builder().id(slowDish).name("Món chậm").category("MAIN").price(100_000L).build(),
                DishEntity.builder().id(zeroDish1).name("Chưa bán 1").category("MAIN").price(100_000L).build(),
                DishEntity.builder().id(zeroDish2).name("Chưa bán 2").category("MAIN").price(100_000L).build()
        );
        BillEntity paidBill = BillEntity.builder().id(UUID.randomUUID()).orderId(orderId).status("PAID").build();
        List<OrderItemEntity> items = List.of(
                OrderItemEntity.builder().id(UUID.randomUUID()).orderId(orderId).dishId(hotDish).quantity(20).unitPrice(100_000L).status("SERVED").build(),
                OrderItemEntity.builder().id(UUID.randomUUID()).orderId(orderId).dishId(slowDish).quantity(4).unitPrice(100_000L).status("SERVED").build()
        );

        when(dishRepository.findAll()).thenReturn(dishes);
        when(dishRecipeRepository.findAll()).thenReturn(List.of());
        when(billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of(paidBill));
        when(orderItemRepository.findByOrderIdIn(any())).thenReturn(items);

        AdminFinanceBcgDtos.BcgMatrixResponse bcg = newFinanceService().getBcgMatrix(30);
        // Trung bình chỉ tính trên 2 món có bán (20 và 4) => 12.0 (KHÔNG phải (20+4+0+0)/4 = 6.0)
        assertThat(bcg.avgPopularityUnits()).isEqualTo(12.0);
    }
}
