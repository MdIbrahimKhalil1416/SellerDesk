import type { SelectHTMLAttributes } from 'react'
import { cn } from '../../lib/cn'
import { ChevronDownIcon } from '../icons'
import { controlClasses } from './controlClasses'
import { FormField } from './FormField'

interface SelectProps extends SelectHTMLAttributes<HTMLSelectElement> {
  label: string
  /** Visually hide the label (it stays for screen readers). */
  hideLabel?: boolean
  error?: string
  hint?: string
  options: Array<{ value: string; label: string }>
}

/** A native select (best on phones, accessible by default) styled like the text inputs. */
export function Select({ label, hideLabel, error, hint, options, className, id, required, ...rest }: SelectProps) {
  return (
    <FormField label={label} hideLabel={hideLabel} error={error} hint={hint} id={id} required={required} className={className}>
      {(field) => (
        <div className="relative">
          <select {...field} required={required} className={cn(controlClasses(!!error), 'h-9 appearance-none pr-9')} {...rest}>
            {options.map((o) => (
              <option key={o.value} value={o.value}>
                {o.label}
              </option>
            ))}
          </select>
          <span className="pointer-events-none absolute inset-y-0 right-0 flex items-center pr-2.5 text-fg-subtle">
            <ChevronDownIcon />
          </span>
        </div>
      )}
    </FormField>
  )
}
