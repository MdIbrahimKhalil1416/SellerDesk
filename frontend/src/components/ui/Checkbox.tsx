import { useEffect, useId, useRef, type InputHTMLAttributes, type ReactNode } from 'react'
import { cn } from '../../lib/cn'
import { CheckIcon, MinusIcon } from '../icons'

interface CheckboxProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'type'> {
  label: ReactNode
  /** Grey line under the label. */
  description?: ReactNode
  /** "Some selected" (e.g. a select-all box). */
  indeterminate?: boolean
  /** Visually hide the label (it stays for screen readers), e.g. a row checkbox in a table. */
  hideLabel?: boolean
}

/**
 * A real `<input type="checkbox">` (keyboard, forms and screen readers work as usual) drawn over
 * with a token-colored box.
 */
export function Checkbox({ label, description, indeterminate, hideLabel, className, id, disabled, ...rest }: CheckboxProps) {
  const autoId = useId()
  const inputId = id ?? autoId
  const ref = useRef<HTMLInputElement>(null)
  useEffect(() => {
    if (ref.current) ref.current.indeterminate = !!indeterminate
  }, [indeterminate])

  return (
    <div className={cn('flex items-start gap-2.5', className)}>
      <span className="relative mt-0.5 flex h-4 w-4 shrink-0">
        <input
          ref={ref}
          id={inputId}
          type="checkbox"
          disabled={disabled}
          aria-describedby={description ? `${inputId}-description` : undefined}
          className={cn(
            'peer h-4 w-4 cursor-pointer appearance-none rounded-sm border border-border-strong bg-surface transition-colors duration-150 ease-out',
            'checked:border-primary-solid checked:bg-primary-solid indeterminate:border-primary-solid indeterminate:bg-primary-solid',
            'disabled:cursor-not-allowed disabled:opacity-50',
          )}
          {...rest}
        />
        <span className="pointer-events-none absolute inset-0 hidden items-center justify-center text-fg-on-solid peer-checked:flex peer-indeterminate:hidden">
          <CheckIcon size={12} strokeWidth={3} />
        </span>
        <span className="pointer-events-none absolute inset-0 hidden items-center justify-center text-fg-on-solid peer-indeterminate:flex">
          <MinusIcon size={12} strokeWidth={3} />
        </span>
      </span>
      <span className={cn('min-w-0', hideLabel && 'sr-only')}>
        <label htmlFor={inputId} className={cn('block text-sm text-fg', disabled ? 'cursor-not-allowed text-fg-muted' : 'cursor-pointer')}>
          {label}
        </label>
        {description && (
          <span id={`${inputId}-description`} className="block text-xs text-fg-subtle">
            {description}
          </span>
        )}
      </span>
    </div>
  )
}
