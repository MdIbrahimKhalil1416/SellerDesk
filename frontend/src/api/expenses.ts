import type { CreateExpenseRequest, Expense, ExpenseListParams, ExpensePage, UpdateExpenseRequest } from '../types/expense'
import { api } from './client'

const BASE = '/api/v1/expenses'
const path = (id: string) => `${BASE}/${encodeURIComponent(id)}`

/**
 * Thin wrappers around the expense endpoints (docs/API.md §9c). No shopId anywhere: the backend
 * takes it from the token.
 */
export const expensesApi = {
  async list(params: ExpenseListParams): Promise<ExpensePage> {
    const { data } = await api.get<ExpensePage>(BASE, {
      params: Object.fromEntries(Object.entries(params).filter(([, v]) => v !== undefined && v !== '')),
    })
    return data
  },

  /** 201 created; 200 when the same requestId was sent before (the first expense). */
  async create(body: CreateExpenseRequest): Promise<Expense> {
    const { data } = await api.post<Expense>(BASE, body)
    return data
  },

  async update(id: string, body: UpdateExpenseRequest): Promise<Expense> {
    const { data } = await api.patch<Expense>(path(id), body)
    return data
  },

  /** Takes the expense out of every total. Archiving again changes nothing. */
  async archive(id: string): Promise<Expense> {
    const { data } = await api.post<Expense>(`${path(id)}/archive`)
    return data
  },
}
