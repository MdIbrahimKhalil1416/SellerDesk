import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  cancelUpgradeRequest,
  getPlans,
  getSubscription,
  getUpgradeRequests,
  requestUpgrade,
} from '../../api/subscription'
import type { UpgradeRequestBody } from '../../types/subscription'

export const subscriptionKeys = {
  all: ['subscription'] as const,
  current: () => [...subscriptionKeys.all, 'current'] as const,
  plans: () => [...subscriptionKeys.all, 'plans'] as const,
  requests: (page: number, size: number) => [...subscriptionKeys.all, 'requests', page, size] as const,
}

export function useSubscription(enabled = true) {
  return useQuery({
    queryKey: subscriptionKeys.current(),
    queryFn: getSubscription,
    enabled,
  })
}

export function usePlans() {
  return useQuery({
    queryKey: subscriptionKeys.plans(),
    queryFn: getPlans,
  })
}

export function useUpgradeRequests(page: number, size: number, enabled = true) {
  return useQuery({
    queryKey: subscriptionKeys.requests(page, size),
    queryFn: () => getUpgradeRequests(page, size),
    enabled,
  })
}

export function useRequestUpgrade() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: UpgradeRequestBody) => requestUpgrade(body),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: subscriptionKeys.all })
    },
  })
}

export function useCancelUpgradeRequest() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: string) => cancelUpgradeRequest(id),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: subscriptionKeys.all })
    },
  })
}
