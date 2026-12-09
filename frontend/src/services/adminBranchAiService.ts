import { fetchApi } from '@/lib/api-client';
import { generateIdempotencyKey } from '@/lib/utils';

// ─── Branches & LAN Devices (UC_OWN_01) ─────────────────────────────────────

export interface BranchDto {
  id: string;
  branchCode?: string | null;
  name: string;
  brandSlogan?: string | null;
  address: string;
  phone: string;
  email?: string | null;
  vietqrBankId?: string | null;
  vietqrAccountNo?: string | null;
  vietqrAccountName?: string | null;
  defaultVatRate: number;
  defaultServiceCharge: number;
  wifiSsid?: string | null;
  latitude?: number | null;
  longitude?: number | null;
  geofenceRadiusMeters: number;
  maxTables: number;
  isActive: boolean;
  updatedAt?: string | null;
}

export interface PosDeviceDto {
  id: string;
  branchId?: string | null;
  name: string;
  deviceType: string;
  model?: string | null;
  ipAddress: string;
  port: number;
  status: string;
  paperLevelPct?: number | null;
  lastPingMs?: number | null;
  lastSeenAt?: string | null;
}

// ─── AI Demand Forecast & Auto-PO (UC_OWN_10) ───────────────────────────────

export interface IngredientForecastRowDto {
  inventoryItemId: string;
  itemName: string;
  unit: string;
  preferredSupplierId?: string | null;
  supplierName: string;
  currentStock: number;
  minThreshold: number;
  projected7DayDemand: number;
  recommendedReorderQty: number;
  unitCostVnd: number;
  estimatedReorderCostVnd: number;
  urgency: 'CRITICAL' | 'RECOMMENDED' | 'SUFFICIENT' | string;
}

export interface DemandForecastDto {
  factor: string;
  multiplier: number;
  horizonDays: number;
  itemsNeedingReorder: number;
  unassignedSupplierCount?: number;
  totalEstimatedPoVnd: number;
  items: IngredientForecastRowDto[];
}

export interface AutoPoGenerationDto {
  createdPoCount: number;
  totalAmountVnd: number;
  purchaseOrders: {
    purchaseOrderId: string;
    poCode: string;
    supplierName: string;
    itemCount: number;
    totalAmountVnd: number;
  }[];
}

// ─── AI Sentiment & Red Alert Center (UC_OWN_11) ────────────────────────────

export interface ReviewSentimentItemDto {
  id: string;
  orderId?: string | null;
  customerName: string;
  customerPhone?: string | null;
  ratingStars: number;
  foodQualityScore?: number | null;
  serviceScore?: number | null;
  comment: string;
  sentimentLabel: 'POSITIVE' | 'NEUTRAL' | 'NEGATIVE' | string;
  topics: string[];
  isRedAlert: boolean;
  managerResponse?: string | null;
  resolvedAt?: string | null;
  createdAt: string;
}

export interface SentimentDashboardDto {
  totalReviews: number;
  avgRating: number;
  positiveCount: number;
  neutralCount: number;
  negativeCount: number;
  unresolvedRedAlertsCount: number;
  topicCounts: Record<string, number>;
  reviews: ReviewSentimentItemDto[];
}

export const adminBranchAiService = {
  // Branches
  listBranches(): Promise<BranchDto[]> {
    return fetchApi<BranchDto[]>('/admin/branches');
  },

  createBranch(payload: Partial<BranchDto> & { name: string; address: string; phone: string }): Promise<BranchDto> {
    return fetchApi<BranchDto>('/admin/branches', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  updateBranch(id: string, payload: Partial<BranchDto> & { name: string; address: string; phone: string }): Promise<BranchDto> {
    return fetchApi<BranchDto>(`/admin/branches/${id}`, {
      method: 'PUT',
      body: JSON.stringify(payload),
    });
  },

  // LAN Devices
  listDevices(): Promise<PosDeviceDto[]> {
    return fetchApi<PosDeviceDto[]>('/admin/devices');
  },

  createDevice(payload: {
    branchId?: string | null;
    name: string;
    deviceType: string;
    model?: string;
    ipAddress: string;
    port?: number;
  }): Promise<PosDeviceDto> {
    return fetchApi<PosDeviceDto>('/admin/devices', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  deleteDevice(id: string): Promise<void> {
    return fetchApi<void>(`/admin/devices/${id}`, { method: 'DELETE' });
  },

  testPrintDevice(id: string): Promise<PosDeviceDto> {
    return fetchApi<PosDeviceDto>(`/admin/devices/${id}/test-print`, { method: 'POST' });
  },

  // Rule-Based Demand Forecast & Auto-PO
  getDemandForecast(factor: 'normal' | 'rain' | 'weekend' | 'holiday' = 'normal'): Promise<DemandForecastDto> {
    return fetchApi<DemandForecastDto>(`/admin/ai/demand-forecast?factor=${factor}`);
  },

  generateAutoPos(
    factor: 'normal' | 'rain' | 'weekend' | 'holiday' = 'normal',
    idempotencyKey = generateIdempotencyKey()
  ): Promise<AutoPoGenerationDto> {
    return fetchApi<AutoPoGenerationDto>(`/admin/ai/demand-forecast/generate-pos?factor=${factor}`, {
      method: 'POST',
      headers: { 'X-Idempotency-Key': idempotencyKey },
    });
  },

  // Rule-Based Sentiment & Red Alert (read-only + paginated)
  getSentimentDashboard(page = 0, size = 30): Promise<SentimentDashboardDto> {
    return fetchApi<SentimentDashboardDto>(`/admin/ai/sentiment?page=${page}&size=${size}`);
  },

  respondToReview(reviewId: string, managerResponse: string): Promise<ReviewSentimentItemDto> {
    return fetchApi<ReviewSentimentItemDto>(`/admin/ai/sentiment/${reviewId}/respond`, {
      method: 'POST',
      body: JSON.stringify({ managerResponse }),
    });
  },
};
