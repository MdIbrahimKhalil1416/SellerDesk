import { errorMessage, getApiError } from '../../lib/apiError'

/**
 * User-facing text per backend error code (docs/API.md §8b). Switch on `code`.
 * SHIPMENT_NOT_SETTLEABLE keeps its own per-shipment messages (see `shipmentErrorsOf`).
 */
const COD_ERROR_MESSAGES: Record<string, string> = {
  SHIPMENT_ALREADY_SETTLED: 'Some of these shipments were just put into another settlement. Reload the list and try again.',
  SETTLEMENT_NOT_POSITIVE: 'These shipments add up to nothing the courier owes. Add delivered shipments to the settlement.',
  SETTLEMENT_CLOSED: 'This settlement is already paid or void: no more payments can be recorded.',
  SHIPMENT_LOCKED: 'This shipment is part of a settlement; its amounts can no longer change.',
  INVALID_SETTLEMENT_STATUS: 'This settlement has already moved on. Reload to see its current status.',
  CONCURRENT_MODIFICATION: 'Someone else changed this settlement in the meantime. Reload and try again.',
  REQUEST_ID_REUSED: 'This form was already sent with different content. Close it and try again.',
  NOT_FOUND: 'This settlement or shipment no longer exists.',
  FORBIDDEN: 'You do not have permission to do this.',
  VALIDATION_FAILED: 'Some fields are not valid. Please check them and try again.',
}

export function codErrorMessage(error: unknown, fallback?: string): string {
  const apiError = getApiError(error)
  const known = apiError ? COD_ERROR_MESSAGES[apiError.code] : undefined
  return known ?? errorMessage(error, fallback)
}

/** Per-shipment messages of a 409 SHIPMENT_NOT_SETTLEABLE / 404 on create ("SD-12: already in a settlement"). */
export function shipmentErrorsOf(error: unknown): string[] {
  const apiError = getApiError(error)
  if (apiError?.code !== 'SHIPMENT_NOT_SETTLEABLE' && apiError?.code !== 'NOT_FOUND') return []
  return apiError.fieldErrors.filter((f) => f.field.startsWith('shipmentIds')).map((f) => f.message)
}
