import { useId, type ReactNode } from 'react'
import { cn } from '../../lib/cn'

export interface FormFieldRenderProps {
  id: string
  'aria-invalid': true | undefined
  'aria-describedby': string | undefined
}

/**
 * Label, control, then error (red) or hint (grey) underneath, wired with ids so screen readers
 * read the message with the control. Every form control is built on this.
 */
export function FormField({
  label,
  hideLabel,
  error,
  hint,
  id,
  required,
  className,
  children,
}: {
  label: ReactNode
  hideLabel?: boolean
  error?: string
  hint?: ReactNode
  id?: string
  required?: boolean
  className?: string
  children: (control: FormFieldRenderProps) => ReactNode
}) {
  const autoId = useId()
  const controlId = id ?? autoId
  const messageId = `${controlId}-message`
  return (
    <div className={className}>
      <label htmlFor={controlId} className={cn('mb-1.5 block text-[13px] font-medium text-fg', hideLabel && 'sr-only')}>
        {label}
        {required && (
          <span className="ml-0.5 text-danger" aria-hidden="true">
            *
          </span>
        )}
      </label>
      {children({ id: controlId, 'aria-invalid': error ? true : undefined, 'aria-describedby': error || hint ? messageId : undefined })}
      {error ? (
        <p id={messageId} className="mt-1.5 text-[13px] text-danger">
          {error}
        </p>
      ) : hint ? (
        <div id={messageId} className="mt-1.5 text-xs text-fg-subtle">
          {hint}
        </div>
      ) : null}
    </div>
  )
}
