import { errorMessage, getApiError } from '../../lib/apiError'
import { formatTaka, parseTakaToPoisha } from '../../lib/money'
import type { ExpenseCategory } from '../../types/expense'

export const EXPENSE_CATEGORIES: ExpenseCategory[] = ['ADS', 'PACKAGING', 'SALARY', 'RENT', 'UTILITIES', 'OTHER']

export const EXPENSE_CATEGORY_LABELS: Record<ExpenseCategory, string> = {
  ADS: 'Ads',
  PACKAGING: 'Packaging',
  SALARY: 'Salary',
  RENT: 'Rent',
  UTILITIES: 'Utilities',
  OTHER: 'Other',
}

export const EXPENSE_CATEGORY_OPTIONS = EXPENSE_CATEGORIES.map((c) => ({ value: c, label: EXPENSE_CATEGORY_LABELS[c] }))

/** The server's limits (docs/API.md §9c). */
export const MAX_EXPENSE_POISHA = 1_000_000_000 // ৳1 crore
export const MAX_EXPENSE_NOTE = 500
export const EARLIEST_EXPENSE_DAY = '2020-01-01'

/** Typed taka → poisha within 1 – ৳1 crore, or an error message. */
export function parseExpenseAmount(text: string): { value: number | null; error?: string } {
  if (!text.trim()) return { value: null, error: 'Enter the amount' }
  const poisha = parseTakaToPoisha(text)
  if (poisha === null) return { value: null, error: 'Enter an amount like 1500 or 1500.50' }
  if (poisha < 1) return { value: null, error: 'Must be more than ৳0' }
  if (poisha > MAX_EXPENSE_POISHA) return { value: null, error: `At most ${formatTaka(MAX_EXPENSE_POISHA)}` }
  return { value: poisha }
}

const dhakaDayFormat = new Intl.DateTimeFormat('en-GB', { timeZone: 'UTC', day: 'numeric', month: 'short', year: 'numeric' })

/** "2026-11-15" → "15 Nov 2026" (the date is already a Dhaka day: no time zone may shift it). */
export function formatDay(day: string): string {
  return dhakaDayFormat.format(new Date(`${day}T00:00:00Z`))
}

/** User-facing text per backend error code (docs/API.md §9c). Switch on `code`. */
const EXPENSE_ERROR_MESSAGES: Record<string, string> = {
  EXPENSE_ARCHIVED: 'This expense is archived and cannot be changed.',
  REQUEST_ID_REUSED: 'This form was already sent with different content. Close it and try again.',
  CONCURRENT_MODIFICATION: 'Someone else changed this expense in the meantime. Close the form, reload and try again.',
  NOT_FOUND: 'This expense no longer exists.',
  FORBIDDEN: 'You do not have permission to do this.',
  VALIDATION_FAILED: 'Some fields are not valid. Please check them and try again.',
}

export function expenseErrorMessage(error: unknown, fallback?: string): string {
  const apiError = getApiError(error)
  const known = apiError ? EXPENSE_ERROR_MESSAGES[apiError.code] : undefined
  return known ?? errorMessage(error, fallback)
}
