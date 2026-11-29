import type { Outstanding } from './cod'
import type { OrderSource } from './order'
import type { ReturnKind, ReturnReason } from './return'
import type { CourierCode } from './shipment'

/**
 * Mirrors com.sellerdesk.analytics.dto.AnalyticsResponses (docs/API.md §9b). Money in integer
 * poisha; rates in basis points (10000 = 100 %), null when there is nothing to divide by. Dates
 * are Dhaka days "YYYY-MM-DD".
 */

export type Granularity = 'DAY' | 'WEEK' | 'MONTH'

/** Both inclusive Dhaka days. */
export interface DateRange {
  from: string
  to: string
}

export interface Overview {
  from: string
  to: string
  orders: number
  sales: number
  deliveredRevenue: number
  averageOrderValue: number
  deliveryRate: number | null
  rtoRate: number | null
  courierSuccessRate: number | null
  codOutstanding: number
  lowStock: number
  outOfStock: number
  computedAt: string
}

export interface SalesBucket {
  start: string
  orders: number
  cancelled: number
  sales: number
  deliveredOrders: number
  deliveredRevenue: number
  /** The bucket contains today: not finished yet. */
  partial: boolean
}

export interface SalesTotals {
  orders: number
  cancelled: number
  sales: number
  deliveredOrders: number
  deliveredRevenue: number
  averageOrderValue: number
  returnedOrders: number
  deliveryRate: number | null
  codCollected: number
}

export interface Sales {
  from: string
  to: string
  granularity: Granularity
  buckets: SalesBucket[]
  totals: SalesTotals
  computedAt: string
}

export interface TopProduct {
  productId: string
  productName: string
  variantId: string | null
  variantName: string | null
  sku: string | null
  quantity: number
  revenue: number
  orders: number
}

export interface TopProducts {
  from: string
  to: string
  level: 'product' | 'variant'
  by: 'revenue' | 'quantity'
  rows: TopProduct[]
  computedAt: string
}

export type FunnelStatus = 'CREATED' | 'CONFIRMED' | 'PACKED' | 'SHIPPED' | 'DELIVERED'

export interface Funnel {
  from: string
  to: string
  created: number
  steps: Array<{ status: FunnelStatus; count: number; rate: number | null }>
  returned: number
  cancelledBeforeShipping: number
  stillOpen: number
  computedAt: string
}

export interface SourceRow {
  source: OrderSource
  orders: number
  sales: number
  delivered: number
  deliveryRate: number | null
}

export interface RateCount {
  count: number
  base: number
  rate: number | null
}

export interface ReasonRow {
  kind: ReturnKind
  reason: ReturnReason
  returns: number
  units: number
  damaged: number
  loss: number
}

export interface Returns {
  from: string
  to: string
  rto: RateCount
  afterDelivery: RateCount
  byReason: ReasonRow[]
  totalLoss: number
  computedAt: string
}

export interface CourierRow {
  provider: CourierCode
  delivered: number
  returned: number
  successRate: number | null
  codMismatches: number
  collected: number
  averageDeliveryHours: number | null
}

export interface Couriers {
  from: string
  to: string
  rows: CourierRow[]
  computedAt: string
}

export interface CodOutstanding {
  couriers: Outstanding[]
  total: number
  computedAt: string
}
