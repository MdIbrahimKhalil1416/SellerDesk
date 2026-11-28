import type { Page } from '../types/api'
import type {
  CloseReturnRequest,
  CreateReturnRequest,
  ReceiveReturnRequest,
  Return,
  ReturnListParams,
  ReturnSummary,
} from '../types/return'
import { api } from './client'

const BASE = '/api/v1/returns'
const path = (id: string) => `${BASE}/${encodeURIComponent(id)}`
const orderPath = (orderId: string) => `/api/v1/orders/${encodeURIComponent(orderId)}`

/**
 * Thin wrappers around the returns endpoints (docs/API.md §8a). No shopId anywhere: the backend
 * takes it from the token.
 */
export const returnsApi = {
  async list(params: ReturnListParams): Promise<Page<ReturnSummary>> {
    const { data } = await api.get<Page<ReturnSummary>>(BASE, {
      params: Object.fromEntries(Object.entries(params).filter(([, v]) => v !== undefined && v !== '')),
    })
    return data
  },

  async get(id: string): Promise<Return> {
    const { data } = await api.get<Return>(path(id))
    return data
  },

  /** All returns of one order, newest first. */
  async forOrder(orderId: string): Promise<ReturnSummary[]> {
    const { data } = await api.get<ReturnSummary[]>(`${orderPath(orderId)}/returns`)
    return data
  },

  /** 201 created (EXPECTED); 200 when the same requestId was sent before (the first return). */
  async create(orderId: string, body: CreateReturnRequest): Promise<Return> {
    const { data } = await api.post<Return>(`${orderPath(orderId)}/returns`, body)
    return data
  },

  /** Restockable units go back on the shelf. Receiving again changes nothing. */
  async receive(id: string, body: ReceiveReturnRequest): Promise<Return> {
    const { data } = await api.post<Return>(`${path(id)}/receive`, body)
    return data
  },

  async close(id: string, body: CloseReturnRequest): Promise<Return> {
    const { data } = await api.post<Return>(`${path(id)}/close`, body)
    return data
  },
}
