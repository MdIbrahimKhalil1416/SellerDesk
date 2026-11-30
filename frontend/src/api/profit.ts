import type { DateRange } from '../types/analytics'
import type { ExcludedOrderPage, ExcludedReason, ExpensesByCategory, MarginLevel, MarginSort, ProductMargins, ProfitSummary } from '../types/profit'
import { api } from './client'

const BASE = '/api/v1/profit'

/** Thin wrappers around the profit endpoints (docs/API.md §9c). Read-only; no shopId anywhere. */
export const profitApi = {
  async summary(range: DateRange): Promise<ProfitSummary> {
    const { data } = await api.get<ProfitSummary>(`${BASE}/summary`, { params: range })
    return data
  },

  async products(range: DateRange, level: MarginLevel, sort: MarginSort, limit = 20): Promise<ProductMargins> {
    const { data } = await api.get<ProductMargins>(`${BASE}/products`, { params: { ...range, level, sort, limit } })
    return data
  },

  async expensesByCategory(range: DateRange): Promise<ExpensesByCategory> {
    const { data } = await api.get<ExpensesByCategory>(`${BASE}/expenses-by-category`, { params: range })
    return data
  },

  async excludedOrders(range: DateRange, page: number, reason?: ExcludedReason, size = 10): Promise<ExcludedOrderPage> {
    const { data } = await api.get<ExcludedOrderPage>(`${BASE}/excluded-orders`, { params: { ...range, reason, page, size } })
    return data
  },
}
