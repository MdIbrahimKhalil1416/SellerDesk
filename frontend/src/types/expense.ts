/** Mirrors the expense DTOs (docs/API.md §9c). Money in poisha; dates are Dhaka days "YYYY-MM-DD". */

export type ExpenseCategory = 'ADS' | 'PACKAGING' | 'SALARY' | 'RENT' | 'UTILITIES' | 'OTHER'

export interface Expense {
  id: string
  category: ExpenseCategory
  amount: number
  expenseDate: string
  note: string | null
  archived: boolean
  archivedAt: string | null
  archivedByName: string | null
  createdByName: string
  createdAt: string
  updatedByName: string | null
  updatedAt: string
  version: number
}

/** GET /expenses: a page plus the sum of every expense matching the filter. */
export interface ExpensePage {
  content: Expense[]
  page: number
  size: number
  totalElements: number
  totalPages: number
  totalAmount: number
}

export type ArchivedFilter = 'false' | 'true' | 'all'

export interface ExpenseListParams {
  from?: string
  to?: string
  category?: ExpenseCategory
  archived?: ArchivedFilter
  page: number
  size: number
}

export interface CreateExpenseRequest {
  requestId: string
  category: ExpenseCategory
  amount: number
  expenseDate: string
  note?: string
}

/** Only the fields sent change; note "" clears it. */
export interface UpdateExpenseRequest {
  category?: ExpenseCategory
  amount?: number
  expenseDate?: string
  note?: string
  version: number
}
