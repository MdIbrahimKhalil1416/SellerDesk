import { errorMessage, getApiError } from '../../lib/apiError'
import { formatTaka } from '../../lib/money'

/** "−৳1,250" for a cost line in the breakdown (0 stays "৳0"). */
export function formatCost(poisha: number): string {
  return poisha === 0 ? formatTaka(0) : formatTaka(-poisha)
}

const PROFIT_ERROR_MESSAGES: Record<string, string> = {
  PROFIT_TIMEOUT: 'This took too long. Try a shorter date range.',
  VALIDATION_FAILED: 'This date range cannot be used. Pick another one.',
  FORBIDDEN: 'You do not have permission to see profit.',
}

/** User-facing text per backend error code (docs/API.md §9c). */
export function profitErrorMessage(error: unknown, fallback = 'Could not load these numbers.'): string {
  const apiError = getApiError(error)
  return (apiError && PROFIT_ERROR_MESSAGES[apiError.code]) || errorMessage(error, fallback)
}
