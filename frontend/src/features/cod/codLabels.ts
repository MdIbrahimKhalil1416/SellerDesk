import type { CodOutcome, PaymentMethod, SettlementStatus } from '../../types/cod'

export const SETTLEMENT_STATUS_LABELS: Record<SettlementStatus, string> = {
  PENDING: 'Waiting for payment',
  PARTIAL: 'Partly paid',
  SETTLED: 'Settled',
  DISPUTED: 'Disputed',
  VOID: 'Void',
}

/** Open first, then done; for the status tabs. */
export const SETTLEMENT_STATUSES: SettlementStatus[] = ['PENDING', 'PARTIAL', 'DISPUTED', 'SETTLED', 'VOID']

export const SETTLEMENT_STATUS_STYLES: Record<SettlementStatus, string> = {
  PENDING: 'bg-amber-50 text-amber-800 ring-amber-200',
  PARTIAL: 'bg-orange-50 text-orange-800 ring-orange-200',
  SETTLED: 'bg-emerald-50 text-emerald-800 ring-emerald-200',
  DISPUTED: 'bg-red-50 text-red-800 ring-red-200',
  VOID: 'bg-slate-100 text-slate-600 ring-slate-200',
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
  short: 'text-red-700',
  exact: 'text-emerald-700',
  over: 'text-amber-700',
} as const

/** "1 Nov – 7 Nov 2026" from two YYYY-MM-DD dates. */
const dayFormat = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })
export function formatPeriod(from: string | null, to: string | null): string {
  if (!from && !to) return '—'
  const f = from ? dayFormat.format(new Date(`${from}T00:00:00`)) : '…'
  const t = to ? dayFormat.format(new Date(`${to}T00:00:00`)) : '…'
  return f === t ? f : `${f} – ${t}`
}
