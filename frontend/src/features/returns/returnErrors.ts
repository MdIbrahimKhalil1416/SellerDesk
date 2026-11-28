import { errorMessage, getApiError } from '../../lib/apiError'

/**
 * User-facing text per backend error code (docs/API.md §8a). Switch on `code`.
 * RETURN_QUANTITY_EXCEEDED is left out on purpose: its message names the SKU and the numbers.
 */
const RETURN_ERROR_MESSAGES: Record<string, string> = {
  ORDER_NOT_RETURNABLE: 'Only shipped or delivered orders can have a return. Reload to see the current status of the order.',
  SHIPMENT_ACTIVE: 'The parcel is still with the courier. The return is created when the courier reports it returned.',
  INVALID_RETURN_STATUS: 'This return has already moved on. Reload to see its current status.',
  RETURN_LOSS_REQUIRED: 'Enter the return shipping loss (0 if there was none) before closing.',
  REQUEST_ID_REUSED: 'This form was already sent with different content. Close it and try again.',
  CONCURRENT_MODIFICATION: 'Someone else changed this return in the meantime. Reload and try again.',
  STOCK_LIMIT_EXCEEDED: 'Restocking these units would go above the stock limit. Check the numbers.',
  NOT_FOUND: 'This return, order or item no longer exists.',
  FORBIDDEN: 'You do not have permission to do this.',
  VALIDATION_FAILED: 'Some fields are not valid. Please check them and try again.',
}

export function returnErrorMessage(error: unknown, fallback?: string): string {
  const apiError = getApiError(error)
  const known = apiError ? RETURN_ERROR_MESSAGES[apiError.code] : undefined
  return known ?? errorMessage(error, fallback)
}

/**
 * Per-line messages of a 409 RETURN_QUANTITY_EXCEEDED or a 404 / 400 on `items[i].*`:
 * item index → message, so the form can show them next to the line.
 */
export function itemErrorsOf(error: unknown): Map<number, string> {
  const result = new Map<number, string>()
  for (const { field, message } of getApiError(error)?.fieldErrors ?? []) {
    const match = /^items\[(\d+)]\./.exec(field)
    if (match) result.set(Number(match[1]), message)
  }
  return result
}
