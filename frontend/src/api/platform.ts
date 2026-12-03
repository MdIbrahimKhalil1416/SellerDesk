import { api } from './client'
import type { Page } from '../types/api'
import type {
  PlatformAuditLog,
  PlatformPlanRequestRow,
  PlatformShopDetail,
  PlatformShopRow,
  PlatformStats,
  ShopStatus,
} from '../types/platform'
import type { Plan, SubscriptionResponse } from '../types/subscription'

export interface ListPlatformShopsParams {
  status?: ShopStatus | ''
  plan?: Plan | ''
  q?: string
  page?: number
  size?: number
}

export interface ListPlatformAuditParams {
  shopId?: string
  scope?: 'SHOP' | 'PLATFORM' | ''
  action?: string
  from?: string
  to?: string
  page?: number
  size?: number
}

export async function listPlatformShops(params: ListPlatformShopsParams): Promise<Page<PlatformShopRow>> {
  const { data } = await api.get<Page<PlatformShopRow>>('/api/v1/platform/shops', {
    params: {
      status: params.status || undefined,
      plan: params.plan || undefined,
      q: params.q || undefined,
      page: params.page ?? 0,
      size: params.size ?? 20,
    },
  })
  return data
}

export async function getPlatformShop(shopId: string): Promise<PlatformShopDetail> {
  const { data } = await api.get<PlatformShopDetail>(`/api/v1/platform/shops/${shopId}`)
  return data
}

export async function suspendPlatformShop(shopId: string, reason: string): Promise<PlatformShopDetail> {
  const { data } = await api.post<PlatformShopDetail>(`/api/v1/platform/shops/${shopId}/suspend`, { reason })
  return data
}

export async function activatePlatformShop(shopId: string): Promise<PlatformShopDetail> {
  const { data } = await api.post<PlatformShopDetail>(`/api/v1/platform/shops/${shopId}/activate`, {})
  return data
}

export async function changePlatformShopPlan(
  shopId: string,
  body: { plan: Plan; periodDays?: number; note: string },
): Promise<SubscriptionResponse> {
  const { data } = await api.put<SubscriptionResponse>(`/api/v1/platform/shops/${shopId}/plan`, body)
  return data
}

export async function listPlatformPlanRequests(
  status?: string,
  page = 0,
  size = 20,
): Promise<Page<PlatformPlanRequestRow>> {
  const { data } = await api.get<Page<PlatformPlanRequestRow>>('/api/v1/platform/plan-requests', {
    params: { status: status || undefined, page, size },
  })
  return data
}

export async function approvePlatformPlanRequest(id: string, note?: string): Promise<PlatformPlanRequestRow> {
  const { data } = await api.post<PlatformPlanRequestRow>(`/api/v1/platform/plan-requests/${id}/approve`, {
    note: note || undefined,
  })
  return data
}

export async function rejectPlatformPlanRequest(id: string, note: string): Promise<PlatformPlanRequestRow> {
  const { data } = await api.post<PlatformPlanRequestRow>(`/api/v1/platform/plan-requests/${id}/reject`, { note })
  return data
}

export async function getPlatformStats(): Promise<PlatformStats> {
  const { data } = await api.get<PlatformStats>('/api/v1/platform/stats')
  return data
}

export async function listPlatformAuditLogs(params: ListPlatformAuditParams): Promise<Page<PlatformAuditLog>> {
  const { data } = await api.get<Page<PlatformAuditLog>>('/api/v1/platform/audit-logs', {
    params: {
      shopId: params.shopId || undefined,
      scope: params.scope || undefined,
      action: params.action || undefined,
      from: params.from || undefined,
      to: params.to || undefined,
      page: params.page ?? 0,
      size: params.size ?? 50,
    },
  })
  return data
}
