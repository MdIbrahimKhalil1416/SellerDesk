import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { expensesApi } from '../../api/expenses'
import type { CreateExpenseRequest, ExpenseListParams, UpdateExpenseRequest } from '../../types/expense'
import { profitKeys } from '../profit/queries'

/** Cache keys. Everything under ['expenses'] belongs to this feature. */
export const expenseKeys = {
  all: ['expenses'] as const,
  lists: () => [...expenseKeys.all, 'list'] as const,
  list: (params: ExpenseListParams) => [...expenseKeys.lists(), params] as const,
}

export function useExpenseList(params: ExpenseListParams) {
  return useQuery({ queryKey: expenseKeys.list(params), queryFn: () => expensesApi.list(params), placeholderData: keepPreviousData })
}

/**
 * After any expense write: reload expense lists and every profit number (the server drops the
 * shop's cached profit at once, so the profit page shows the change immediately).
 */
function useAfterExpenseWrite() {
  const queryClient = useQueryClient()
  return useCallback(() => {
    void queryClient.invalidateQueries({ queryKey: expenseKeys.all })
    void queryClient.invalidateQueries({ queryKey: profitKeys.all })
  }, [queryClient])
}

export function useCreateExpense() {
  const after = useAfterExpenseWrite()
  return useMutation({ mutationFn: (body: CreateExpenseRequest) => expensesApi.create(body), onSuccess: after })
}

export function useUpdateExpense() {
  const after = useAfterExpenseWrite()
  return useMutation({
    mutationFn: ({ id, body }: { id: string; body: UpdateExpenseRequest }) => expensesApi.update(id, body),
    onSuccess: after,
  })
}

export function useArchiveExpense() {
  const after = useAfterExpenseWrite()
  return useMutation({ mutationFn: (id: string) => expensesApi.archive(id), onSuccess: after })
}
