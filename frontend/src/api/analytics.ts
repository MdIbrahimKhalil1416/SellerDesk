import type { CodOutstanding, Couriers, DateRange, Funnel, Granularity, Overview, Returns, Sales, TopProducts } from '../types/analytics'
import { api } from './client'

const BASE = '/api/v1/analytics'

/**
 * Thin wrappers around the analytics endpoints (docs/API.md §9b). Read-only; no shopId anywhere
 * (the server takes the shop from the token).
 */
export const analyticsApi = {
  async overview(range: DateRange): Promise<Overview> {
    const { data } = await api.get<Overview>(`${BASE}/overview`, { params: range })
    return data
  },

  async sales(range: DateRange, granularity: Granularity): Promise<Sales> {
    const { data } = await api.get<Sales>(`${BASE}/sales`, { params: { ...range, granularity: granularity.toLowerCase() } })
    return data
  },

  async topProducts(range: DateRange, by: 'revenue' | 'quantity', limit = 10): Promise<TopProducts> {
    const { data } = await api.get<TopProducts>(`${BASE}/top-products`, { params: { ...range, level: 'product', by, limit } })
    return data
  },

  async funnel(range: DateRange): Promise<Funnel> {
    const { data } = await api.get<Funnel>(`${BASE}/funnel`, { params: range })
    return data
  },

  async returns(range: DateRange): Promise<Returns> {
    const { data } = await api.get<Returns>(`${BASE}/returns`, { params: range })
    return data
  },

  async couriers(range: DateRange): Promise<Couriers> {
    const { data } = await api.get<Couriers>(`${BASE}/couriers`, { params: range })
    return data
  },

  async codOutstanding(): Promise<CodOutstanding> {
    const { data } = await api.get<CodOutstanding>(`${BASE}/cod-outstanding`)
    return data
  },
}
