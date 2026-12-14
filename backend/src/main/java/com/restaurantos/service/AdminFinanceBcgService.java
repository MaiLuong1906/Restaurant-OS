package com.restaurantos.service;

import com.restaurantos.dto.admin.AdminFinanceBcgDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.BillEntity;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.OperatingExpenseEntity;
import com.restaurantos.entity.OrderItemEntity;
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
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Báo cáo Tài chính P&L (UC_OWN_06) & Phân tích Ma trận thực đơn BCG (UC_OWN_07).
 * Toàn bộ tiền tệ là số nguyên VND (Long).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminFinanceBcgService {

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final double FALLBACK_FOOD_COST_RATIO = 0.30;
    private static final Set<String> VALID_PERIODS = Set.of("month", "quarter", "year");
    private static final Set<String> VALID_EXPENSE_CATEGORIES = Set.of("RENT", "UTILITIES", "MARKETING", "OTHER");

    // Ngưỡng định mức P&L chuẩn ngành F&B full-service (% trên doanh thu thuần)
    private static final double TARGET_FOOD_COST_PCT = 32.0;
    private static final double TARGET_LABOR_COST_PCT = 26.0;
    private static final double TARGET_RENT_COST_PCT = 10.0;
    private static final double TARGET_UTILITIES_COST_PCT = 4.5;
    private static final double TARGET_MARKETING_OTHER_PCT = 5.0;

    private final BillRepository billRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final DishRepository dishRepository;
    private final DishRecipeRepository dishRecipeRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final KitchenWastageRepository kitchenWastageRepository;
    private final PayslipRepository payslipRepository;
    private final OperatingExpenseRepository expenseRepository;
    private final AdminAuditLogRepository auditLogRepository;

    private record BomCostIndex(
            Map<String, Long> byDishAndPortion, // "dishId|portionId"
            Map<UUID, Long> sharedByDish,       // portionId == null
            Map<UUID, Long> fallbackPortionByDish // min cost across portions when no shared recipe
    ) {
        Long resolveForItem(UUID dishId, UUID portionId) {
            if (dishId == null) return null;
            if (portionId != null) {
                Long exact = byDishAndPortion.get(dishId + "|" + portionId);
                if (exact != null) return exact;
            }
            Long shared = sharedByDish.get(dishId);
            if (shared != null) return shared;
            return fallbackPortionByDish.get(dishId);
        }

        Long resolveDefaultForDish(UUID dishId) {
            if (dishId == null) return null;
            Long shared = sharedByDish.get(dishId);
            if (shared != null) return shared;
            return fallbackPortionByDish.get(dishId);
        }
    }

    public String validatePeriod(String periodParam) {
        String normalized = (periodParam == null || periodParam.isBlank())
                ? "month"
                : periodParam.trim().toLowerCase(Locale.ROOT);
        if (!VALID_PERIODS.contains(normalized)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Kỳ báo cáo không hợp lệ (chỉ chấp nhận month, quarter, year): " + periodParam);
        }
        return normalized;
    }

    @Transactional(readOnly = true)
    public AdminFinanceBcgDtos.PnlReportResponse getPnlReport(String periodParam) {
        String period = validatePeriod(periodParam);
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        YearMonth currentYm = YearMonth.from(today);

        LocalDate startDate;
        String periodLabel;
        List<String> monthsInPeriod = new ArrayList<>();

        switch (period) {
            case "quarter" -> {
                int qStartMonth = ((today.getMonthValue() - 1) / 3) * 3 + 1;
                startDate = LocalDate.of(today.getYear(), qStartMonth, 1);
                periodLabel = "Quý " + (((qStartMonth - 1) / 3) + 1) + "/" + today.getYear();
                for (int m = qStartMonth; m <= today.getMonthValue(); m++) {
                    monthsInPeriod.add(YearMonth.of(today.getYear(), m).toString());
                }
            }
            case "year" -> {
                startDate = LocalDate.of(today.getYear(), 1, 1);
                periodLabel = "Năm " + today.getYear();
                for (int m = 1; m <= today.getMonthValue(); m++) {
                    monthsInPeriod.add(YearMonth.of(today.getYear(), m).toString());
                }
            }
            default -> {
                startDate = today.withDayOfMonth(1);
                periodLabel = "Tháng " + currentYm.getMonthValue() + "/" + currentYm.getYear();
                monthsInPeriod.add(currentYm.toString());
            }
        }

        Instant from = startDate.atStartOfDay(RESTAURANT_ZONE).toInstant();
        Instant to = Instant.now();

        List<BillEntity> bills = billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(from, to);
        List<BillEntity> paidBills = bills.stream().filter(b -> "PAID".equalsIgnoreCase(b.getStatus())).toList();
        List<BillEntity> refundedBills = bills.stream().filter(b -> "REFUNDED".equalsIgnoreCase(b.getStatus())).toList();

        long grossRevenue = paidBills.stream().mapToLong(b -> safeLong(b.getSubtotal())).sum();
        long discountTotal = paidBills.stream().mapToLong(b -> safeLong(b.getDiscountAmount())).sum();
        long netRevenue = paidBills.stream().mapToLong(b -> safeLong(b.getFinalAmount())).sum();

        // Chỉ tính voidBillLoss từ hóa đơn đã hoàn tiền (REFUNDED); hóa đơn CANCELLED chưa thu tiền không cộng khống vào lỗ
        long voidBillLoss = refundedBills.stream()
                .mapToLong(b -> safeLong(b.getRefundAmount()) > 0 ? safeLong(b.getRefundAmount()) : safeLong(b.getFinalAmount()))
                .sum();

        // Tính COGS theo BOM cho cả hóa đơn PAID và REFUNDED (vì nguyên liệu đã chế biến thực tế), key theo (dishId, portionId)
        BomCostIndex bomIndex = computeBomCostIndex();
        Set<UUID> cookedOrderIds = bills.stream()
                .filter(b -> "PAID".equalsIgnoreCase(b.getStatus()) || "REFUNDED".equalsIgnoreCase(b.getStatus()))
                .map(BillEntity::getOrderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<OrderItemEntity> cookedItems = cookedOrderIds.isEmpty()
                ? List.of()
                : orderItemRepository.findByOrderIdIn(cookedOrderIds).stream()
                        .filter(oi -> !"REJECTED".equalsIgnoreCase(oi.getStatus()))
                        .toList();

        long cogsBom = 0L;
        for (OrderItemEntity oi : cookedItems) {
            int qty = oi.getQuantity() != null ? oi.getQuantity() : 0;
            Long bomCost = bomIndex.resolveForItem(oi.getDishId(), oi.getPortionId());
            long dishBomCost = bomCost != null
                    ? bomCost
                    : Math.round(safeLong(oi.getUnitPrice()) * FALLBACK_FOOD_COST_RATIO);
            cogsBom += dishBomCost * qty;
        }

        long kitchenWastageLoss = kitchenWastageRepository
                .findByApprovedAtGreaterThanEqualOrderByApprovedAtDesc(from).stream()
                .mapToLong(w -> safeLong(w.getCostLoss()))
                .sum();

        long wastageAndVoidLoss = kitchenWastageLoss + voidBillLoss;
        long totalFoodCost = cogsBom + kitchenWastageLoss;
        long grossProfit = netRevenue - totalFoodCost;

        // Chỉ hạch toán chi phí nhân công từ các phiếu lương ĐÃ CHỐT FINAL (không tính nháp PROVISIONAL)
        long laborCost = 0L;
        for (String m : monthsInPeriod) {
            laborCost += payslipRepository.findByMonthOrderByStaffNameAsc(m).stream()
                    .filter(p -> "FINAL".equalsIgnoreCase(p.getStatus()))
                    .mapToLong(p -> safeLong(p.getNetSalary()))
                    .sum();
        }

        // Chi phí vận hành cố định (mặt bằng, điện nước, marketing...)
        List<OperatingExpenseEntity> expenses = expenseRepository
                .findByPeriodMonthInOrderByPeriodMonthDescCreatedAtDesc(monthsInPeriod);
        long rentCost = sumByCategory(expenses, "RENT");
        long utilitiesCost = sumByCategory(expenses, "UTILITIES");
        long marketingCost = sumByCategory(expenses, "MARKETING");
        long otherCost = sumByCategory(expenses, "OTHER");
        long totalOpex = rentCost + utilitiesCost + marketingCost + otherCost;

        long ebitda = grossProfit - laborCost - totalOpex;

        double foodCostPct = pct(totalFoodCost, netRevenue);
        double voidRatioPct = pct(wastageAndVoidLoss, netRevenue + voidBillLoss);
        double laborPct = pct(laborCost, netRevenue);
        double ebitdaPct = pct(ebitda, netRevenue);

        List<AdminFinanceBcgDtos.PnlWaterfallLine> waterfall = List.of(
                new AdminFinanceBcgDtos.PnlWaterfallLine(
                        "NET_REVENUE", "1. Doanh thu thuần F&B (Net Revenue)", netRevenue, 100.0, 100.0, "BENCHMARK",
                        paidBills.size() + " hóa đơn đã thu · Giảm giá: " + discountTotal + " VND"),
                new AdminFinanceBcgDtos.PnlWaterfallLine(
                        "FOOD_COST", "2. Giá vốn nguyên liệu BOM & Hao hụt bếp (COGS)", totalFoodCost, foodCostPct, TARGET_FOOD_COST_PCT,
                        foodCostPct <= TARGET_FOOD_COST_PCT ? "TỐT (DƯỚI TARGET)" : "VƯỢT ĐỊNH MỨC",
                        "BOM tiêu hao: " + cogsBom + " VND · Hao hụt bếp: " + kitchenWastageLoss + " VND"),
                new AdminFinanceBcgDtos.PnlWaterfallLine(
                        "LABOR", "3. Chi phí nhân công & Quỹ Tip (Labor - FINAL)", laborCost, laborPct, TARGET_LABOR_COST_PCT,
                        laborPct <= TARGET_LABOR_COST_PCT ? "TỐT (DƯỚI TARGET)" : "CAO HƠN TARGET",
                        "Tổng hợp từ bảng lương đã chốt FINAL kỳ " + periodLabel),
                new AdminFinanceBcgDtos.PnlWaterfallLine(
                        "RENT", "4. Chi phí thuê mặt bằng", rentCost, pct(rentCost, netRevenue), TARGET_RENT_COST_PCT,
                        pct(rentCost, netRevenue) <= TARGET_RENT_COST_PCT ? "CHUẨN ĐỊNH MỨC" : "CẦN LƯU Ý", "Chi phí cố định mặt bằng"),
                new AdminFinanceBcgDtos.PnlWaterfallLine(
                        "UTILITIES", "5. Điện, nước, gas bếp", utilitiesCost, pct(utilitiesCost, netRevenue), TARGET_UTILITIES_COST_PCT,
                        pct(utilitiesCost, netRevenue) <= TARGET_UTILITIES_COST_PCT ? "TIẾT KIỆM" : "VƯỢT TARGET", "Chi phí tiện ích vận hành"),
                new AdminFinanceBcgDtos.PnlWaterfallLine(
                        "MARKETING_OTHER", "6. Marketing & vận hành phụ trợ", marketingCost + otherCost,
                        pct(marketingCost + otherCost, netRevenue), TARGET_MARKETING_OTHER_PCT,
                        pct(marketingCost + otherCost, netRevenue) <= TARGET_MARKETING_OTHER_PCT ? "TỐT" : "VƯỢT TARGET",
                        "Marketing: " + marketingCost + " VND · Khác: " + otherCost + " VND")
        );

        List<AdminFinanceBcgDtos.OperatingExpenseDto> expenseDtos = expenses.stream()
                .map(e -> new AdminFinanceBcgDtos.OperatingExpenseDto(
                        e.getId(), e.getPeriodMonth(), e.getCategory(), e.getTitle(), e.getAmountVnd(), e.getNotes(), e.getCreatedAt()))
                .toList();

        return new AdminFinanceBcgDtos.PnlReportResponse(
                period, periodLabel, grossRevenue, discountTotal, netRevenue, cogsBom, wastageAndVoidLoss,
                totalFoodCost, foodCostPct, voidRatioPct, grossProfit, laborCost, laborPct, totalOpex,
                ebitda, ebitdaPct, paidBills.size(), waterfall, expenseDtos
        );
    }

    @Transactional
    public AdminFinanceBcgDtos.OperatingExpenseDto createExpense(
            AdminFinanceBcgDtos.CreateExpenseRequest request,
            UUID actorId
    ) {
        String month = request.periodMonth() != null ? request.periodMonth().trim() : "";
        if (!month.matches("^\\d{4}-(0[1-9]|1[0-2])$")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Kỳ tháng phải đúng định dạng YYYY-MM (ví dụ 2026-12).");
        }
        String category = request.category() != null ? request.category().trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_EXPENSE_CATEGORIES.contains(category)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Danh mục chi phí không hợp lệ (chỉ chấp nhận RENT, UTILITIES, MARKETING, OTHER): " + request.category());
        }

        Instant now = Instant.now();
        OperatingExpenseEntity saved = expenseRepository.save(OperatingExpenseEntity.builder()
                .id(UUID.randomUUID())
                .periodMonth(month)
                .category(category)
                .title(request.title().trim())
                .amountVnd(request.amountVnd())
                .notes(request.notes() != null ? request.notes().trim() : null)
                .createdBy(actorId)
                .createdAt(now)
                .updatedAt(now)
                .build());
        return new AdminFinanceBcgDtos.OperatingExpenseDto(
                saved.getId(), saved.getPeriodMonth(), saved.getCategory(), saved.getTitle(),
                saved.getAmountVnd(), saved.getNotes(), saved.getCreatedAt());
    }

    @Transactional
    public void deleteExpense(UUID id) {
        if (!expenseRepository.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy khoản chi phí.");
        }
        expenseRepository.deleteById(id);
    }

    public String exportPnlCsv(String periodParam) {
        AdminFinanceBcgDtos.PnlReportResponse r = getPnlReport(periodParam);
        StringBuilder sb = new StringBuilder();
        sb.append("Hang muc,So tien (VND),Ty trong (%),Muc tieu (%),Danh gia\n");
        for (AdminFinanceBcgDtos.PnlWaterfallLine line : r.waterfall()) {
            sb.append('"').append(line.label().replace("\"", "\"\"")).append('"').append(',')
                    .append(line.amountVnd()).append(',')
                    .append(line.percentOfRevenue()).append(',')
                    .append(line.targetPercent()).append(',')
                    .append('"').append(line.status()).append('"').append('\n');
        }
        sb.append("\"Loi nhuan gop (Gross Profit)\",").append(r.grossProfitVnd()).append(",,,\n");
        sb.append("\"Loi nhuan EBITDA\",").append(r.ebitdaVnd()).append(',').append(r.ebitdaPercent()).append(",,\n");
        return sb.toString();
    }

    /**
     * UC_OWN_07: Phân tích Ma trận Thực đơn BCG (Stars / Cash Cows / Puzzles / Dogs)
     * dựa trên sản lượng bán thực tế từ các hóa đơn ĐÃ THANH TOÁN (PAID) và biên lợi nhuận từ BOM (key theo portion).
     */
    @Transactional(readOnly = true)
    public AdminFinanceBcgDtos.BcgMatrixResponse getBcgMatrix(int lookbackDays) {
        int days = Math.max(7, Math.min(lookbackDays, 365));
        Instant from = LocalDate.now(RESTAURANT_ZONE).minusDays(days).atStartOfDay(RESTAURANT_ZONE).toInstant();
        Instant now = Instant.now();

        List<DishEntity> allDishes = dishRepository.findAll();
        BomCostIndex bomIndex = computeBomCostIndex();

        // Chỉ tính sản lượng từ các đơn thuộc hóa đơn đã thanh toán PAID (đồng nhất tuyệt đối với P&L)
        Set<UUID> paidOrderIds = billRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(from, now).stream()
                .filter(b -> "PAID".equalsIgnoreCase(b.getStatus()))
                .map(BillEntity::getOrderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        List<OrderItemEntity> items = paidOrderIds.isEmpty()
                ? List.of()
                : orderItemRepository.findByOrderIdIn(paidOrderIds).stream()
                        .filter(oi -> !"REJECTED".equalsIgnoreCase(oi.getStatus()))
                        .toList();

        Map<UUID, Integer> soldUnitsByDish = new HashMap<>();
        Map<UUID, Long> revenueByDish = new HashMap<>();
        for (OrderItemEntity oi : items) {
            int qty = oi.getQuantity() != null ? oi.getQuantity() : 0;
            long rev = safeLong(oi.getUnitPrice()) * qty;
            soldUnitsByDish.merge(oi.getDishId(), qty, Integer::sum);
            revenueByDish.merge(oi.getDishId(), rev, Long::sum);
        }

        if (allDishes.isEmpty()) {
            return new AdminFinanceBcgDtos.BcgMatrixResponse(days, 0.0, 0.0, 0, 0, 0, 0, List.of());
        }

        // Tính ngưỡng phổ biến trung bình CHỈ trên các món có phát sinh lượt bán (> 0) để tránh món 0 suất kéo tụt ngưỡng
        double avgPopularity = allDishes.stream()
                .mapToInt(d -> soldUnitsByDish.getOrDefault(d.getId(), 0))
                .filter(sold -> sold > 0)
                .average()
                .orElse(0.0);

        List<Double> margins = allDishes.stream().map(d -> {
            long price = safeLong(d.getPrice());
            Long resolvedBom = bomIndex.resolveDefaultForDish(d.getId());
            long bomCost = resolvedBom != null ? resolvedBom : Math.round(price * FALLBACK_FOOD_COST_RATIO);
            return price > 0 ? ((double) (price - bomCost) * 100.0) / price : 0.0;
        }).toList();
        double avgMargin = margins.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);

        List<AdminFinanceBcgDtos.BcgDishAnalyticsDto> analytics = allDishes.stream().map(d -> {
            long price = safeLong(d.getPrice());
            Long resolvedBom = bomIndex.resolveDefaultForDish(d.getId());
            boolean bomEstimated = resolvedBom == null;
            long bomCost = !bomEstimated ? resolvedBom : Math.round(price * FALLBACK_FOOD_COST_RATIO);
            long unitProfit = price - bomCost;
            double marginPct = price > 0 ? Math.round(((double) unitProfit * 1000.0) / price) / 10.0 : 0.0;
            int sold = soldUnitsByDish.getOrDefault(d.getId(), 0);
            long totalRev = revenueByDish.getOrDefault(d.getId(), 0L);
            long totalProfit = unitProfit * sold;

            boolean highPop = sold >= avgPopularity && sold > 0;
            boolean highMargin = marginPct >= avgMargin;

            String quadrant;
            String recommendation;
            long suggestedPrice;

            if (highPop && highMargin) {
                quadrant = "STARS";
                recommendation = "Giữ nguyên chất lượng & ưu tiên hiển thị đầu thực đơn QR";
                suggestedPrice = price;
            } else if (highPop) {
                quadrant = "CASH_COWS";
                recommendation = "Tăng nhẹ giá bán (+5%) hoặc tối ưu định lượng BOM để cải thiện biên lãi";
                suggestedPrice = roundToThousand(Math.round(price * 1.05));
            } else if (highMargin) {
                quadrant = "PUZZLES";
                recommendation = "Đẩy mạnh quảng bá, ghép Combo Happy Hour hoặc nâng cấp ảnh món";
                suggestedPrice = roundToThousand(Math.round(price * 0.95));
            } else {
                quadrant = "DOGS";
                recommendation = "Cân nhắc loại bỏ khỏi thực đơn hoặc tái thiết kế công thức để giải phóng tồn kho";
                suggestedPrice = price;
            }

            return new AdminFinanceBcgDtos.BcgDishAnalyticsDto(
                    d.getId(), d.getName(), d.getCategory(), price, bomCost, unitProfit, marginPct,
                    sold, totalRev, totalProfit, quadrant, recommendation, suggestedPrice, bomEstimated
            );
        })
        .sorted(Comparator.comparingLong(AdminFinanceBcgDtos.BcgDishAnalyticsDto::totalRevenueVnd).reversed())
        .toList();

        int stars = (int) analytics.stream().filter(a -> "STARS".equals(a.quadrant())).count();
        int cows = (int) analytics.stream().filter(a -> "CASH_COWS".equals(a.quadrant())).count();
        int puzzles = (int) analytics.stream().filter(a -> "PUZZLES".equals(a.quadrant())).count();
        int dogs = (int) analytics.stream().filter(a -> "DOGS".equals(a.quadrant())).count();

        return new AdminFinanceBcgDtos.BcgMatrixResponse(
                days,
                Math.round(avgPopularity * 10.0) / 10.0,
                Math.round(avgMargin * 10.0) / 10.0,
                stars, cows, puzzles, dogs, analytics
        );
    }

    @Transactional
    public DishEntity applySuggestedPrice(UUID dishId, Long newPriceVnd) {
        return applySuggestedPrice(dishId, newPriceVnd, null);
    }

    @Transactional
    public DishEntity applySuggestedPrice(UUID dishId, Long newPriceVnd, UUID actorId) {
        DishEntity dish = dishRepository.findById(dishId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy món ăn."));
        long oldPrice = safeLong(dish.getPrice());
        Instant now = Instant.now();
        dish.setPrice(newPriceVnd);
        dish.setUpdatedAt(now);
        DishEntity saved = dishRepository.save(dish);

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("DISH_PRICE_UPDATED")
                .targetType("DISH")
                .targetId(saved.getId())
                .actorId(actorId)
                .reason("Áp dụng giá đề xuất BCG cho món " + saved.getName() + ": " + oldPrice + " -> " + newPriceVnd + " VND")
                .metadata("{\"oldPriceVnd\":" + oldPrice + ",\"newPriceVnd\":" + newPriceVnd + "}")
                .createdAt(now)
                .build());
        return saved;
    }

    /**
     * Tính chi phí BOM theo cặp (dishId, portionId) để tránh cộng dồn sai khi một món có nhiều định lượng (Size M/L).
     */
    private BomCostIndex computeBomCostIndex() {
        List<DishRecipeEntity> allRecipes = dishRecipeRepository.findAll();
        if (allRecipes.isEmpty()) {
            return new BomCostIndex(Map.of(), Map.of(), Map.of());
        }
        Map<UUID, Long> itemCostMap = inventoryItemRepository.findAll().stream()
                .collect(Collectors.toMap(InventoryItemEntity::getId, i -> safeLong(i.getCostPerUnit()), (a, b) -> a));

        Map<String, BigDecimal> byPortionAcc = new HashMap<>();
        Map<UUID, BigDecimal> sharedAcc = new HashMap<>();

        for (DishRecipeEntity r : allRecipes) {
            long unitCost = itemCostMap.getOrDefault(r.getInventoryItemId(), 0L);
            BigDecimal qty = r.getQuantityRequired() != null ? r.getQuantityRequired() : BigDecimal.ZERO;
            BigDecimal wastePct = r.getWastageRate() != null ? r.getWastageRate() : BigDecimal.ZERO;
            BigDecimal effectiveQty = qty.multiply(
                    BigDecimal.ONE.add(wastePct.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP)));
            BigDecimal lineCost = effectiveQty.multiply(BigDecimal.valueOf(unitCost));

            if (r.getPortionId() != null) {
                String key = r.getDishId() + "|" + r.getPortionId();
                byPortionAcc.merge(key, lineCost, BigDecimal::add);
            } else {
                sharedAcc.merge(r.getDishId(), lineCost, BigDecimal::add);
            }
        }

        Map<String, Long> byDishAndPortion = new HashMap<>();
        Map<UUID, Long> fallbackPortionByDish = new HashMap<>();
        byPortionAcc.forEach((k, v) -> {
            long rounded = v.setScale(0, RoundingMode.HALF_UP).longValue();
            byDishAndPortion.put(k, rounded);
            UUID dishId = UUID.fromString(k.substring(0, k.indexOf('|')));
            // Chọn portion cơ sở (giá vốn thấp nhất) thay vì cộng dồn tất cả portion khi tra cứu cấp món
            fallbackPortionByDish.merge(dishId, rounded, Math::min);
        });

        Map<UUID, Long> sharedByDish = new HashMap<>();
        sharedAcc.forEach((k, v) -> sharedByDish.put(k, v.setScale(0, RoundingMode.HALF_UP).longValue()));

        return new BomCostIndex(byDishAndPortion, sharedByDish, fallbackPortionByDish);
    }

    private long sumByCategory(List<OperatingExpenseEntity> expenses, String cat) {
        return expenses.stream()
                .filter(e -> cat.equalsIgnoreCase(e.getCategory()))
                .mapToLong(e -> safeLong(e.getAmountVnd()))
                .sum();
    }

    private double pct(long part, long total) {
        if (total <= 0) return 0.0;
        return Math.round(((double) part * 1000.0) / total) / 10.0;
    }

    private long roundToThousand(long vnd) {
        return Math.max(1000L, Math.round(vnd / 1000.0) * 1000L);
    }

    private long safeLong(Long v) {
        return v != null ? v : 0L;
    }
}
