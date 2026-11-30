import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { profitApi } from '../../api/profit'
import type { DateRange } from '../../types/analytics'
import type { MarginLevel, MarginSort } from '../../types/profit'

/** Cache keys. Everything under ['profit'] belongs to this feature (expense writes reload it all). */
export const profitKeys = {
  all: ['profit'] as const,
  summary: (r: DateRange) => [...profitKeys.all, 'summary', r] as const,
  products: (r: DateRange, level: MarginLevel, sort: MarginSort) => [...profitKeys.all, 'products', r, level, sort] as const,
  categories: (r: DateRange) => [...profitKeys.all, 'categories', r] as const,
  excluded: (r: DateRange, page: number) => [...profitKeys.all, 'excluded', r, page] as const,
}

/** The server caches each answer for 2 minutes (an expense write refreshes it at once). */
const STALE = 2 * 60 * 1000

export function useProfitSummary(range: DateRange) {
  return useQuery({ queryKey: profitKeys.summary(range), queryFn: () => profitApi.summary(range), staleTime: STALE, placeholderData: keepPreviousData })
}

export function useProductMargins(range: DateRange, level: MarginLevel, sort: MarginSort) {
  return useQuery({
    queryKey: profitKeys.products(range, level, sort),
    queryFn: () => profitApi.products(range, level, sort),
    staleTime: STALE,
    placeholderData: keepPreviousData,
  })
}

export function useExpensesByCategory(range: DateRange) {
  return useQuery({ queryKey: profitKeys.categories(range), queryFn: () => profitApi.expensesByCategory(range), staleTime: STALE, placeholderData: keepPreviousData })
}

/** Only fetched when the seller opens the list. */
export function useExcludedOrders(range: DateRange, page: number, enabled: boolean) {
  return useQuery({
    queryKey: profitKeys.excluded(range, page),
    queryFn: () => profitApi.excludedOrders(range, page),
    staleTime: STALE,
    placeholderData: keepPreviousData,
    enabled,
  })
}
