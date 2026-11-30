import { useRef, type KeyboardEvent, type ReactNode } from 'react'
import { cn } from '../../lib/cn'

export interface TabItem<T extends string> {
  value: T
  label: ReactNode
  /** Small count after the label. */
  count?: number
}

/** Arrow keys move between tabs (roving focus), like a native tab list. */
function useRovingKeys(count: number) {
  const refs = useRef<Array<HTMLButtonElement | null>>([])
  function onKeyDown(e: KeyboardEvent, index: number) {
    const next = e.key === 'ArrowRight' ? index + 1 : e.key === 'ArrowLeft' ? index - 1 : e.key === 'Home' ? 0 : e.key === 'End' ? count - 1 : null
    if (next === null) return
    e.preventDefault()
    const target = refs.current[(next + count) % count]
    target?.focus()
    target?.click()
  }
  return { refs, onKeyDown }
}

/**
 * Underlined tabs for switching a list's filter or a page's section (`role="tablist"`). Scrolls
 * sideways on phones instead of wrapping.
 */
export function Tabs<T extends string>({ items, value, onChange, label }: { items: Array<TabItem<T>>; value: T; onChange: (value: T) => void; label: string }) {
  const { refs, onKeyDown } = useRovingKeys(items.length)
  return (
    <div className="-mx-4 overflow-x-auto px-4 sm:mx-0 sm:px-0">
      <div role="tablist" aria-label={label} className="flex min-w-max gap-1 border-b border-border">
        {items.map((tab, i) => {
          const active = tab.value === value
          return (
            <button
              key={tab.value}
              ref={(el) => {
                refs.current[i] = el
              }}
              type="button"
              role="tab"
              aria-selected={active}
              tabIndex={active ? 0 : -1}
              onClick={() => onChange(tab.value)}
              onKeyDown={(e) => onKeyDown(e, i)}
              className={cn(
                '-mb-px inline-flex h-9 items-center gap-1.5 border-b-2 px-2.5 text-sm font-medium transition-colors duration-150 ease-out',
                active ? 'border-primary text-fg' : 'border-transparent text-fg-muted hover:border-border-strong hover:text-fg',
              )}
            >
              {tab.label}
              {tab.count !== undefined && (
                <span className={cn('rounded-sm px-1.5 text-xs tabular-nums', active ? 'bg-primary-soft text-primary' : 'bg-surface-sunken text-fg-muted')}>
                  {tab.count}
                </span>
              )}
            </button>
          )
        })}
      </div>
    </div>
  )
}

/** A compact segmented control (a radio group) for 2–5 options, e.g. Day / Week / Month. */
export function Segmented<T extends string>({
  items,
  value,
  onChange,
  label,
  size = 'md',
}: {
  items: Array<{ value: T; label: ReactNode; disabled?: boolean; title?: string }>
  value: T
  onChange: (value: T) => void
  label: string
  size?: 'sm' | 'md'
}) {
  const { refs, onKeyDown } = useRovingKeys(items.length)
  return (
    <div role="radiogroup" aria-label={label} className="inline-flex flex-wrap gap-0.5 rounded-md border border-border bg-surface-sunken p-0.5">
      {items.map((item, i) => {
        const active = item.value === value
        return (
          <button
            key={item.value}
            ref={(el) => {
              refs.current[i] = el
            }}
            type="button"
            role="radio"
            aria-checked={active}
            tabIndex={active ? 0 : -1}
            disabled={item.disabled}
            title={item.title}
            onClick={() => onChange(item.value)}
            onKeyDown={(e) => onKeyDown(e, i)}
            className={cn(
              'rounded px-2.5 font-medium transition-colors duration-150 ease-out disabled:cursor-not-allowed disabled:opacity-40',
              size === 'sm' ? 'h-6 text-xs' : 'h-7 text-[13px]',
              active ? 'bg-surface text-fg shadow-xs' : 'text-fg-muted hover:text-fg',
            )}
          >
            {item.label}
          </button>
        )
      })}
    </div>
  )
}
