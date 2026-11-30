import { errorMessage, getApiError } from '../../lib/apiError'
import { daysIn } from '../../lib/dateRange'
import type { DateRange, FunnelStatus, Granularity } from '../../types/analytics'

/**
 * Date ranges, presets and number formats of the analytics page. Days are Dhaka days, the same
 * as the server's (docs/modules/ANALYTICS.md §3): "today" is today in Bangladesh, also for a
 * user whose computer is set to another time zone.
 */

/** The server's limit for daily buckets (docs/API.md §9b). */
export const MAX_DAILY_DAYS = 92

// Generic range helpers live in lib/dateRange.ts (shared with Profit and the DateRangePicker).
export {
  addDays,
  daysIn,
  dhakaToday,
  MAX_DAYS,
  PRESETS,
  PROFIT_PRESETS,
  presetRange,
  rangeFromParams,
  rangeProblem,
  type Preset,
  type PresetOption,
} from '../../lib/dateRange'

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
