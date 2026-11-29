import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { analyticsApi } from '../../api/analytics'
import type { DateRange, Granularity } from '../../types/analytics'

/** Cache keys. Everything under ['analytics'] belongs to this feature. */
export const analyticsKeys = {
  all: ['analytics'] as const,
  overview: (r: DateRange) => [...analyticsKeys.all, 'overview', r] as const,
  sales: (r: DateRange, g: Granularity) => [...analyticsKeys.all, 'sales', r, g] as const,
  top: (r: DateRange, by: string) => [...analyticsKeys.all, 'top', r, by] as const,
  funnel: (r: DateRange) => [...analyticsKeys.all, 'funnel', r] as const,
  returns: (r: DateRange) => [...analyticsKeys.all, 'returns', r] as const,
  couriers: (r: DateRange) => [...analyticsKeys.all, 'couriers', r] as const,
  codOutstanding: () => [...analyticsKeys.all, 'cod-outstanding'] as const,
}

/** The server caches each answer for 2 minutes, so asking more often brings nothing new. */
const STALE = 2 * 60 * 1000

export function useOverview(range: DateRange) {
  return useQuery({ queryKey: analyticsKeys.overview(range), queryFn: () => analyticsApi.overview(range), staleTime: STALE, placeholderData: keepPreviousData })
}

export function useSales(range: DateRange, granularity: Granularity) {
  return useQuery({
    queryKey: analyticsKeys.sales(range, granularity),
    queryFn: () => analyticsApi.sales(range, granularity),
    staleTime: STALE,
    placeholderData: keepPreviousData,
  })
}

export function useTopProducts(range: DateRange, by: 'revenue' | 'quantity') {
  return useQuery({ queryKey: analyticsKeys.top(range, by), queryFn: () => analyticsApi.topProducts(range, by), staleTime: STALE, placeholderData: keepPreviousData })
}

export function useFunnel(range: DateRange) {
  return useQuery({ queryKey: analyticsKeys.funnel(range), queryFn: () => analyticsApi.funnel(range), staleTime: STALE, placeholderData: keepPreviousData })
}

export function useReturnStats(range: DateRange) {
  return useQuery({ queryKey: analyticsKeys.returns(range), queryFn: () => analyticsApi.returns(range), staleTime: STALE, placeholderData: keepPreviousData })
}

export function useCourierStats(range: DateRange) {
  return useQuery({ queryKey: analyticsKeys.couriers(range), queryFn: () => analyticsApi.couriers(range), staleTime: STALE, placeholderData: keepPreviousData })
}

/** "Now" numbers, not range-based. */
export function useCodOutstanding() {
  return useQuery({ queryKey: analyticsKeys.codOutstanding(), queryFn: () => analyticsApi.codOutstanding() })
}
