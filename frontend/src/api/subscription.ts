import { api } from './client'
import type { Page } from '../types/api'
import type {
  PlanOption,
  PlanRequest,
  SubscriptionResponse,
  UpgradeRequestBody,
} from '../types/subscription'

export async function getSubscription(): Promise<SubscriptionResponse> {
  const { data } = await api.get<SubscriptionResponse>('/api/v1/subscription')
  return data
}

export async function getPlans(): Promise<PlanOption[]> {
  const { data } = await api.get<PlanOption[]>('/api/v1/subscription/plans')
  return data
}

export async function requestUpgrade(body: UpgradeRequestBody): Promise<PlanRequest> {
  const { data } = await api.post<PlanRequest>('/api/v1/subscription/upgrade-requests', body)
  return data
}

export async function getUpgradeRequests(page = 0, size = 20): Promise<Page<PlanRequest>> {
  const { data } = await api.get<Page<PlanRequest>>('/api/v1/subscription/upgrade-requests', {
    params: { page, size },
  })
  return data
}

export async function cancelUpgradeRequest(id: string): Promise<PlanRequest> {
  const { data } = await api.post<PlanRequest>(`/api/v1/subscription/upgrade-requests/${id}/cancel`)
  return data
}
