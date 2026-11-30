import { useState } from 'react'
import { cn } from '../../lib/cn'
import { dhakaToday, PRESETS, type Preset, type PresetOption, rangeProblem } from '../../lib/dateRange'
import type { DateRange } from '../../types/analytics'
import { Button } from './Button'

/**
 * Presets (default: today, 7 days, 30 days) plus a custom from–to, in Bangladesh days. A custom
 * range is applied only with "Apply" and only when the server would accept it (the reason is shown
 * inline otherwise). Arrow keys move between the presets.
 */
export function DateRangePicker({
  preset,
  range,
  onPreset,
  onCustom,
  presets = PRESETS,
}: {
  presets?: PresetOption[]
  preset: Preset
  range: DateRange
  onPreset: (p: Exclude<Preset, 'custom'>) => void
  onCustom: (r: DateRange) => void
}) {
  const today = dhakaToday()
  const [open, setOpen] = useState(preset === 'custom')
  const [draft, setDraft] = useState<DateRange>(range)
  const problem = rangeProblem(draft, today)
  const options: Array<{ value: Preset; label: string }> = [...presets, { value: 'custom', label: 'Custom' }]

  function choose(value: Preset) {
    if (value === 'custom') {
      setDraft(range)
      setOpen((o) => !o)
      return
    }
    setOpen(false)
    onPreset(value)
  }

  return (
    <div className="flex flex-col items-start gap-2 sm:items-end">
      <div role="radiogroup" aria-label="Date range" className="inline-flex flex-wrap gap-0.5 rounded-md border border-border bg-surface-sunken p-0.5">
        {options.map((o, i) => {
          const active = preset === o.value
          return (
            <button
              key={o.value}
              type="button"
              role="radio"
              aria-checked={active}
              aria-expanded={o.value === 'custom' ? open : undefined}
              tabIndex={active ? 0 : -1}
              onClick={() => choose(o.value)}
              onKeyDown={(e) => {
                const step = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0
                if (!step) return
                e.preventDefault()
                const next = (i + step + options.length) % options.length
                const sibling = e.currentTarget.parentElement?.children[next] as HTMLButtonElement | undefined
                sibling?.focus()
              }}
              className={cn(
                'h-7 rounded px-2.5 text-[13px] font-medium transition-colors duration-150 ease-out',
                active ? 'bg-surface text-fg shadow-xs' : 'text-fg-muted hover:text-fg',
              )}
            >
              {o.label}
            </button>
          )
        })}
      </div>

      {open && (
        <form
          className="flex animate-pop-in flex-wrap items-end gap-2 rounded-lg border border-border bg-surface p-3 shadow-overlay"
          onSubmit={(e) => {
            e.preventDefault()
            if (!problem) onCustom(draft)
          }}
        >
          {(['from', 'to'] as const).map((key) => (
            <label key={key} className="text-[13px] font-medium text-fg">
              <span className="mb-1 block text-xs text-fg-muted">{key === 'from' ? 'From' : 'To'}</span>
              <input
                type="date"
                value={draft[key]}
                max={today}
                onChange={(e) => setDraft((d) => ({ ...d, [key]: e.target.value }))}
                className="h-8 rounded-md border border-border-strong bg-surface px-2 text-sm text-fg"
                aria-invalid={!!problem}
                aria-describedby={problem ? 'range-problem' : undefined}
              />
            </label>
          ))}
          <Button type="submit" size="sm" disabled={!!problem}>
            Apply
          </Button>
          {problem && (
            <p id="range-problem" className="w-full text-xs text-danger">
              {problem}
            </p>
          )}
        </form>
      )}
    </div>
  )
}
