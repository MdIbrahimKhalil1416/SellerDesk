import { useState } from 'react'
import { Button } from '../../../components/ui/Button'
import { cn } from '../../../lib/cn'
import type { DateRange } from '../../../types/analytics'
import { dhakaToday, PRESETS, type Preset, rangeProblem } from '../analyticsRange'

/**
 * Presets (today, 7 days, 30 days) plus a custom from–to. A custom range is applied only with
 * "Apply" and only when the server would accept it (shown inline otherwise).
 */
export function DateRangePicker({
  preset,
  range,
  onPreset,
  onCustom,
}: {
  preset: Preset
  range: DateRange
  onPreset: (p: Exclude<Preset, 'custom'>) => void
  onCustom: (r: DateRange) => void
}) {
  const today = dhakaToday()
  const [open, setOpen] = useState(preset === 'custom')
  const [draft, setDraft] = useState<DateRange>(range)
  const problem = rangeProblem(draft, today)

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap gap-1 rounded-lg bg-slate-100 p-1" role="radiogroup" aria-label="Date range">
        {PRESETS.map((p) => (
          <button
            key={p.value}
            type="button"
            role="radio"
            aria-checked={preset === p.value}
            onClick={() => {
              setOpen(false)
              onPreset(p.value)
            }}
            className={cn('rounded-md px-3 py-1 text-sm font-medium', preset === p.value ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900')}
          >
            {p.label}
          </button>
        ))}
        <button
          type="button"
          role="radio"
          aria-checked={preset === 'custom'}
          aria-expanded={open}
          onClick={() => {
            setDraft(range)
            setOpen((o) => !o)
          }}
          className={cn('rounded-md px-3 py-1 text-sm font-medium', preset === 'custom' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900')}
        >
          Custom
        </button>
      </div>

      {open && (
        <form
          className="flex flex-wrap items-end gap-2 rounded-lg border border-slate-200 bg-white p-3"
          onSubmit={(e) => {
            e.preventDefault()
            if (!problem) onCustom(draft)
          }}
        >
          <label className="text-sm text-slate-700">
            <span className="block text-xs font-medium text-slate-500">From</span>
            <input
              type="date"
              value={draft.from}
              max={today}
              onChange={(e) => setDraft((d) => ({ ...d, from: e.target.value }))}
              className="rounded-md border border-slate-300 px-2 py-1.5 text-sm"
              aria-invalid={!!problem}
              aria-describedby={problem ? 'range-problem' : undefined}
            />
          </label>
          <label className="text-sm text-slate-700">
            <span className="block text-xs font-medium text-slate-500">To</span>
            <input
              type="date"
              value={draft.to}
              max={today}
              onChange={(e) => setDraft((d) => ({ ...d, to: e.target.value }))}
              className="rounded-md border border-slate-300 px-2 py-1.5 text-sm"
              aria-invalid={!!problem}
              aria-describedby={problem ? 'range-problem' : undefined}
            />
          </label>
          <Button type="submit" disabled={!!problem}>
            Apply
          </Button>
          {problem && (
            <p id="range-problem" className="w-full text-xs text-red-700">
              {problem}
            </p>
          )}
        </form>
      )}
    </div>
  )
}
