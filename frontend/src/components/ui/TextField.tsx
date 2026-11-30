import type { InputHTMLAttributes, ReactNode } from 'react'
import { cn } from '../../lib/cn'
import { controlClasses } from './controlClasses'
import { FormField } from './FormField'

export interface TextFieldProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'size'> {
  label: string
  /** Visually hide the label (it stays for screen readers), e.g. a search box with an icon. */
  hideLabel?: boolean
  /** Shown in red under the input; also marks the input invalid for screen readers. */
  error?: string
  /** Grey help text under the input (hidden while an error is shown). */
  hint?: ReactNode
  /** Something inside the left edge, e.g. a search icon. */
  leading?: ReactNode
  /** Something inside the right edge of the input, e.g. a show-password button. */
  trailing?: ReactNode
  /** md 36px (default) · lg 40px (auth forms). */
  size?: 'md' | 'lg'
}

export function TextField({ label, hideLabel, error, hint, leading, trailing, size = 'md', className, id, required, ...rest }: TextFieldProps) {
  return (
    <FormField label={label} hideLabel={hideLabel} error={error} hint={hint} id={id} required={required} className={className}>
      {(field) => (
        <div className="relative">
          {leading && <div className="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3 text-fg-subtle">{leading}</div>}
          <input
            {...field}
            required={required}
            className={cn(controlClasses(!!error), size === 'lg' ? 'h-10' : 'h-9', leading ? 'pl-9' : undefined, trailing ? 'pr-11' : undefined)}
            {...rest}
          />
          {trailing && <div className="absolute inset-y-0 right-0 flex items-center pr-1.5">{trailing}</div>}
        </div>
      )}
    </FormField>
  )
}
