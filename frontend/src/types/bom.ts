export type BomStockStatus = 'ok' | 'low' | 'out';

export interface BomIngredientDto {
  recipeId: string;
  inventoryItemId: string;
  inventoryCode: string | null;
  inventoryName: string;
  unit: string;
  quantityRequired: number;
  wastageRate: number;
  effectiveQuantity: number;
  costPerUnit: number;
  lineCost: number;
  currentStock: number;
  minimumThreshold: number;
  stockStatus: BomStockStatus;
  maxServingsFromIngredient: number;
}

export interface DishBomResponse {
  dishId: string;
  dishName: string;
  dishPrice: number;
  isAvailable: boolean;
  isCombo: boolean;
  autoStockoutLock: boolean;
  ingredients: BomIngredientDto[];
  totalCostVnd: number;
  grossProfitVnd: number;
  foodCostPercent: number;
  maxAvailableServings: number | null;
  hasLowStockWarning: boolean;
  updatedAt: string | null;
}

export interface BomIngredientInput {
  inventoryItemId: string;
  quantityRequired: number;
  wastageRate: number;
}

export interface UpdateDishBomRequest {
  autoStockoutLock: boolean;
  ingredients: BomIngredientInput[];
}

export interface UpdateInventoryThresholdRequest {
  minimumThreshold: number;
}

export interface InventoryThresholdResponse {
  inventoryItemId: string;
  name: string;
  unit: string;
  currentStock: number;
  minimumThreshold: number;
  stockStatus: BomStockStatus;
  updatedAt: string;
}

export interface BomEditableRow {
  inventoryItemId: string;
  quantityRequired: number;
  wastageRate: number;
}

export interface DishAvailabilityRealtimeEvent {
  dishId: string;
  isAvailable: boolean;
  soldOutReason: string | null;
  timestamp: string;
}

export interface InventoryStockRealtimeEvent {
  inventoryItemId: string;
  currentStock: number;
  minimumThreshold: number;
  stockStatus: BomStockStatus;
  timestamp: string;
}
