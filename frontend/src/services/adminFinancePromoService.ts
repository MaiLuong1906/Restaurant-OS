import { fetchApi } from '@/lib/api-client';
import { useAuthStore } from '@/stores/useAuthStore';

const API_BASE_URL = process.env.NEXT_PUBLIC_API_URL || 'http://localhost:8080/api/v1';

export interface PnlWaterfallLineDto {
  code: string;
  label: string;
  amountVnd: number;
  percentOfRevenue: number;
  targetPercent: number;
  status: string;
  details: string;
}

export interface OperatingExpenseDto {
  id: string;
  periodMonth: string;
  category: 'RENT' | 'UTILITIES' | 'MARKETING' | 'OTHER' | string;
  title: string;
  amountVnd: number;
  notes?: string | null;
  createdAt: string;
}

export interface PnlReportDto {
  period: string;
  periodLabel: string;
  grossRevenueVnd: number;
  discountTotalVnd: number;
  netRevenueVnd: number;
  cogsBomVnd: number;
  wastageAndVoidLossVnd: number;
  totalFoodCostVnd: number;
  foodCostPercent: number;
  voidLossRatioPercent: number;
  grossProfitVnd: number;
  laborCostVnd: number;
  laborCostPercent: number;
  operatingExpensesVnd: number;
  ebitdaVnd: number;
  ebitdaPercent: number;
  completedBillsCount: number;
  waterfall: PnlWaterfallLineDto[];
  expenses: OperatingExpenseDto[];
}

export interface BcgDishAnalyticsDto {
  dishId: string;
  dishName: string;
  category: string;
  sellingPriceVnd: number;
  bomUnitCostVnd: number;
  unitProfitVnd: number;
  marginPercent: number;
  unitsSold: number;
  totalRevenueVnd: number;
  totalProfitVnd: number;
  quadrant: 'STARS' | 'CASH_COWS' | 'PUZZLES' | 'DOGS' | string;
  recommendation: string;
  suggestedPriceVnd: number;
  bomEstimated?: boolean;
}

export interface BcgMatrixDto {
  lookbackDays: number;
  avgPopularityUnits: number;
  avgMarginPercent: number;
  starsCount: number;
  cashCowsCount: number;
  puzzlesCount: number;
  dogsCount: number;
  dishes: BcgDishAnalyticsDto[];
}

export interface PromotionDto {
  id: string;
  code: string;
  name: string;
  campaignType: 'HAPPY_HOUR' | 'CART_DISCOUNT' | 'COMBO_DEAL' | string;
  discountType: 'PERCENT' | 'FIXED_VND' | string;
  discountValue: number;
  minOrderVnd: number;
  maxDiscountVnd?: number | null;
  budgetCapVnd?: number | null;
  budgetUsedVnd: number;
  startTime?: string | null;
  endTime?: string | null;
  activeDaysJson: string;
  targetCategoriesJson: string;
  validFrom?: string | null;
  validTo?: string | null;
  isActive: boolean;
  createdAt: string;
}

export const adminFinancePromoService = {
  getPnlReport(period: 'month' | 'quarter' | 'year' = 'month'): Promise<PnlReportDto> {
    return fetchApi<PnlReportDto>(`/admin/finance/pnl?period=${period}`);
  },

  async downloadPnlCsv(period: 'month' | 'quarter' | 'year' = 'month'): Promise<void> {
    const token = useAuthStore.getState().getAccessToken();
    const res = await fetch(`${API_BASE_URL}/admin/finance/pnl/export?period=${period}`, {
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    });
    if (!res.ok) throw new Error('Không thể xuất báo cáo CSV.');
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `pnl-${period}.csv`;
    a.click();
    URL.revokeObjectURL(url);
  },

  createExpense(payload: {
    periodMonth: string;
    category: string;
    title: string;
    amountVnd: number;
    notes?: string;
  }): Promise<OperatingExpenseDto> {
    return fetchApi<OperatingExpenseDto>('/admin/finance/expenses', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  deleteExpense(id: string): Promise<void> {
    return fetchApi<void>(`/admin/finance/expenses/${id}`, { method: 'DELETE' });
  },

  getBcgMatrix(days = 30): Promise<BcgMatrixDto> {
    return fetchApi<BcgMatrixDto>(`/admin/analytics/bcg?days=${days}`);
  },

  applySuggestedPrice(dishId: string, newPriceVnd: number): Promise<unknown> {
    return fetchApi<unknown>(`/admin/analytics/bcg/dishes/${dishId}/apply-price`, {
      method: 'PATCH',
      body: JSON.stringify({ newPriceVnd }),
    });
  },

  listPromotions(): Promise<PromotionDto[]> {
    return fetchApi<PromotionDto[]>('/admin/promotions');
  },

  createPromotion(payload: {
    code: string;
    name: string;
    campaignType: string;
    discountType: string;
    discountValue: number;
    minOrderVnd?: number;
    maxDiscountVnd?: number | null;
    budgetCapVnd?: number | null;
    startTime?: string | null;
    endTime?: string | null;
    activeDays?: string[];
    targetCategories?: string[];
    validFrom?: string | null;
    validTo?: string | null;
  }): Promise<PromotionDto> {
    return fetchApi<PromotionDto>('/admin/promotions', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  updatePromotion(
    id: string,
    payload: {
      code: string;
      name: string;
      campaignType: string;
      discountType: string;
      discountValue: number;
      minOrderVnd?: number;
      maxDiscountVnd?: number | null;
      budgetCapVnd?: number | null;
      startTime?: string | null;
      endTime?: string | null;
      activeDays?: string[];
      targetCategories?: string[];
      validFrom?: string | null;
      validTo?: string | null;
      isActive?: boolean;
    }
  ): Promise<PromotionDto> {
    return fetchApi<PromotionDto>(`/admin/promotions/${id}`, {
      method: 'PUT',
      body: JSON.stringify(payload),
    });
  },

  evaluatePromotion(
    orderSubtotalVnd: number,
    categories: string[] = []
  ): Promise<{
    applied: boolean;
    promotionId?: string | null;
    promotionCode?: string | null;
    promotionName?: string | null;
    discountAmountVnd: number;
    finalSubtotalVnd: number;
  }> {
    return fetchApi('/admin/promotions/evaluate', {
      method: 'POST',
      body: JSON.stringify({ orderSubtotalVnd, categories }),
    });
  },

  togglePromotion(id: string): Promise<PromotionDto> {
    return fetchApi<PromotionDto>(`/admin/promotions/${id}/toggle`, { method: 'PATCH' });
  },

  deletePromotion(id: string): Promise<void> {
    return fetchApi<void>(`/admin/promotions/${id}`, { method: 'DELETE' });
  },
};
