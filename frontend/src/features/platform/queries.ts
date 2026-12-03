import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  activatePlatformShop,
  approvePlatformPlanRequest,
  changePlatformShopPlan,
  getPlatformShop,
  getPlatformStats,
  listPlatformAuditLogs,
  listPlatformPlanRequests,
  listPlatformShops,
  rejectPlatformPlanRequest,
  suspendPlatformShop,
  type ListPlatformAuditParams,
  type ListPlatformShopsParams,
} from '../../api/platform'
import type { Plan } from '../../types/subscription'

export const platformKeys = {
  all: ['platform'] as const,
  stats: () => [...platformKeys.all, 'stats'] as const,
  shops: (params: ListPlatformShopsParams) => [...platformKeys.all, 'shops', params] as const,
  shop: (shopId: string) => [...platformKeys.all, 'shop', shopId] as const,
  requests: (status: string, page: number, size: number) =>
    [...platformKeys.all, 'requests', status, page, size] as const,
  auditLogs: (params: ListPlatformAuditParams) => [...platformKeys.all, 'audit', params] as const,
}

export function usePlatformStats() {
  return useQuery({
    queryKey: platformKeys.stats(),
    queryFn: getPlatformStats,
  })
}

export function usePlatformShops(params: ListPlatformShopsParams) {
  return useQuery({
    queryKey: platformKeys.shops(params),
    queryFn: () => listPlatformShops(params),
  })
}

export function usePlatformShop(shopId: string) {
  return useQuery({
    queryKey: platformKeys.shop(shopId),
    queryFn: () => getPlatformShop(shopId),
    enabled: Boolean(shopId),
  })
}

export function usePlatformPlanRequests(status: string, page: number, size: number) {
  return useQuery({
    queryKey: platformKeys.requests(status, page, size),
    queryFn: () => listPlatformPlanRequests(status, page, size),
  })
}

export function usePlatformAuditLogs(params: ListPlatformAuditParams) {
  return useQuery({
    queryKey: platformKeys.auditLogs(params),
    queryFn: () => listPlatformAuditLogs(params),
  })
}

export function useSuspendPlatformShop(shopId: string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (reason: string) => suspendPlatformShop(shopId, reason),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: platformKeys.all })
    },
  })
}

export function useActivatePlatformShop(shopId: string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () => activatePlatformShop(shopId),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: platformKeys.all })
    },
  })
}

export function useChangePlatformPlan(shopId: string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { plan: Plan; periodDays?: number; note: string }) =>
      changePlatformShopPlan(shopId, body),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: platformKeys.all })
    },
  })
}

export function useApprovePlanRequest() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, note }: { id: string; note?: string }) => approvePlatformPlanRequest(id, note),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: platformKeys.all })
    },
  })
}

export function useRejectPlanRequest() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, note }: { id: string; note: string }) => rejectPlatformPlanRequest(id, note),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: platformKeys.all })
    },
  })
}
