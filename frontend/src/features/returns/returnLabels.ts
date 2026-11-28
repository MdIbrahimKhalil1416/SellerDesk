import type { ReturnKind, ReturnReason, ReturnSource, ReturnStatus } from '../../types/return'

export const RETURN_STATUS_LABELS: Record<ReturnStatus, string> = {
  EXPECTED: 'Expected',
  RECEIVED: 'Received',
  CLOSED: 'Closed',
}

/** Work order: waiting for the parcel, then checked, then done. For the status tabs. */
export const RETURN_STATUSES: ReturnStatus[] = ['EXPECTED', 'RECEIVED', 'CLOSED']

export const RETURN_STATUS_STYLES: Record<ReturnStatus, string> = {
  EXPECTED: 'bg-amber-50 text-amber-800 ring-amber-200',
  RECEIVED: 'bg-indigo-50 text-indigo-800 ring-indigo-200',
  CLOSED: 'bg-slate-100 text-slate-600 ring-slate-200',
}

export const RETURN_REASON_LABELS: Record<ReturnReason, string> = {
  CUSTOMER_REFUSED: 'Customer refused',
  UNREACHABLE: 'Customer unreachable',
  WRONG_ITEM: 'Wrong item',
  DAMAGED: 'Damaged',
  OTHER: 'Other',
}

export const RETURN_REASONS = Object.keys(RETURN_REASON_LABELS) as ReturnReason[]

export const RETURN_REASON_OPTIONS = RETURN_REASONS.map((value) => ({ value, label: RETURN_REASON_LABELS[value] }))

export const RETURN_KIND_LABELS: Record<ReturnKind, string> = {
  RTO: 'Not delivered (RTO)',
  AFTER_DELIVERY: 'After delivery',
}

export const RETURN_SOURCE_LABELS: Record<ReturnSource, string> = {
  COURIER: 'Courier',
  MANUAL: 'Staff',
}

/** Backend limits (ReturnRules). */
export const MAX_NOTES = 1000
/** ৳5,000 in poisha. */
export const MAX_LOSS = 500_000

/** A whole number 0–max typed into a count field; null when it is not one. */
export function parseCount(text: string, max: number): number | null {
  if (!/^\d+$/.test(text.trim())) return null
  const n = Number(text)
  return n <= max ? n : null
}
