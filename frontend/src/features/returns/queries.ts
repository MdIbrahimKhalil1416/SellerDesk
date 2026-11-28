import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { returnsApi } from '../../api/returns'
import type { CloseReturnRequest, CreateReturnRequest, ReceiveReturnRequest, Return, ReturnListParams } from '../../types/return'
import { customerKeys } from '../customers/queries'
import { inventoryKeys } from '../inventory/queries'
import { orderKeys } from '../orders/queries'

/** Cache keys. Everything under ['returns'] belongs to this feature. */
export const returnKeys = {
  all: ['returns'] as const,
  lists: () => [...returnKeys.all, 'list'] as const,
  list: (params: ReturnListParams) => [...returnKeys.lists(), params] as const,
  detail: (id: string) => [...returnKeys.all, 'detail', id] as const,
  forOrder: (orderId: string) => [...returnKeys.all, 'order', orderId] as const,
}

export function useReturnList(params: ReturnListParams) {
  return useQuery({ queryKey: returnKeys.list(params), queryFn: () => returnsApi.list(params), placeholderData: keepPreviousData })
}

export function useReturn(id: string | undefined) {
  return useQuery({ queryKey: returnKeys.detail(id ?? ''), queryFn: () => returnsApi.get(id ?? ''), enabled: !!id })
}

/** Returns of one order, newest first. Only when the user may see returns. */
export function useOrderReturns(orderId: string, enabled: boolean) {
  return useQuery({ queryKey: returnKeys.forOrder(orderId), queryFn: () => returnsApi.forOrder(orderId), enabled })
}

/**
 * Every return write returns the whole return: cache it and mark stale what it may have moved:
 * the order (status, returnable units), stock (receive restocks), customer counters.
 */
export function useStoreReturn() {
  const queryClient = useQueryClient()
  return useCallback(
    (r: Return) => {
      queryClient.setQueryData(returnKeys.detail(r.id), r)
      void queryClient.invalidateQueries({ queryKey: returnKeys.lists() })
      void queryClient.invalidateQueries({ queryKey: returnKeys.forOrder(r.orderId) })
      void queryClient.invalidateQueries({ queryKey: orderKeys.detail(r.orderId) })
      void queryClient.invalidateQueries({ queryKey: orderKeys.timeline(r.orderId) })
      void queryClient.invalidateQueries({ queryKey: orderKeys.lists() })
      void queryClient.invalidateQueries({ queryKey: inventoryKeys.all })
      void queryClient.invalidateQueries({ queryKey: customerKeys.all })
    },
    [queryClient],
  )
}

export function useCreateReturn(orderId: string) {
  const store = useStoreReturn()
  return useMutation({ mutationFn: (body: CreateReturnRequest) => returnsApi.create(orderId, body), onSuccess: store })
}

export function useReceiveReturn(id: string) {
  const store = useStoreReturn()
  return useMutation({ mutationFn: (body: ReceiveReturnRequest) => returnsApi.receive(id, body), onSuccess: store })
}

export function useCloseReturn(id: string) {
  const store = useStoreReturn()
  return useMutation({ mutationFn: (body: CloseReturnRequest) => returnsApi.close(id, body), onSuccess: store })
}
