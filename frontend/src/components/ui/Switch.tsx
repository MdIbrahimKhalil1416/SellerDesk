import { useId, type ReactNode } from 'react'
import { cn } from '../../lib/cn'

/**
 * An on/off setting that takes effect as a value of the form (`role="switch"`, Space/Enter toggle).
 * Use a Checkbox for picking items from a list.
 */
export function Switch({
  checked,
  onChange,
  label,
  description,
  disabled,
  className,
}: {
  checked: boolean
  onChange: (checked: boolean) => void
  label: ReactNode
  description?: ReactNode
  disabled?: boolean
  className?: string
}) {
  const id = useId()
  return (
    <div className={cn('flex items-start justify-between gap-4', className)}>
      <span className="min-w-0">
        <label htmlFor={id} className={cn('block text-sm font-medium text-fg', disabled ? 'cursor-not-allowed' : 'cursor-pointer')}>
          {label}
        </label>
        {description && (
          <span id={`${id}-description`} className="block text-xs text-fg-subtle">
            {description}
          </span>
        )}
      </span>
      <button
        id={id}
        type="button"
        role="switch"
        aria-checked={checked}
        aria-describedby={description ? `${id}-description` : undefined}
        disabled={disabled}
        onClick={() => onChange(!checked)}
        className={cn(
          'relative inline-flex h-5 w-9 shrink-0 items-center rounded-full border transition-colors duration-150 ease-out disabled:cursor-not-allowed disabled:opacity-50',
          checked ? 'border-primary-solid bg-primary-solid' : 'border-border-strong bg-surface-sunken',
        )}
      >
        <span
          aria-hidden="true"
          className={cn(
            'inline-block h-3.5 w-3.5 rounded-full shadow-xs transition-transform duration-150 ease-out',
            checked ? 'translate-x-[18px] bg-fg-on-solid' : 'translate-x-0.5 bg-fg-subtle',
          )}
        />
      </button>
    </div>
  )
}
