import type { CodOutcome, PaymentMethod, SettlementStatus } from '../../types/cod'
import type { PillTone } from '../../components/ui/StatusPill'

export const SETTLEMENT_STATUS_LABELS: Record<SettlementStatus, string> = {
  PENDING: 'Waiting for payment',
  PARTIAL: 'Partly paid',
  SETTLED: 'Settled',
  DISPUTED: 'Disputed',
  VOID: 'Void',
}

/** Open first, then done; for the status tabs. */
export const SETTLEMENT_STATUSES: SettlementStatus[] = ['PENDING', 'PARTIAL', 'DISPUTED', 'SETTLED', 'VOID']

/** Tone in the shared StatusPill: money still due (warning), done (success), problem (danger), void (neutral). */
export const SETTLEMENT_STATUS_TONES: Record<SettlementStatus, PillTone> = {
  PENDING: 'warning',
  PARTIAL: 'warning',
  SETTLED: 'success',
  DISPUTED: 'danger',
  VOID: 'neutral',
}

export const OUTCOME_LABELS: Record<CodOutcome, string> = {
  DELIVERED: 'Delivered',
  RETURNED: 'Returned',
}

export const PAYMENT_METHOD_LABELS: Record<PaymentMethod, string> = {
  BANK: 'Bank transfer',
  BKASH: 'bKash',
  NAGAD: 'Nagad',
  CASH: 'Cash',
  OTHER: 'Other',
}

export const PAYMENT_METHOD_OPTIONS = (Object.keys(PAYMENT_METHOD_LABELS) as PaymentMethod[]).map((value) => ({
  value,
  label: PAYMENT_METHOD_LABELS[value],
}))

/** Backend limits (SettlementMath, CodRequests). */
export const MAX_SETTLEMENT_ITEMS = 500
/** ৳1 crore in poisha. */
export const MAX_PAYMENT = 1_000_000_000
export const MAX_REASON = 500

/** Tone of a difference (received − expected): short is a problem, exact is good, over is unusual. */
export function differenceTone(difference: number): 'short' | 'exact' | 'over' {
  return difference < 0 ? 'short' : difference > 0 ? 'over' : 'exact'
}

export const DIFFERENCE_STYLES = {
  short: 'text-danger',
  exact: 'text-success',
  over: 'text-warning',
} as const

/** "1 Nov – 7 Nov 2026" from two YYYY-MM-DD dates. */
const dayFormat = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })
export function formatPeriod(from: string | null, to: string | null): string {
  if (!from && !to) return '—'
  const f = from ? dayFormat.format(new Date(`${from}T00:00:00`)) : '…'
  const t = to ? dayFormat.format(new Date(`${to}T00:00:00`)) : '…'
  return f === t ? f : `${f} – ${t}`
}
