import type { DateRange } from '../types/analytics'

/**
 * Date ranges in Bangladesh days, shared by every range-based page (analytics, profit) and the
 * DateRangePicker. Days are Dhaka days, the same as the server's (docs/modules/ANALYTICS.md §3):
 * "today" is today in Bangladesh, also for a user whose computer is set to another time zone.
 */

export type Preset = 'today' | '7d' | '30d' | 'month' | 'custom'

export type PresetOption = { value: Exclude<Preset, 'custom'>; label: string }

/** The analytics page's presets. */
export const PRESETS: PresetOption[] = [
  { value: 'today', label: 'Today' },
  { value: '7d', label: '7 days' },
  { value: '30d', label: '30 days' },
]

/** The profit page adds the calendar month so far (profit is usually read per month). */
export const PROFIT_PRESETS: PresetOption[] = [...PRESETS, { value: 'month', label: 'This month' }]

/** The server's limit for every range endpoint (docs/API.md §9b, §9c). */
export const MAX_DAYS = 366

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
  if (preset === 'month') return { from: `${today.slice(0, 8)}01`, to: today }
  const days = preset === 'today' ? 1 : preset === '7d' ? 7 : 30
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
 * falls back to the last 30 days. Only the given presets are accepted.
 */
export function rangeFromParams(params: URLSearchParams, today = dhakaToday(), presets: PresetOption[] = PRESETS): { preset: Preset; range: DateRange } {
  const preset = params.get('range')
  if (preset === 'custom') {
    const range = { from: params.get('from') ?? '', to: params.get('to') ?? '' }
    if (rangeProblem(range, today) === null) return { preset: 'custom', range }
  }
  const known = presets.find((p) => p.value === preset)?.value ?? '30d'
  return { preset: known, range: presetRange(known, today) }
}

