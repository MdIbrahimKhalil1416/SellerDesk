import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { codApi } from '../../api/cod'
import type { CodShipmentListParams, CreateSettlementRequest, RecordPaymentRequest, Settlement, SettlementListParams } from '../../types/cod'
import { shipmentKeys } from '../shipments/queries'

/** Cache keys. Everything under ['cod'] belongs to this feature. */
export const codKeys = {
  all: ['cod'] as const,
  unsettled: (params: CodShipmentListParams) => [...codKeys.all, 'unsettled', params] as const,
  missingFees: (page: number) => [...codKeys.all, 'missing-fees', page] as const,
  summary: () => [...codKeys.all, 'summary'] as const,
  settlements: () => [...codKeys.all, 'settlements'] as const,
  settlementList: (params: SettlementListParams) => [...codKeys.settlements(), 'list', params] as const,
  settlement: (id: string) => [...codKeys.settlements(), 'detail', id] as const,
}

export function useUnsettledShipments(params: CodShipmentListParams) {
  return useQuery({ queryKey: codKeys.unsettled(params), queryFn: () => codApi.unsettled(params), placeholderData: keepPreviousData })
}

export function useMissingFees(page: number) {
  return useQuery({ queryKey: codKeys.missingFees(page), queryFn: () => codApi.missingFees({ page, size: 20 }) })
}

export function useOutstanding() {
  return useQuery({ queryKey: codKeys.summary(), queryFn: () => codApi.summary() })
}

export function useSettlementList(params: SettlementListParams) {
  return useQuery({
    queryKey: codKeys.settlementList(params),
    queryFn: () => codApi.listSettlements(params),
    placeholderData: keepPreviousData,
  })
}

export function useSettlement(id: string | undefined) {
  return useQuery({ queryKey: codKeys.settlement(id ?? ''), queryFn: () => codApi.getSettlement(id ?? ''), enabled: !!id })
}

/**
 * Every settlement write returns the whole settlement: cache it and mark stale what it may have
 * changed (lists, the summary, the unsettled list, shipment cards that show the settlement).
 */
export function useStoreSettlement() {
  const queryClient = useQueryClient()
  return useCallback(
    (s: Settlement) => {
      queryClient.setQueryData(codKeys.settlement(s.id), s)
      void queryClient.invalidateQueries({ queryKey: codKeys.all, predicate: (q) => q.queryKey[2] !== 'detail' })
      void queryClient.invalidateQueries({ queryKey: shipmentKeys.all })
    },
    [queryClient],
  )
}

export function useCreateSettlement() {
  const store = useStoreSettlement()
  return useMutation({ mutationFn: (body: CreateSettlementRequest) => codApi.createSettlement(body), onSuccess: store })
}

export function useRecordPayment(id: string) {
  const store = useStoreSettlement()
  return useMutation({ mutationFn: (body: RecordPaymentRequest) => codApi.recordPayment(id, body), onSuccess: store })
}

export type SettlementActionInput =
  | { action: 'DISPUTE'; reason: string }
  | { action: 'RESOLVE'; note?: string }
  | { action: 'VOID'; reason: string }

export function useSettlementAction(id: string) {
  const store = useStoreSettlement()
  return useMutation({
    mutationFn: (input: SettlementActionInput) => {
      switch (input.action) {
        case 'DISPUTE':
          return codApi.dispute(id, input.reason)
        case 'RESOLVE':
          return codApi.resolve(id, input.note)
        case 'VOID':
          return codApi.voidSettlement(id, input.reason)
      }
    },
    onSuccess: store,
  })
}
