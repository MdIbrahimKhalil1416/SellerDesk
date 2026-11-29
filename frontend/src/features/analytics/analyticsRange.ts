import { errorMessage, getApiError } from '../../lib/apiError'
import type { DateRange, FunnelStatus, Granularity } from '../../types/analytics'

/**
 * Date ranges, presets and number formats of the analytics page. Days are Dhaka days, the same
 * as the server's (docs/modules/ANALYTICS.md §3): "today" is today in Bangladesh, also for a
 * user whose computer is set to another time zone.
 */

export type Preset = 'today' | '7d' | '30d' | 'custom'

export const PRESETS: Array<{ value: Exclude<Preset, 'custom'>; label: string; days: number }> = [
  { value: 'today', label: 'Today', days: 1 },
  { value: '7d', label: '7 days', days: 7 },
  { value: '30d', label: '30 days', days: 30 },
]

/** The server's limits (docs/API.md §9b). */
export const MAX_DAYS = 366
export const MAX_DAILY_DAYS = 92

const dhakaDay = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Dhaka', year: 'numeric', month: '2-digit', day: '2-digit' })

/** Today in Dhaka as "YYYY-MM-DD". */
export function dhakaToday(now = new Date()): string {
  return dhakaDay.format(now)
}

/** "2026-11-29" + n days (calendar arithmetic in UTC, so no time zone can shift the day). */
export function addDays(day: string, n: number): string {
  const d = new Date(`${day}T00:00:00Z`)
  d.setUTCDate(d.getUTCDate() + n)
  return d.toISOString().slice(0, 10)
}

/** Days in the inclusive range. */
export function daysIn(range: DateRange): number {
  return Math.round((Date.parse(`${range.to}T00:00:00Z`) - Date.parse(`${range.from}T00:00:00Z`)) / 86_400_000) + 1
}

export function presetRange(preset: Exclude<Preset, 'custom'>, today = dhakaToday()): DateRange {
  const days = PRESETS.find((p) => p.value === preset)?.days ?? 30
  return { from: addDays(today, -(days - 1)), to: today }
}

const DAY = /^\d{4}-\d{2}-\d{2}$/

/** Why a custom range would be refused by the server, or null when it is fine. */
export function rangeProblem(range: DateRange, today = dhakaToday()): string | null {
  if (!DAY.test(range.from) || !DAY.test(range.to)) return 'Pick both dates.'
  if (range.from > range.to) return 'The start date must not be after the end date.'
  if (range.to > today) return 'The end date cannot be in the future.'
  if (daysIn(range) > MAX_DAYS) return `A range can be at most ${MAX_DAYS} days.`
  return null
}

/**
 * The range from the URL (?range=7d or ?range=custom&from=..&to=..). Anything missing or invalid
 * falls back to the last 30 days.
 */
export function rangeFromParams(params: URLSearchParams, today = dhakaToday()): { preset: Preset; range: DateRange } {
  const preset = params.get('range')
  if (preset === 'custom') {
    const range = { from: params.get('from') ?? '', to: params.get('to') ?? '' }
    if (rangeProblem(range, today) === null) return { preset: 'custom', range }
  }
  const known = PRESETS.find((p) => p.value === preset)?.value ?? '30d'
  return { preset: known, range: presetRange(known, today) }
}

/** Daily buckets up to 92 days, else weekly (the server refuses day for longer ranges). */
export function defaultGranularity(range: DateRange): Granularity {
  return daysIn(range) > MAX_DAILY_DAYS ? 'WEEK' : 'DAY'
}

export const GRANULARITY_LABELS: Record<Granularity, string> = { DAY: 'Day', WEEK: 'Week', MONTH: 'Month' }

/** 6667 → "66.7%", null → "—". */
export function formatRate(basisPoints: number | null | undefined): string {
  if (basisPoints === null || basisPoints === undefined) return '—'
  return `${(basisPoints / 100).toFixed(basisPoints % 100 === 0 ? 0 : 1)}%`
}

const shortDay = new Intl.DateTimeFormat('en-GB', { timeZone: 'UTC', day: 'numeric', month: 'short' })
const monthYear = new Intl.DateTimeFormat('en-GB', { timeZone: 'UTC', month: 'short', year: 'numeric' })

/** A bucket's label: "3 Oct", "Week of 3 Oct", "Oct 2026". */
export function bucketLabel(start: string, granularity: Granularity): string {
  const date = new Date(`${start}T00:00:00Z`)
  if (granularity === 'MONTH') return monthYear.format(date)
  return granularity === 'WEEK' ? `Week of ${shortDay.format(date)}` : shortDay.format(date)
}

/** The range as people read it: "1 Oct – 31 Oct 2026". */
export function rangeLabel(range: DateRange): string {
  const long = new Intl.DateTimeFormat('en-GB', { timeZone: 'UTC', day: 'numeric', month: 'short', year: 'numeric' })
  const from = new Date(`${range.from}T00:00:00Z`)
  const to = new Date(`${range.to}T00:00:00Z`)
  return range.from === range.to ? long.format(to) : `${shortDay.format(from)} – ${long.format(to)}`
}

/** ৳ amounts on a chart axis: 1250000 poisha → "৳12.5k". */
export function compactTaka(poisha: number): string {
  const taka = poisha / 100
  if (Math.abs(taka) >= 100_000) return `৳${(taka / 100_000).toFixed(1).replace(/\.0$/, '')}L`
  if (Math.abs(taka) >= 1000) return `৳${(taka / 1000).toFixed(1).replace(/\.0$/, '')}k`
  return `৳${Math.round(taka)}`
}

export const FUNNEL_LABELS: Record<FunnelStatus, string> = {
  CREATED: 'Created',
  CONFIRMED: 'Confirmed',
  PACKED: 'Packed',
  SHIPPED: 'Shipped',
  DELIVERED: 'Delivered',
}

/**
 * Chart colours. Picked to keep at least 3:1 contrast against white (WCAG 1.4.11) and to stay
 * apart for the common colour-vision deficiencies; every chart also has text labels or a table,
 * so colour is never the only way to read it.
 */
export const CHART_COLORS = {
  primary: '#4f46e5', // indigo-600
  secondary: '#0f766e', // teal-700
  warning: '#b45309', // amber-700
  danger: '#b91c1c', // red-700
  grid: '#e2e8f0', // slate-200
  axis: '#475569', // slate-600
}

const ANALYTICS_ERROR_MESSAGES: Record<string, string> = {
  ANALYTICS_TIMEOUT: 'This took too long. Try a shorter date range.',
  VALIDATION_FAILED: 'This date range cannot be used. Pick another one.',
  FORBIDDEN: 'You do not have permission to see analytics.',
}

/** User-facing text per backend error code (docs/API.md §9b). */
export function analyticsErrorMessage(error: unknown, fallback = 'Could not load these numbers.'): string {
  const apiError = getApiError(error)
  return (apiError && ANALYTICS_ERROR_MESSAGES[apiError.code]) || errorMessage(error, fallback)
}
