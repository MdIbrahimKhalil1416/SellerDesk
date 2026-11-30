import type { ExpenseCategory } from './expense'

/**
 * Mirrors the profit DTOs (docs/API.md §9c, docs/modules/PROFIT.md §7.2). Money in poisha (signed:
 * a loss is negative); margins in basis points (10000 = 100 %), null without revenue.
 */

export interface CountAndRevenue {
  count: number
  revenue: number
}

export interface ProfitSummary {
  from: string
  to: string
  computedAt: string
  /** The range includes today, which is not finished yet. */
  partial: boolean
  revenue: number
  costOfGoods: number
  grossProfit: number
  grossMarginBasisPoints: number | null
  courierCharges: number
  codFees: number
  returnFees: number
  damagedCost: number
  missingCost: number
  expenses: number
  netProfit: number
  includedOrders: number
  excludedOrders: { count: number; revenue: number; costUnknown: CountAndRevenue; feesUnknown: CountAndRevenue }
  includedReturns: number
  excludedReturns: { count: number; lossNotEntered: number; costUnknown: number }
  pendingReturns: number
  afterDeliveryReturns: { count: number; units: number }
}

export type MarginLevel = 'product' | 'variant'
export type MarginSort = 'grossProfit' | 'revenue' | 'margin'

export interface ProductMarginRow {
  productId: string
  variantId: string | null
  name: string
  variantName: string | null
  sku: string | null
  quantity: number
  revenue: number
  cost: number
  grossProfit: number
  marginBasisPoints: number | null
}

export interface UncostedRow {
  productId: string
  variantId: string | null
  name: string
  variantName: string | null
  sku: string | null
  excludedUnits: number
  excludedRevenue: number
}

export interface ProductMargins {
  from: string
  to: string
  computedAt: string
  level: MarginLevel
  sort: MarginSort
  rows: ProductMarginRow[]
  uncosted: UncostedRow[]
}

export interface CategoryTotal {
  category: ExpenseCategory
  total: number
  count: number
}

export interface ExpensesByCategory {
  from: string
  to: string
  computedAt: string
  categories: CategoryTotal[]
  total: number
  count: number
}

export type ExcludedReason = 'COST_UNKNOWN' | 'FEES_UNKNOWN'

export interface ExcludedOrderRow {
  orderId: string
  orderNumber: string
  deliveredAt: string
  total: number
  reasons: ExcludedReason[]
}

export interface ExcludedOrderPage {
  from: string
  to: string
  computedAt: string
  content: ExcludedOrderRow[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}
