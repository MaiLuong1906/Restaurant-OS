package com.restaurantos.dto.admin;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTOs cho Báo cáo Tài chính P&L (UC_OWN_06) & Phân tích Ma trận thực đơn BCG (UC_OWN_07).
 */
public final class AdminFinanceBcgDtos {

    private AdminFinanceBcgDtos() {}

    public record PnlWaterfallLine(
            String code,
            String label,
            Long amountVnd,
            Double percentOfRevenue,
            Double targetPercent,
            String status,
            String details
    ) {}

    public record OperatingExpenseDto(
            UUID id,
            String periodMonth,
            String category,
            String title,
            Long amountVnd,
            String notes,
            Instant createdAt
    ) {}

    public record CreateExpenseRequest(
            @NotBlank(message = "Kỳ tháng (YYYY-MM) không được để trống")
            @Pattern(regexp = "^\\d{4}-(0[1-9]|1[0-2])$", message = "Kỳ tháng phải theo định dạng YYYY-MM (ví dụ 2026-12)")
            String periodMonth,
            @NotBlank(message = "Danh mục chi phí không được để trống")
            String category, // RENT, UTILITIES, MARKETING, OTHER
            @NotBlank(message = "Tên khoản chi không được để trống")
            String title,
            @NotNull(message = "Số tiền không được để trống")
            @Min(value = 0, message = "Số tiền không được âm")
            Long amountVnd,
            String notes
    ) {}

    public record PnlReportResponse(
            String period, // month, quarter, year
            String periodLabel,
            Long grossRevenueVnd,
            Long discountTotalVnd,
            Long netRevenueVnd,
            Long cogsBomVnd,
            Long wastageAndVoidLossVnd,
            Long totalFoodCostVnd,
            Double foodCostPercent,
            Double voidLossRatioPercent,
            Long grossProfitVnd,
            Long laborCostVnd,
            Double laborCostPercent,
            Long operatingExpensesVnd,
            Long ebitdaVnd,
            Double ebitdaPercent,
            Integer completedBillsCount,
            List<PnlWaterfallLine> waterfall,
            List<OperatingExpenseDto> expenses
    ) {}

    public record BcgDishAnalyticsDto(
            UUID dishId,
            String dishName,
            String category,
            Long sellingPriceVnd,
            Long bomUnitCostVnd,
            Long unitProfitVnd,
            Double marginPercent,
            Integer unitsSold,
            Long totalRevenueVnd,
            Long totalProfitVnd,
            String quadrant, // STARS, CASH_COWS, PUZZLES, DOGS
            String recommendation,
            Long suggestedPriceVnd,
            Boolean bomEstimated
    ) {}

    public record BcgMatrixResponse(
            Integer lookbackDays,
            Double avgPopularityUnits,
            Double avgMarginPercent,
            Integer starsCount,
            Integer cashCowsCount,
            Integer puzzlesCount,
            Integer dogsCount,
            List<BcgDishAnalyticsDto> dishes
    ) {}

    public record ApplySuggestedPriceRequest(
            @NotNull(message = "Giá mới không được để trống")
            @Min(value = 1000, message = "Giá bán tối thiểu 1.000 VND")
            Long newPriceVnd
    ) {}
}
