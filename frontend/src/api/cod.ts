import type { Page } from '../types/api'
import type {
  CodShipment,
  CodShipmentListParams,
  CreateSettlementRequest,
  Outstanding,
  RecordPaymentRequest,
  Settlement,
  SettlementListParams,
  SettlementSummary,
} from '../types/cod'
import { api } from './client'

const BASE = '/api/v1/cod'
const settlementPath = (id: string) => `${BASE}/settlements/${encodeURIComponent(id)}`

function clean(params: object) {
  return Object.fromEntries(Object.entries(params).filter(([, v]) => v !== undefined && v !== ''))
}

/**
 * Thin wrappers around the COD endpoints (docs/API.md §8b). No shopId anywhere; no totals are
 * ever sent: the server computes expected, received, difference and status.
 */
export const codApi = {
  async unsettled(params: CodShipmentListParams): Promise<Page<CodShipment>> {
    const { data } = await api.get<Page<CodShipment>>(`${BASE}/shipments/unsettled`, { params: clean(params) })
    return data
  },

  async missingFees(params: { page: number; size: number }): Promise<Page<CodShipment>> {
    const { data } = await api.get<Page<CodShipment>>(`${BASE}/shipments/missing-fees`, { params })
    return data
  },

  async summary(): Promise<Outstanding[]> {
    const { data } = await api.get<Outstanding[]>(`${BASE}/summary`)
    return data
  },

  async listSettlements(params: SettlementListParams): Promise<Page<SettlementSummary>> {
    const { data } = await api.get<Page<SettlementSummary>>(`${BASE}/settlements`, { params: clean(params) })
    return data
  },

  async getSettlement(id: string): Promise<Settlement> {
    const { data } = await api.get<Settlement>(settlementPath(id))
    return data
  },

  /** 201 created; 200 when the same requestId was sent before. */
  async createSettlement(body: CreateSettlementRequest): Promise<Settlement> {
    const { data } = await api.post<Settlement>(`${BASE}/settlements`, body)
    return data
  },

  async recordPayment(id: string, body: RecordPaymentRequest): Promise<Settlement> {
    const { data } = await api.post<Settlement>(`${settlementPath(id)}/payments`, body)
    return data
  },

  async dispute(id: string, reason: string): Promise<Settlement> {
    const { data } = await api.post<Settlement>(`${settlementPath(id)}/dispute`, { reason })
    return data
  },

  async resolve(id: string, note?: string): Promise<Settlement> {
    const { data } = await api.post<Settlement>(`${settlementPath(id)}/resolve`, { note })
    return data
  },

  async voidSettlement(id: string, reason: string): Promise<Settlement> {
    const { data } = await api.post<Settlement>(`${settlementPath(id)}/void`, { reason })
    return data
  },
}
